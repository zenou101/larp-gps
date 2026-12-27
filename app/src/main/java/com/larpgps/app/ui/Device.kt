package com.larpgps.app.ui

import android.Manifest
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
import com.larpgps.app.core.Fix
import com.larpgps.app.larp
import com.larpgps.app.sim.AndroidMockSink

data class Check(val title: String, val ok: Boolean, val detail: String, val fix: ((Context) -> Unit)? = null)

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

    fun diagnostics(context: Context): List<Check> {
        val location = context.getSystemService(LocationManager::class.java)
        val unrestricted = context.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(context.packageName)
        val restricted = context.getSystemService(ActivityManager::class.java).isBackgroundRestricted
        val sim = context.larp.simulator.state.value
        val mock = AndroidMockSink.isMockAuthorized(context)
        val fine = AndroidMockSink.hasFineLocation(context)
        val exact = com.larpgps.app.sim.Scheduler.canExact(context)
        return listOf(
            Check("Mock location app", mock, if (mock) "Larp GPS is selected" else "Not selected in Developer options", ::developerOptions),
            Check("Precise location permission", fine, if (fine) "Granted" else "Not granted", ::appDetails),
            Check("Location services", location.isLocationEnabled, if (location.isLocationEnabled) "On" else "Off", ::locationSettings),
            Check("Notifications", hasNotifications(context), if (hasNotifications(context)) "Allowed" else "Not allowed", ::notificationSettings),
            Check("Floating joystick permission", Settings.canDrawOverlays(context), if (Settings.canDrawOverlays(context)) "Allowed" else "Optional, not allowed", ::overlaySettings),
            Check("Scheduled route timing", exact, if (exact) "Exact" else "Optional: schedules may run a few minutes late", ::exactAlarmSettings),
            Check("Background service", true, if (sim.running) "Running" else "Idle (starts with a simulation)"),
            Check("Battery restrictions", !restricted && unrestricted, when {
                restricted -> "Background activity is restricted"
                unrestricted -> "Unrestricted"
                else -> "Optimised: Android may pause long sessions"
            }, ::appDetails),
        )
    }

    fun facts(context: Context): List<Pair<String, String>> {
        val last = context.larp.simulator.state.value.lastUpdateAt
        return listOfNotNull(
            "Android version" to "${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
            oneUi()?.let { "One UI version" to it },
            "Device model" to "${Build.MANUFACTURER} ${Build.MODEL}",
            "Last successful update" to if (last == 0L) "None this session" else java.text.DateFormat.getTimeInstance().format(java.util.Date(last)),
        )
    }

    /** Publishes one test fix and reads it back, then releases the providers. */
    fun verify(context: Context): Check {
        fun fail(why: String) = Check("Setup test", false, why)
        if (context.larp.simulator.state.value.running) return Check("Setup test", true, "A simulation is already running")
        com.larpgps.app.sim.SimService.blocker(context)?.let { return fail(it) }
        val sink = AndroidMockSink(context)
        return try {
            val target = GeoPoint(48.8584, 2.2945)
            sink.open()
            sink.push(Fix(target))
            @Suppress("MissingPermission")
            val read = context.getSystemService(LocationManager::class.java).getLastKnownLocation(LocationManager.GPS_PROVIDER)
            if (read != null && kotlin.math.abs(read.latitude - target.lat) < 1e-4) Check("Setup test", true, "A test location was published and read back")
            else fail("The test location was not reported back by Android")
        } catch (e: Exception) {
            fail(e.message ?: "Android rejected the test location")
        } finally {
            sink.close()
        }
    }
}
