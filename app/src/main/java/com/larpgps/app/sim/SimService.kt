package com.larpgps.app.sim

import android.app.*
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.larpgps.app.MainActivity
import com.larpgps.app.R
import com.larpgps.app.core.FLIGHT_CRUISE_M
import com.larpgps.app.core.Geo
import com.larpgps.app.core.GeoPoint
import com.larpgps.app.core.RoutePath
import com.larpgps.app.core.TravelMode
import com.larpgps.app.data.SavedRoute
import com.larpgps.app.data.decodePoints
import com.larpgps.app.core.Stick
import com.larpgps.app.larp
import kotlinx.coroutines.*

/** Keeps the simulation alive in the background and drives its clock. Never restarts itself. */
class SimService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var loop: Job? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var overlay: OverlayJoystick? = null
    private var shownKey = ""

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createChannel(this)
        overlay = OverlayJoystick(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val sim = larp.simulator
        try {
            ServiceCompat.startForeground(this, NOTIFICATION_ID, notification(sim.state.value),
                if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION else 0)
        } catch (e: Exception) {
            Log.e(TAG, "Cannot enter foreground", e)
            sim.fail("Android blocked the background service. Open Larp GPS and start again.")
            postError("Larp GPS could not start", "Android blocked the background service. Open Larp GPS and start again.")
            stopSelf()
            return START_NOT_STICKY
        }
        when (intent?.action) {
            ACTION_PAUSE -> sim.pause()
            ACTION_RESUME -> sim.resume()
            ACTION_STOP -> sim.stop()
        }
        if (!sim.state.value.running) shutdown() else if (loop == null) run()
        return START_NOT_STICKY
    }

    private fun run() {
        @Suppress("WakelockTimeout") // Held only while a session is active; released in onDestroy.
        wakeLock = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "LarpGPS:sim").apply { setReferenceCounted(false); acquire() }
        val sim = larp.simulator
        loop = scope.launch {
            var last = SystemClock.elapsedRealtime()
            var notifiedAt = 0L
            // Redraw the floating control as soon as one of its settings changes.
            launch { larp.settings.flow.collect { overlay?.sync(sim.state.value, it) } }
            launch {
                sim.state.collect { s ->
                    if (!s.running) { shutdown(); return@collect }
                    val key = "${s.status}|${s.name}|${s.mode}"
                    if (key != shownKey) { shownKey = key; post(s) }
                }
            }
            while (isActive) {
                delay(100)
                val config = larp.settings.value
                sim.deadZone = config.deadZone.toDouble()
                sim.sensitivity = config.sensitivity.toDouble()
                val now = SystemClock.elapsedRealtime()
                // Tick faster while the stick is held so steering stays responsive.
                val interval = if (sim.stick != Stick()) minOf(config.updateMs, 200) else config.updateMs
                if (now - last < interval) continue
                sim.tick((now - last) / 1000.0)
                last = now
                overlay?.sync(sim.state.value, config)
                if (now - notifiedAt > 5000 && sim.state.value.running) { notifiedAt = now; post(sim.state.value) }
            }
        }
    }

    private fun post(state: SimState) {
        if (Build.VERSION.SDK_INT < 33 || checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) == android.content.pm.PackageManager.PERMISSION_GRANTED) {
            @Suppress("MissingPermission")
            NotificationManagerCompat.from(this).notify(NOTIFICATION_ID, notification(state))
        }
    }

    private fun shutdown() {
        val state = larp.simulator.state.value
        overlay?.remove()
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        if (state.status == Status.ERROR && state.error != null) postError("Larp GPS simulation stopped", state.error)
        if (state.endedByTimer) postError("Session timer finished", "Simulation stopped and your real GPS is back.")
        stopSelf()
    }

    @Suppress("MissingPermission")
    private fun postError(title: String, message: String) {
        val n = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_larp).setContentTitle(title)
            .setContentText(message).setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setContentIntent(openApp()).setAutoCancel(true).build()
        runCatching { NotificationManagerCompat.from(this).notify(ERROR_ID, n) }
    }

    private fun openApp() = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)

    private fun action(action: String, code: Int) = PendingIntent.getService(
        this, code, Intent(this, SimService::class.java).setAction(action), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    private fun notification(s: SimState): Notification {
        val paused = s.status == Status.PAUSED
        val where = s.fix?.point?.pretty() ?: ""
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_larp)
            .setColor(larp.settings.value.palette.accent)
            .setContentTitle("Larp GPS · " + if (paused) "Paused" else "Simulating")
            .setContentText("${s.name}  $where")
            .setSubText(s.mode.label)
            .setOngoing(true).setOnlyAlertOnce(true).setSilent(true)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setContentIntent(openApp())
            .addAction(0, if (paused) "Resume" else "Pause", action(if (paused) ACTION_RESUME else ACTION_PAUSE, 1))
            .addAction(0, "Stop", action(ACTION_STOP, 2))
            .build()
    }

    override fun onDestroy() {
        scope.cancel()
        overlay?.remove()
        wakeLock?.takeIf { it.isHeld }?.release()
        // Reached with a live session only if the system tore the service down.
        if (larp.simulator.state.value.running) larp.simulator.fail("The background service was stopped by Android.")
        super.onDestroy()
    }

    companion object {
        private const val TAG = "SimService"
        private const val CHANNEL = "simulation"
        private const val NOTIFICATION_ID = 1
        private const val ERROR_ID = 2
        const val ACTION_PAUSE = "com.larpgps.app.PAUSE"
        const val ACTION_RESUME = "com.larpgps.app.RESUME"
        const val ACTION_STOP = "com.larpgps.app.STOP"

        fun createChannel(context: Context) {
            context.getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(CHANNEL, "Simulation", NotificationManager.IMPORTANCE_LOW)
                    .apply { description = "Shows the active location simulation" })
        }

        /** Why a simulation cannot start right now, or null when it can. */
        fun blocker(context: Context): String? = when {
            !AndroidMockSink.hasFineLocation(context) -> "Precise location permission is needed to run the background service."
            !AndroidMockSink.isMockAuthorized(context) -> "Select Larp GPS as the mock location app in Developer options."
            !context.getSystemService(android.location.LocationManager::class.java).isLocationEnabled -> "Location is turned off on this device."
            else -> null
        }

        private fun launch(context: Context) {
            try {
                ContextCompat.startForegroundService(context, Intent(context, SimService::class.java))
            } catch (e: Exception) {
                Log.e(TAG, "Start refused", e)
                context.larp.simulator.fail("Android refused to start the background service.")
            }
        }

        /** Starts the service around a session, returning the reason if either could not start. */
        private fun session(context: Context, begin: (Simulator, Int) -> Boolean): String? {
            blocker(context)?.let { return it }
            val sim = context.larp.simulator
            if (!begin(sim, context.larp.settings.value.timerMinutes)) return sim.state.value.error
            launch(context)
            return sim.state.value.error.takeIf { sim.state.value.status == Status.ERROR }
        }

        /** Starts a fixed-location session, or reports why it could not. */
        fun start(context: Context, point: GeoPoint, name: String): String? = session(context) { sim, timer ->
            sim.start(point, name, context.larp.settings.value.speedMps, timerMinutes = timer)
        }

        fun startRoute(context: Context, path: RoutePath, name: String, speedMps: Double, cruise: Double = 0.0): String? =
            session(context) { sim, timer -> sim.startRoute(path, context.larp.settings.value.routeEnd, name, speedMps, timer, cruise) }

        fun startArea(context: Context, center: GeoPoint, radius: Double, name: String, speedMps: Double): String? =
            session(context) { sim, timer -> sim.startArea(center, radius, name, speedMps, timer) }

        /** Plays a saved route from its stored geometry, so no network is needed. */
        fun startSaved(context: Context, route: SavedRoute): String? {
            val stops = route.waypoints.decodePoints()
            val mode = TravelMode.entries.firstOrNull { it.name == route.mode } ?: TravelMode.STRAIGHT
            if (mode == TravelMode.AREA) {
                val center = stops.firstOrNull() ?: return "This saved area has no centre point."
                return startArea(context, center, route.radius, route.name, route.speedMps)
            }
            val road = route.roadPath.decodePoints()
            val line = when {
                road.size >= 2 -> road
                mode.routing != null -> return "This route has no saved road path. Open it in Routes while online."
                mode == TravelMode.FLIGHT -> Geo.greatCircle(stops)
                else -> stops
            }
            if (line.distinct().size < 2) return "This route needs at least two different points."
            return startRoute(context, RoutePath(line), route.name, route.speedMps, if (mode == TravelMode.FLIGHT) FLIGHT_CRUISE_M else 0.0)
        }
    }
}
