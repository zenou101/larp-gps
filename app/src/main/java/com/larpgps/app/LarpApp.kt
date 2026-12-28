package com.larpgps.app

import android.annotation.SuppressLint
import android.app.Application
import android.content.Context
import android.location.LocationManager
import android.os.Build
import android.os.SystemClock
import android.util.Log
import androidx.core.location.LocationManagerCompat
import androidx.room.Room
import com.larpgps.app.core.GeoPoint
import com.larpgps.app.data.ErrorLog
import com.larpgps.app.data.HistoryEntry
import com.larpgps.app.data.Selection
import com.larpgps.app.data.LarpDb
import com.larpgps.app.data.SettingsStore
import com.larpgps.app.net.Net
import com.larpgps.app.net.Updater
import com.larpgps.app.sim.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import org.maplibre.android.MapLibre

open class LarpApp : Application() {
    /** Loads the native map engine; JVM tests override it. */
    protected open fun initMaps() { MapLibre.getInstance(this) }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    lateinit var settings: SettingsStore
        private set
    lateinit var simulator: Simulator
        private set
    val db by lazy { Room.databaseBuilder(this, LarpDb::class.java, "larp.db").addMigrations(LarpDb.MIGRATION_1_2).build() }
    val dao get() = db.dao()
    val net by lazy { Net(this) }
    val updater by lazy { Updater(settings, BuildConfig.GITHUB_REPO, BuildConfig.VERSION_NAME, { net.isOnline() }) }

    /** Last known state of the map provider, for diagnostics. */
    @Volatile var mapStatus = "Not loaded yet"

    /** Set when the last session ended without the user stopping it. */
    val notice = MutableStateFlow<String?>(null)

    /** True while the app itself is on screen, so the floating joystick can step aside. */
    @Volatile var appVisible = false

    override fun onCreate() {
        super.onCreate()
        ErrorLog.init(this)
        recordCrashes()
        initMaps()
        settings = SettingsStore(this, scope)
        val sink = AndroidMockSink(this)
        simulator = Simulator(sink, monotonic = SystemClock::elapsedRealtime, onError = { ErrorLog.add("Location engine", it) },
            // The pin moves along, so the next start continues from here and not from the old starting point.
            onStopped = { point -> settings.update { it.copy(selection = Selection(point, Simulator.STOPPED_NAME)) } })
        simulator.setSpeed(settings.value.speedMps)
        if (settings.value.sessionOpen) {
            // The process died mid-session: remove stale providers and never restart on our own.
            runCatching { sink.close() }
            settings.update { it.copy(sessionOpen = false) }
            notice.value = "The last simulation ended unexpectedly, probably because Android stopped the app. Check battery settings in Settings › Setup and help."
        }
        observeSession()
        // Android drops alarms when it force-stops an app, so re-arm them on every launch.
        scope.launch { guarded("Schedules") { Scheduler.restore(this@LarpApp, graceMs = 15 * 60_000L) } }
    }

    /** Notes a crash locally, then lets Android handle it as usual. */
    private fun recordCrashes() {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching { ErrorLog.add("Crash", error) }
            previous?.uncaughtException(thread, error)
        }
    }

    private suspend fun guarded(source: String, block: suspend () -> Unit) {
        try { block() } catch (e: CancellationException) { throw e } catch (e: Exception) { ErrorLog.add(source, e) }
    }

    private fun observeSession() {
        scope.launch {
            simulator.state.map { it.running }.distinctUntilChanged().collect { running ->
                if (settings.value.sessionOpen != running) settings.update { it.copy(sessionOpen = running) }
            }
        }
        scope.launch {
            var id = 0L
            var startedAt = 0L
            simulator.state.map { s -> if (s.running && s.destination != null) Triple(s.name, s.destination, s.mode) else null }
                .distinctUntilChanged { a, b -> a?.first == b?.first && a?.second == b?.second && (a == null) == (b == null) }
                .collect { key ->
                    // A full or damaged database must not take the simulation down with it.
                    guarded("History") {
                        val previous = id
                        id = 0L
                        if (previous != 0L) dao.setDuration(previous, SystemClock.elapsedRealtime() - startedAt)
                        if (key != null && settings.value.historyEnabled && key.first != SimService.TEST_NAME) {
                            startedAt = SystemClock.elapsedRealtime()
                            id = dao.add(HistoryEntry(name = key.first, lat = key.second.lat, lon = key.second.lon,
                                mode = key.third.label, startedAt = System.currentTimeMillis()))
                        }
                    }
                }
        }
    }

    /** A fresh real position for "My location", or the simulated one while a session runs. */
    @SuppressLint("MissingPermission")
    suspend fun currentLocation(): GeoPoint? {
        simulator.state.value.let { if (it.running) return it.fix?.point }
        if (!AndroidMockSink.hasFineLocation(this)) return null
        val manager = getSystemService(LocationManager::class.java)
        val provider = listOfNotNull(if (Build.VERSION.SDK_INT >= 31) LocationManager.FUSED_PROVIDER else null, LocationManager.NETWORK_PROVIDER, LocationManager.GPS_PROVIDER)
            .firstOrNull { runCatching { manager.isProviderEnabled(it) }.getOrDefault(false) } ?: return lastRealLocation()
        val fresh = kotlinx.coroutines.withTimeoutOrNull(8000) {
            kotlinx.coroutines.suspendCancellableCoroutine<android.location.Location?> { waiting ->
                val signal = android.os.CancellationSignal()
                waiting.invokeOnCancellation { signal.cancel() }
                try {
                    LocationManagerCompat.getCurrentLocation(manager, provider, signal, mainExecutor) { if (waiting.isActive) waiting.resumeWith(Result.success(it)) }
                } catch (e: Exception) { if (waiting.isActive) waiting.resumeWith(Result.success(null)) }
            }
        }
        return fresh?.let { GeoPoint(it.latitude, it.longitude) } ?: lastRealLocation()
    }

    /** The device's last real fix, or null while simulating or without permission. */
    @SuppressLint("MissingPermission")
    fun lastRealLocation(): GeoPoint? {
        if (simulator.state.value.running || !AndroidMockSink.hasFineLocation(this)) return null
        val manager = getSystemService(LocationManager::class.java)
        return runCatching {
            manager.getProviders(true).mapNotNull { manager.getLastKnownLocation(it) }
                .filterNot { if (Build.VERSION.SDK_INT >= 31) it.isMock else @Suppress("DEPRECATION") it.isFromMockProvider }
                .maxByOrNull { it.time }?.let { GeoPoint(it.latitude, it.longitude) }
        }.onFailure { Log.w("LarpApp", "No last location", it) }.getOrNull()
    }
}

val Context.larp get() = applicationContext as LarpApp
