package com.larpgps.app.sim

import com.larpgps.app.core.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class Status { IDLE, ACTIVE, PAUSED, ERROR }

enum class Mode(val label: String) { TELEPORT("Fixed location"), MOVE("Moving to point"), ROUTE("Route"), AREA("Area movement"), JOYSTICK("Joystick") }

data class SimState(
    val status: Status = Status.IDLE,
    val mode: Mode = Mode.TELEPORT,
    val fix: Fix? = null,
    val name: String = "",
    val speedMps: Double = SpeedProfile.WALK.mps,
    val motion: Motion = Motion.Hold,
    val routeLength: Double = 0.0,
    val routeTravelled: Double = 0.0,
    val error: String? = null,
    val lastUpdateAt: Long = 0L,
    val destination: GeoPoint? = null,
    /** Monotonic time at which the session timer stops the simulation. */
    val endsAt: Long? = null,
    val endedByTimer: Boolean = false,
    val accuracy: Float = 4f,
) {
    val running get() = status == Status.ACTIVE || status == Status.PAUSED
    /** On the way along a route, around an area or towards a point. */
    val travelling get() = running && motion != Motion.Hold
}

class LocationOffException : IllegalStateException("Location is turned off")

/** Where simulated fixes go. Implementations throw when the platform rejects them. */
interface LocationSink {
    fun open()
    fun push(fix: Fix)
    fun close()
}

/**
 * Single source of truth for the simulation, independent of any Activity or Service.
 * All methods are synchronized; [tick] is driven by the foreground service.
 */
class Simulator(
    private val sink: LocationSink,
    private val wallClock: () -> Long = System::currentTimeMillis,
    private val monotonic: () -> Long = { System.nanoTime() / 1_000_000 },
    private val onError: (Exception) -> Unit = {},
    /** Receives the place where a journey was stopped. */
    private val onStopped: (GeoPoint) -> Unit = {},
) {
    private val _state = MutableStateFlow(SimState())
    val state: StateFlow<SimState> = _state.asStateFlow()

    @Volatile var stick = Stick()
    @Volatile var deadZone = 0.12
    @Volatile var sensitivity = 1.0
    private var stickSpeed = 0.0
    private var stickBearing = 0.0

    @Synchronized
    fun start(
        point: GeoPoint, name: String, speedMps: Double = _state.value.speedMps, route: Motion.Route? = null,
        timerMinutes: Int = 0, wander: Motion.Wander? = null,
    ): Boolean {
        if (!point.isValid) return fail("Those coordinates are not valid.")
        stick = Stick(); stickSpeed = 0.0
        return try {
            sink.open()
            // A route faces its first leg from the very first fix.
            val fix = Fix(point, route?.path?.sample(0.0)?.second ?: 0.0)
            sink.push(fix)
            // Published in one step so observers never see a route as a fixed location.
            val mode = when { route != null -> Mode.ROUTE; wander != null -> Mode.AREA; else -> Mode.TELEPORT }
            _state.value = SimState(Status.ACTIVE, mode, fix, name, clamp(speedMps), motion = route ?: wander ?: Motion.Hold,
                routeLength = route?.path?.length ?: 0.0, lastUpdateAt = wallClock(), destination = point, endsAt = deadline(timerMinutes))
            true
        } catch (e: Exception) {
            runCatching { sink.close() }
            fail(explain(e))
        }
    }

    @Synchronized
    fun teleport(point: GeoPoint, name: String) {
        if (!_state.value.running || !point.isValid) return
        stick = Stick(); stickSpeed = 0.0
        _state.value = _state.value.copy(status = Status.ACTIVE, mode = Mode.TELEPORT, fix = Fix(point), name = name,
            motion = Motion.Hold, routeLength = 0.0, routeTravelled = 0.0, destination = point)
        emit()
    }

    @Synchronized
    fun moveTo(point: GeoPoint, name: String) {
        if (!_state.value.running || !point.isValid) return
        stick = Stick(); stickSpeed = 0.0
        _state.value = _state.value.copy(status = Status.ACTIVE, mode = Mode.MOVE, name = name,
            motion = Motion.Toward(point), routeLength = 0.0, routeTravelled = 0.0, destination = point)
    }

    fun startRoute(path: RoutePath, end: RouteEnd, name: String, speedMps: Double, timerMinutes: Int = 0, cruise: Double = 0.0): Boolean =
        start(path.points.first(), name, speedMps, Motion.Route(path, end, cruise = cruise), timerMinutes)

    fun startArea(center: GeoPoint, radius: Double, name: String, speedMps: Double, timerMinutes: Int = 0): Boolean =
        start(center, name, speedMps, timerMinutes = timerMinutes, wander = Motion.Wander.start(center, radius.coerceIn(10.0, 50_000.0)))

    /** Sets, replaces or (with 0) removes the session timer. */
    @Synchronized
    fun setTimer(minutes: Int) {
        if (_state.value.running) _state.value = _state.value.copy(endsAt = deadline(minutes))
    }

    fun remainingMs(): Long? = _state.value.endsAt?.let { (it - monotonic()).coerceAtLeast(0) }

    private fun deadline(minutes: Int) = if (minutes > 0) monotonic() + minutes * 60_000L else null

    @Synchronized
    fun pause() {
        val s = _state.value
        if (s.status != Status.ACTIVE) return
        stick = Stick(); stickSpeed = 0.0
        _state.value = s.copy(status = Status.PAUSED, fix = s.fix?.copy(speed = 0.0))
        emit()
    }

    @Synchronized
    fun resume() {
        if (_state.value.status == Status.PAUSED) _state.value = _state.value.copy(status = Status.ACTIVE)
    }

    fun setSpeed(mps: Double) = synchronized(this) { _state.value = _state.value.copy(speedMps = clamp(mps)) }

    @Synchronized
    fun tick(dtSeconds: Double) {
        var s = _state.value
        if (!s.running) return
        if (s.endsAt?.let { monotonic() >= it } == true) {
            stop(byTimer = true)
            return
        }
        val fix = s.fix ?: return
        if (s.status == Status.ACTIVE) {
            val dt = dtSeconds.coerceIn(0.0, MotionEngine.MAX_STEP_SECONDS)
            val push = stick.resolve(deadZone, sensitivity)
            if (push != null) stickBearing = push.first
            stickSpeed = MotionEngine.ease(stickSpeed, (push?.second ?: 0.0) * s.speedMps, dt)
            if (push != null || stickSpeed > 0.0) {
                // The joystick takes over from any automatic movement.
                val point = Geo.destination(fix.point, stickBearing, stickSpeed * dt)
                s = s.copy(mode = Mode.JOYSTICK, motion = Motion.Hold, routeLength = 0.0, routeTravelled = 0.0,
                    fix = Fix(point, stickBearing, stickSpeed))
            } else {
                val step = MotionEngine.advance(fix, s.motion, s.speedMps, dt)
                val travelled = when (val m = step.motion) {
                    is Motion.Route -> m.travelled
                    else -> if (step.arrived && s.mode == Mode.ROUTE) s.routeLength else s.routeTravelled
                }
                s = s.copy(fix = step.fix, motion = step.motion, routeTravelled = travelled)
            }
        }
        _state.value = s
        emit()
    }

    /**
     * The Stop button: a journey ends where it is and the phone stays there. Returns true in that case.
     * With nothing travelling, the simulation itself stops and the real GPS returns.
     */
    @Synchronized
    fun stopHere(): Boolean {
        val s = _state.value
        val fix = s.fix
        if (!s.travelling || fix == null) { stop(); return false }
        stick = Stick(); stickSpeed = 0.0
        _state.value = s.copy(status = Status.ACTIVE, mode = Mode.TELEPORT, fix = fix.copy(speed = 0.0), name = STOPPED_NAME,
            motion = Motion.Hold, routeLength = 0.0, routeTravelled = 0.0, destination = fix.point)
        emit()
        onStopped(fix.point)
        return true
    }

    /** Published in one step, so observers can tell a timer ending from a manual stop. */
    @Synchronized
    fun stop(byTimer: Boolean = false) {
        val last = _state.value
        stick = Stick(); stickSpeed = 0.0
        runCatching { sink.close() }
        if (last.running && last.fix != null && (last.mode == Mode.ROUTE || last.mode == Mode.AREA)) onStopped(last.fix.point)
        _state.value = SimState(speedMps = _state.value.speedMps, endedByTimer = byTimer)
    }

    /** Stops providers and records why, so the UI never shows a success that did not happen. */
    @Synchronized
    fun fail(message: String): Boolean {
        runCatching { sink.close() }
        _state.value = _state.value.copy(status = Status.ERROR, error = message, motion = Motion.Hold, fix = null)
        return false
    }

    @Synchronized
    fun clearError() {
        if (_state.value.status == Status.ERROR) _state.value = SimState(speedMps = _state.value.speedMps)
    }

    private fun emit() {
        val fix = _state.value.fix ?: return
        try {
            sink.push(fix)
            _state.value = _state.value.copy(lastUpdateAt = wallClock())
        } catch (e: Exception) {
            fail(explain(e))
        }
    }

    private fun clamp(mps: Double) = if (mps.isFinite()) mps.coerceIn(MIN_SPEED_MPS, MAX_SPEED_MPS) else SpeedProfile.WALK.mps

    private fun explain(e: Exception): String {
        onError(e)
        return when (e) {
            is SecurityException -> "Larp GPS is not the selected mock location app. Choose it in Developer options."
            is LocationOffException -> "Location is turned off on this phone. Turn it on, then start again."
            else -> "Android did not accept the simulated location. Run the check in Settings › Diagnostics."
        }
    }

    companion object { const val STOPPED_NAME = "Where you stopped" }
}
