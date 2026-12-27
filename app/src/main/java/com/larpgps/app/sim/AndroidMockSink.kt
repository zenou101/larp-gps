package com.larpgps.app.sim

import android.Manifest
import android.annotation.SuppressLint
import android.app.AppOpsManager
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.location.provider.ProviderProperties
import android.os.Build
import android.os.Process
import android.os.SystemClock
import android.util.Log
import com.google.android.gms.location.LocationServices
import com.larpgps.app.core.Fix

/**
 * Feeds Android's official test providers (GPS, network, and fused on Android 12+) and
 * Google Play services' mock mode. Every location is flagged as mock by the system.
 */
@SuppressLint("MissingPermission")
class AndroidMockSink(private val context: Context) : LocationSink {
    private val manager = context.getSystemService(LocationManager::class.java)
    private val fused by lazy { LocationServices.getFusedLocationProviderClient(context) }
    private val active = mutableListOf<String>()
    private var fusedOn = false

    private val candidates: List<String>
        get() = buildList {
            add(LocationManager.GPS_PROVIDER)
            add(LocationManager.NETWORK_PROVIDER)
            if (Build.VERSION.SDK_INT >= 31) add(LocationManager.FUSED_PROVIDER)
        }

    override fun open() {
        if (active.isNotEmpty()) return
        if (!isMockAuthorized(context)) throw SecurityException("mock location not authorised")
        for (name in candidates) {
            try {
                runCatching { manager.removeTestProvider(name) }
                add(name)
                manager.setTestProviderEnabled(name, true)
                active += name
            } catch (e: SecurityException) {
                throw e
            } catch (e: Exception) {
                // GPS is essential; the others are best effort because some firmware lacks them.
                if (name == LocationManager.GPS_PROVIDER) throw e
                Log.w(TAG, "No test provider for $name", e)
            }
        }
        if (hasFineLocation(context)) {
            fusedOn = true
            fused.setMockMode(true).addOnFailureListener { fusedOn = false; Log.w(TAG, "Fused mock mode unavailable", it) }
        }
    }

    // The ProviderProperties values equal the old Criteria ones and are inlined, so one call serves every API level.
    @SuppressLint("InlinedApi")
    private fun add(name: String) = manager.addTestProvider(
        name, false, false, false, false, true, true, true,
        ProviderProperties.POWER_USAGE_LOW, ProviderProperties.ACCURACY_FINE,
    )

    override fun push(fix: Fix) {
        check(active.isNotEmpty()) { "Mock providers are not open" }
        if (!manager.isLocationEnabled) throw LocationOffException()
        val lost = active.filter { name ->
            try {
                manager.setTestProviderLocation(name, location(name, fix))
                false
            } catch (e: Exception) {
                // Losing a secondary provider should not end a session that GPS is still serving.
                if (e is SecurityException || name == LocationManager.GPS_PROVIDER) throw e
                Log.w(TAG, "$name stopped accepting locations", e)
                true
            }
        }
        active -= lost.toSet()
        if (fusedOn) runCatching { fused.setMockLocation(location("fused", fix)) }
    }

    private fun location(provider: String, fix: Fix) = Location(provider).apply {
        latitude = fix.point.lat
        longitude = fix.point.lon
        accuracy = 4f
        altitude = fix.altitude
        speed = fix.speed.toFloat()
        bearing = fix.bearing.toFloat()
        time = System.currentTimeMillis()
        elapsedRealtimeNanos = SystemClock.elapsedRealtimeNanos()
        verticalAccuracyMeters = 6f
        speedAccuracyMetersPerSecond = 0.5f
        bearingAccuracyDegrees = 5f
    }

    override fun close() {
        // Try every candidate, not just [active], to clear providers left by a killed process.
        for (name in candidates) {
            runCatching { manager.setTestProviderEnabled(name, false) }
            runCatching { manager.removeTestProvider(name) }
        }
        active.clear()
        if (hasFineLocation(context)) runCatching { fused.setMockMode(false) }
        fusedOn = false
    }

    companion object {
        private const val TAG = "MockSink"

        fun isMockAuthorized(context: Context): Boolean = runCatching {
            val ops = context.getSystemService(AppOpsManager::class.java)
            @Suppress("DEPRECATION") // The replacement needs a newer API level than this app supports.
            val mode = if (Build.VERSION.SDK_INT >= 29) {
                ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_MOCK_LOCATION, Process.myUid(), context.packageName)
            } else {
                ops.checkOpNoThrow(AppOpsManager.OPSTR_MOCK_LOCATION, Process.myUid(), context.packageName)
            }
            mode == AppOpsManager.MODE_ALLOWED
        }.getOrDefault(false)

        fun hasFineLocation(context: Context) =
            context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
    }
}
