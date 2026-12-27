package com.larpgps.app.ui

import android.Manifest
import android.annotation.SuppressLint
import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.LocationManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.widget.Toast
import com.larpgps.app.core.GeoPoint
import com.larpgps.app.core.Geo
import com.larpgps.app.BuildConfig
import com.larpgps.app.data.ErrorLog
import com.larpgps.app.sim.SimService
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import com.larpgps.app.larp
import com.larpgps.app.sim.AndroidMockSink

enum class Level { PASS, WARN, FAIL, INFO, BUSY }

data class Check(val title: String, val level: Level, val detail: String, val fix: ((Context) -> Unit)? = null)

private fun must(ok: Boolean) = if (ok) Level.PASS else Level.FAIL
private fun should(ok: Boolean) = if (ok) Level.PASS else Level.WARN

object Device {
    fun hasNotifications(context: Context) =
        Build.VERSION.SDK_INT < 33 || context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    fun copy(context: Context, text: String) {
        context.getSystemService(android.content.ClipboardManager::class.java).setPrimaryClip(android.content.ClipData.newPlainText("Coordinates", text))
    }

    fun paste(context: Context): String? = runCatching {
        context.getSystemService(android.content.ClipboardManager::class.java).primaryClip?.getItemAt(0)?.coerceToText(context)?.toString()
    }.getOrNull()

    fun share(context: Context, name: String, point: GeoPoint) {
        val text = "$name\n${point.pretty()}\nhttps://www.openstreetmap.org/?mlat=${point.lat}&mlon=${point.lon}#map=16/${point.lat}/${point.lon}"
        open(context, Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), "Share coordinates"))
    }

    fun exactAlarmSettings(context: Context) {
        if (Build.VERSION.SDK_INT >= 31) open(context, Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, packageUri(context)))
    }

    val isSamsung = Build.MANUFACTURER.equals("samsung", ignoreCase = true)

    /** One UI version on Samsung firmware (e.g. "6.1"), or null when it cannot be read. */
    fun oneUi(): String? = runCatching {
        val code = Build.VERSION::class.java.getDeclaredField("SEM_PLATFORM_INT").getInt(null) - 90000
        if (code < 0) null else "${code / 10000}.${code % 10000 / 100}"
    }.getOrNull()

    private fun open(context: Context, intent: Intent) {
        try {
            context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: Exception) {
            Toast.makeText(context, "This screen is not available on your device. Open it from Settings.", Toast.LENGTH_LONG).show()
        }
    }

    fun aboutPhone(context: Context) = open(context, Intent(Settings.ACTION_DEVICE_INFO_SETTINGS))
    fun developerOptions(context: Context) = open(context, Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS))
    fun locationSettings(context: Context) = open(context, Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
    private fun packageUri(context: Context) = Uri.parse("package:${context.packageName}")
    fun overlaySettings(context: Context) = open(context, Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, packageUri(context)))
    fun appDetails(context: Context) = open(context, Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, packageUri(context)))
    fun batterySettings(context: Context) = open(context, Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
    fun notificationSettings(context: Context) =
        open(context, Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))

    fun developerEnabled(context: Context) =
        Settings.Global.getInt(context.contentResolver, Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, 0) == 1

    /** Phones with little memory, or Android 9, skip shadows and ambient light. */
    fun lite(context: Context) = Build.VERSION.SDK_INT < 29 || context.getSystemService(ActivityManager::class.java).isLowRamDevice

    fun name(): String {
        val maker = Build.MANUFACTURER.replaceFirstChar { it.uppercase() }
        return if (Build.MODEL.startsWith(maker, true)) Build.MODEL else "$maker ${Build.MODEL}"
    }

    fun openPage(context: Context, url: String) = open(context, Intent(Intent.ACTION_VIEW, Uri.parse(url)))

    fun battery(context: Context): Check {
        val free = context.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(context.packageName)
        val restricted = context.getSystemService(ActivityManager::class.java).isBackgroundRestricted
        return Check("Battery", if (restricted) Level.FAIL else should(free), when {
            restricted -> "Background use is restricted, so sessions will stop"
            free -> "Unrestricted"
            else -> "Recommended: set to Unrestricted for long sessions"
        }, ::appDetails)
    }

    fun requirements(context: Context): List<Check> {
        val mock = AndroidMockSink.isMockAuthorized(context)
        val fine = AndroidMockSink.hasFineLocation(context)
        val on = context.getSystemService(LocationManager::class.java).isLocationEnabled
        val notes = hasNotifications(context)
        return listOf(
            Check("Mock location app", must(mock), if (mock) "Larp GPS is selected" else "Not selected in Developer options", ::developerOptions),
            Check("Precise location", must(fine), if (fine) "Allowed" else "Not allowed", ::appDetails),
            Check("Location switch", must(on), if (on) "On" else "Off", ::locationSettings),
            Check("Notifications", should(notes), if (notes) "Allowed" else "Off: you will not see the Stop button in the shade", ::notificationSettings),
        )
    }

    fun optional(context: Context): List<Check> {
        val overlay = Settings.canDrawOverlays(context)
        val wanted = context.larp.settings.value.overlayEnabled
        val exact = com.larpgps.app.sim.Scheduler.canExact(context)
        return listOf(
            battery(context),
            Check("Floating joystick", if (overlay) Level.PASS else if (wanted) Level.WARN else Level.INFO,
                if (overlay) "Allowed" else if (wanted) "Turned on, but not allowed over other apps" else "Not needed unless you turn it on", ::overlaySettings),
            Check("Schedule timing", if (exact) Level.PASS else Level.INFO, if (exact) "Exact" else "Schedules may run a few minutes late", ::exactAlarmSettings),
        )
    }

    /** What the engine, service, map and update checker last reported. Nothing here is assumed to work. */
    fun systems(context: Context): List<Check> {
        val app = context.larp
        val sim = app.simulator.state.value
        val updates = app.settings.value.updates
        return listOf(
            when {
                sim.status == com.larpgps.app.sim.Status.ERROR -> Check("Location engine", Level.FAIL, sim.error ?: "Stopped by an error")
                sim.running && System.currentTimeMillis() - sim.lastUpdateAt < 6000 -> Check("Location engine", Level.PASS, "Sending locations")
                sim.running -> Check("Location engine", Level.WARN, "Running, but no recent update")
                else -> Check("Location engine", Level.INFO, "Idle")
            },
            when {
                SimService.alive -> Check("Background service", Level.PASS, "Running")
                sim.running -> Check("Background service", Level.FAIL, "Not running although a session is active")
                else -> Check("Background service", Level.INFO, "Idle until a simulation starts")
            },
            Check("Map provider", when (app.mapStatus) { "Working" -> Level.PASS; "Could not load" -> Level.WARN; else -> Level.INFO }, app.mapStatus),
            Check("Update checker", if (updates.problem != null) Level.WARN else if (updates.checkedAt == 0L) Level.INFO else Level.PASS, updates.status(BuildConfig.VERSION_NAME)),
        )
    }

    fun facts(): List<Pair<String, String>> = listOfNotNull(
        "Larp GPS" to "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
        "Phone" to name(),
        "Android" to "${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
        oneUi()?.let { "One UI" to it },
    )

    /** Contains no coordinates, place names, history or web addresses. */
    fun report(context: Context): String = buildString {
        appendLine("Larp GPS diagnostic report")
        facts().forEach { (k, v) -> appendLine("$k: $v") }
        appendLine()
        (requirements(context) + optional(context) + systems(context)).forEach { appendLine("[${it.level}] ${it.title}: ${ErrorLog.redact(it.detail)}") }
        appendLine().appendLine("Recent errors")
        ErrorLog.recent().ifEmpty { listOf("None") }.forEach { appendLine(ErrorLog.redact(it)) }
    }

    /**
     * Runs a real session for a moment: the location must be readable back from Android and the
     * service must keep it going by itself. Always ends by returning to the real GPS.
     */
    suspend fun setupCheck(context: Context, show: (List<Check>) -> Unit) {
        val sim = context.larp.simulator
        val before = requirements(context)
        val after = optional(context).take(2)
        fun publish(engine: Check, service: Check) = show(before + engine + service + after)
        fun engine(level: Level, detail: String) = Check("Location engine", level, detail)
        fun service(level: Level, detail: String) = Check("Background service", level, detail)
        SimService.issue(context)?.let {
            return publish(engine(Level.FAIL, "Not tested: ${it.message}"), service(Level.FAIL, "Not tested yet"))
        }
        if (sim.state.value.running) {
            val s = systems(context)
            return publish(s[0], s[1])
        }
        publish(engine(Level.BUSY, "Sending a test location"), service(Level.BUSY, "Starting"))
        val target = GeoPoint(48.8584, 2.2945)
        try {
            SimService.start(context, target, SimService.TEST_NAME)?.let {
                return publish(engine(Level.FAIL, it), service(Level.FAIL, "Not started"))
            }
            val first = sim.state.value.lastUpdateAt
            val serviceOk = withTimeoutOrNull(6000) {
                while (!(SimService.alive && sim.state.value.lastUpdateAt > first)) delay(100)
                true
            } == true
            @SuppressLint("MissingPermission")
            val read = runCatching { context.getSystemService(LocationManager::class.java).getLastKnownLocation(LocationManager.GPS_PROVIDER) }.getOrNull()
            val engineOk = read != null && Geo.distance(GeoPoint(read.latitude, read.longitude), target) < 50
            publish(
                engine(must(engineOk), if (engineOk) "Test location sent and read back" else "Android did not report the test location"),
                service(must(serviceOk), if (serviceOk) "Started and kept the location updated" else "Did not start in time"))
        } finally {
            if (sim.state.value.name == SimService.TEST_NAME) sim.stop()
        }
    }
}
