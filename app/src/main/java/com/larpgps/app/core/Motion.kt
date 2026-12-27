package com.larpgps.app.core

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt
import kotlin.random.Random

enum class RouteEnd(val label: String) { STOP("Stop at end"), LOOP("Restart from start"), PING_PONG("Go back and forth") }

/** How the simulated position changes over time. */
sealed interface Motion {
    data object Hold : Motion
    data class Toward(val target: GeoPoint) : Motion
    data class Route(val path: RoutePath, val end: RouteEnd, val travelled: Double = 0.0, val reversed: Boolean = false, val cruise: Double = 0.0) : Motion

    /** Wanders between random points inside a circle. */
    data class Wander(val center: GeoPoint, val radius: Double, val target: GeoPoint, val random: Random) : Motion {
        companion object {
            fun pick(center: GeoPoint, radius: Double, random: Random) =
                Geo.destination(center, random.nextDouble() * 360, radius * sqrt(random.nextDouble()))

            fun start(center: GeoPoint, radius: Double, random: Random = Random.Default) =
                Wander(center, radius, pick(center, radius, random), random)
        }
    }
}

data class Fix(val point: GeoPoint, val bearing: Double = 0.0, val speed: Double = 0.0, val altitude: Double = 0.0)

data class Step(val fix: Fix, val motion: Motion, val arrived: Boolean = false)

/** Joystick deflection: x is east, y is north, each in -1..1 before the dead zone. */
data class Stick(val x: Double = 0.0, val y: Double = 0.0) {
    /** Returns bearing and throttle (0..1) after removing the dead zone, or null when idle. */
    fun resolve(deadZone: Double, sensitivity: Double): Pair<Double, Double>? {
        val raw = min(1.0, hypot(x, y))
        if (raw <= deadZone || raw == 0.0) return null
        val scaled = ((raw - deadZone) / (1 - deadZone)).coerceIn(0.0, 1.0)
        val bearing = Geo.normalizeBearing(Math.toDegrees(atan2(x, y)))
        return bearing to scaled.pow(1.0 / sensitivity.coerceIn(0.25, 4.0))
    }
}

object MotionEngine {
    /** Longest step honoured after a stall, so a frozen process cannot cause a huge jump. */
    const val MAX_STEP_SECONDS = 5.0

    fun advance(current: Fix, motion: Motion, speedMps: Double, dtSeconds: Double): Step {
        val dt = dtSeconds.coerceIn(0.0, MAX_STEP_SECONDS)
        val budget = speedMps.coerceAtLeast(0.0) * dt
        return when (motion) {
            Motion.Hold -> Step(current.copy(speed = 0.0), motion)
            is Motion.Wander -> {
                val step = advance(current, Motion.Toward(motion.target), speedMps, dt)
                if (!step.arrived) step.copy(motion = motion)
                else Step(step.fix.copy(speed = speedMps), motion.copy(target = Motion.Wander.pick(motion.center, motion.radius, motion.random)))
            }
            is Motion.Toward -> {
                val remaining = Geo.distance(current.point, motion.target)
                val bearing = if (remaining > 0.01) Geo.bearing(current.point, motion.target) else current.bearing
                if (remaining <= budget || remaining < 0.05) {
                    Step(Fix(motion.target, bearing, 0.0), Motion.Hold, arrived = true)
                } else {
                    Step(Fix(Geo.destination(current.point, bearing, budget), bearing, speedMps), motion)
                }
            }
            is Motion.Route -> {
                val length = motion.path.length
                var travelled = motion.travelled + budget
                var reversed = motion.reversed
                var arrived = false
                if (travelled >= length) {
                    when {
                        motion.end == RouteEnd.STOP || length < 1.0 -> { travelled = length; arrived = true }
                        motion.end == RouteEnd.LOOP -> travelled %= length
                        else -> {
                            val legs = (travelled / length).toInt()
                            travelled %= length
                            if (abs(legs % 2) == 1) reversed = !reversed
                        }
                    }
                }
                val (point, heading) = motion.path.sample(if (reversed) length - travelled else travelled)
                val bearing = if (reversed) Geo.normalizeBearing(heading + 180) else heading
                val next = if (arrived) Motion.Hold else motion.copy(travelled = travelled, reversed = reversed)
                // Flights climb from the start and descend into the end at roughly a 6% gradient.
                val along = if (reversed) length - travelled else travelled
                val altitude = minOf(motion.cruise, along * 0.06, (length - along) * 0.06).coerceAtLeast(0.0)
                Step(Fix(point, bearing, if (arrived) 0.0 else speedMps, altitude), next, arrived)
            }
        }
    }

    /** Eases [speed] toward [target] so joystick movement accelerates and brakes smoothly. */
    fun ease(speed: Double, target: Double, dtSeconds: Double, timeConstant: Double = 0.25): Double {
        val k = (dtSeconds / timeConstant).coerceIn(0.0, 1.0)
        val next = speed + (target - speed) * k
        return if (abs(next - target) < 0.05) target else next
    }
}
