package com.larpgps.app.data

import android.content.Context
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.larpgps.app.core.GeoPoint
import com.larpgps.app.core.RouteEnd
import com.larpgps.app.core.SpeedProfile
import com.larpgps.app.core.SpeedUnit
import com.larpgps.app.core.TravelMode
import com.larpgps.app.net.UpdateInfo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.json.JSONObject

// A damaged file is replaced instead of blocking every later save.
private val Context.store by preferencesDataStore("larp_settings", ReplaceFileCorruptionHandler { emptyPreferences() })

enum class MapStyle(val label: String) { DARK("Dark"), STANDARD("Standard"), SATELLITE("Satellite") }

data class Selection(val point: GeoPoint, val name: String, val region: String = "")

data class Settings(
    val accent: Float = 1f,
    val glass: Float = 0.8f,
    val amoled: Boolean = true,
    val reducedMotion: Boolean = false,
    val haptics: Boolean = true,
    val mapStyle: MapStyle = MapStyle.DARK,
    val navCompat: Boolean = false,
    val moveByDefault: Boolean = false,
    val speedMps: Double = SpeedProfile.WALK.mps,
    val unit: SpeedUnit = SpeedUnit.KMH,
    val updateMs: Int = 500,
    val sensitivity: Float = 1f,
    val deadZone: Float = 0.12f,
    val routeEnd: RouteEnd = RouteEnd.STOP,
    val joystickSize: Float = 150f,
    val joystickOpacity: Float = 0.9f,
    val joystickX: Float = 0f,
    val joystickY: Float = 0f,
    val overlayEnabled: Boolean = false,
    val overlaySize: Float = 140f,
    val overlayOpacity: Float = 0.85f,
    val overlayX: Int = 40,
    val overlayY: Int = 400,
    val overlayControls: Boolean = true,
    val overlayCollapsed: Boolean = false,
    val historyEnabled: Boolean = true,
    val onboarded: Boolean = false,
    val selection: Selection? = null,
    val satelliteUrl: String = "",
    val satelliteAttribution: String = "",
    val sessionOpen: Boolean = false,
    val theme: ThemeId = ThemeId.AMETHYST,
    val customAccent: Int = 0xFFF59E0B.toInt(),
    val animation: Float = 1f,
    val joystickEnabled: Boolean = false,
    val confirmStart: Boolean = false,
    val timerMinutes: Int = 0,
    val compact: Boolean = false,
    val showZoom: Boolean = false,
    /** Last map view as "lat,lon,zoom". */
    val camera: String = "",
    val travelMode: TravelMode = TravelMode.DRIVE,
    val areaRadius: Float = 500f,
    val updates: UpdateInfo = UpdateInfo(),
) {
    val palette get() = Themes.palette(theme, customAccent, amoled)

    fun toJson(): String = JSONObject().apply {
        put("accent", accent.toDouble()); put("glass", glass.toDouble()); put("amoled", amoled)
        put("reducedMotion", reducedMotion); put("haptics", haptics); put("mapStyle", mapStyle.name)
        put("navCompat", navCompat); put("moveByDefault", moveByDefault); put("speedMps", speedMps)
        put("unit", unit.name); put("updateMs", updateMs); put("sensitivity", sensitivity.toDouble())
        put("deadZone", deadZone.toDouble()); put("routeEnd", routeEnd.name)
        put("joystickSize", joystickSize.toDouble()); put("joystickOpacity", joystickOpacity.toDouble())
        put("joystickX", joystickX.toDouble()); put("joystickY", joystickY.toDouble())
        put("overlayEnabled", overlayEnabled); put("overlaySize", overlaySize.toDouble())
        put("overlayOpacity", overlayOpacity.toDouble()); put("overlayX", overlayX); put("overlayY", overlayY)
        put("overlayControls", overlayControls); put("overlayCollapsed", overlayCollapsed)
        put("historyEnabled", historyEnabled); put("onboarded", onboarded)
        selection?.let { put("sel", JSONObject().put("lat", it.point.lat).put("lon", it.point.lon).put("name", it.name).put("region", it.region)) }
        put("satelliteUrl", satelliteUrl); put("satelliteAttribution", satelliteAttribution); put("sessionOpen", sessionOpen)
        put("theme", theme.name); put("customAccent", customAccent); put("animation", animation.toDouble())
        put("joystickEnabled", joystickEnabled); put("confirmStart", confirmStart); put("timerMinutes", timerMinutes)
        put("compact", compact); put("showZoom", showZoom); put("camera", camera); put("travelMode", travelMode.name); put("areaRadius", areaRadius.toDouble())
        put("updates", updates.toJson())
    }.toString()

    companion object {
        fun fromJson(text: String): Settings = runCatching {
            val j = JSONObject(text)
            val d = Settings()
            fun f(k: String, v: Float) = j.optDouble(k, v.toDouble()).toFloat()
            Settings(
                f("accent", d.accent), f("glass", d.glass), j.optBoolean("amoled", d.amoled),
                j.optBoolean("reducedMotion"), j.optBoolean("haptics", true),
                enumOr(j.optString("mapStyle"), d.mapStyle), j.optBoolean("navCompat"), j.optBoolean("moveByDefault"),
                j.optDouble("speedMps", d.speedMps), enumOr(j.optString("unit"), d.unit), j.optInt("updateMs", d.updateMs),
                f("sensitivity", d.sensitivity), f("deadZone", d.deadZone), enumOr(j.optString("routeEnd"), d.routeEnd),
                f("joystickSize", d.joystickSize), f("joystickOpacity", d.joystickOpacity), f("joystickX", 0f), f("joystickY", 0f),
                j.optBoolean("overlayEnabled"), f("overlaySize", d.overlaySize), f("overlayOpacity", d.overlayOpacity),
                j.optInt("overlayX", d.overlayX), j.optInt("overlayY", d.overlayY),
                j.optBoolean("overlayControls", true), j.optBoolean("overlayCollapsed"),
                j.optBoolean("historyEnabled", true), j.optBoolean("onboarded"),
                j.optJSONObject("sel")?.let { Selection(GeoPoint(it.optDouble("lat"), it.optDouble("lon")), it.optString("name"), it.optString("region")) }
                    ?.takeIf { it.point.isValid },
                j.optString("satelliteUrl"), j.optString("satelliteAttribution"), j.optBoolean("sessionOpen"),
                enumOr(j.optString("theme"), d.theme), j.optInt("customAccent", d.customAccent), f("animation", 1f),
                j.optBoolean("joystickEnabled"), j.optBoolean("confirmStart"), j.optInt("timerMinutes"),
                j.optBoolean("compact"), j.optBoolean("showZoom"), j.optString("camera"), enumOr(j.optString("travelMode"), d.travelMode), f("areaRadius", d.areaRadius),
                UpdateInfo.fromJson(j.optJSONObject("updates")),
            )
        }.getOrDefault(Settings())

        private inline fun <reified T : Enum<T>> enumOr(name: String, fallback: T) =
            enumValues<T>().firstOrNull { it.name == name } ?: fallback
    }
}

class SettingsStore(private val context: Context, scope: CoroutineScope) {
    private val key = stringPreferencesKey("json")
    private val _flow = MutableStateFlow(
        // Small one-off read so services and the tile never act on default values.
        runBlocking { runCatching { context.store.data.first()[key] }.getOrNull() }?.let(Settings::fromJson) ?: Settings()
    )
    val flow: StateFlow<Settings> = _flow.asStateFlow()
    val value get() = _flow.value

    init {
        // One writer: the first change is saved at once, then at most five a second while a slider is dragged.
        scope.launch {
            _flow.drop(1).collect { s ->
                try { context.store.edit { it[key] = s.toJson() } }
                catch (e: CancellationException) { throw e }
                catch (e: Exception) { ErrorLog.add("Settings", e, "Save failed") }
                delay(200)
            }
        }
    }

    fun update(change: (Settings) -> Settings) = _flow.update(change)
}
