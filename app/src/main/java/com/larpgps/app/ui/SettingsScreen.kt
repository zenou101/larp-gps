package com.larpgps.app.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.larpgps.app.BuildConfig
import com.larpgps.app.data.MapStyle
import com.larpgps.app.data.Settings
import org.maplibre.android.offline.OfflineManager
import kotlin.math.roundToInt

@Composable
fun SettingsScreen(vm: MainViewModel, bottom: androidx.compose.ui.unit.Dp) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    var page by rememberSaveable { mutableStateOf<String?>(null) }
    BackHandler(page != null) { page = null }
    Column(Modifier.fillMaxSize().statusBarsPadding().padding(horizontal = 16.dp)) {
        Header(page ?: "Settings", onBack = if (page != null) ({ page = null }) else null)
        key(page) {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = bottom)) {
                when (page) {
                    null -> Root(vm, settings) { page = it }
                    "Diagnostics" -> Diagnostics()
                    else -> Article(page!!)
                }
            }
        }
    }
}

@Composable
private fun Article(title: String) {
    val context = LocalContext.current
    Text(
        when (title) {
            "Battery guide" -> Guides.battery(Device.isSamsung)
            "Mock location setup" -> Guides.developerOptions(Device.isSamsung) + "\n\n" + Guides.MOCK_APP
            "Quick Settings tile" -> Guides.TILE
            "Troubleshooting" -> Guides.TROUBLESHOOTING
            "Privacy policy" -> Guides.PRIVACY
            "Network providers" -> Guides.NETWORK
            "Map attribution" -> Guides.ATTRIBUTION
            "Open-source licenses" -> Guides.LICENSES
            else -> Guides.DEVELOPER
        },
        Modifier.padding(vertical = 8.dp),
    )
    if (title == "Battery guide") {
        Pill("Open app info", Modifier.fillMaxWidth().padding(top = 8.dp)) { Device.appDetails(context) }
        Pill("Battery optimisation list", Modifier.fillMaxWidth().padding(top = 8.dp)) { Device.batterySettings(context) }
    }
    if (title == "Mock location setup") {
        Pill("Open About phone", Modifier.fillMaxWidth().padding(top = 8.dp)) { Device.aboutPhone(context) }
        Pill("Open Developer options", Modifier.fillMaxWidth().padding(top = 8.dp)) { Device.developerOptions(context) }
    }
}

@Composable
fun Diagnostics() {
    val context = LocalContext.current
    var checks by remember { mutableStateOf(Device.diagnostics(context)) }
    var facts by remember { mutableStateOf(Device.facts(context)) }
    var test by remember { mutableStateOf<Check?>(null) }
    fun refresh() { checks = Device.diagnostics(context); facts = Device.facts(context) }
    LifecycleResumeEffect(Unit) { refresh(); onPauseOrDispose {} }
    LaunchedEffect(Unit) { while (true) { kotlinx.coroutines.delay(2000); refresh() } }
    Section("Checks") { (checks + listOfNotNull(test)).forEach { CheckRow(it) } }
    Section("Device") {
        facts.forEach { (k, v) ->
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) { Text(k, Modifier.weight(1f), color = Muted); Text(v) }
        }
    }
    Pill("Run setup test", Modifier.fillMaxWidth().padding(top = 12.dp), kind = Kind.PRIMARY) { test = Device.verify(context); refresh() }
}

@Composable
fun CheckRow(check: Check) {
    val context = LocalContext.current
    val fix = check.fix?.takeUnless { check.ok }
    Row(Modifier.fillMaxWidth().then(if (fix != null) Modifier.clickable(onClickLabel = "Fix ${check.title}") { fix(context) } else Modifier)
        .padding(horizontal = 16.dp, vertical = 9.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
        Icon(if (check.ok) Icons.Check else Icons.Alert, if (check.ok) "OK" else "Needs attention", Modifier.size(19.dp), if (check.ok) Success else Danger)
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(check.title)
            Text(check.detail, color = Muted, style = MaterialTheme.typography.bodySmall)
        }
        if (fix != null) Text("Fix", color = AccentLight, style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
private fun Root(vm: MainViewModel, s: Settings, open: (String) -> Unit) {
    val context = LocalContext.current
    var clearing by remember { mutableStateOf(false) }
    var canOverlay by remember { mutableStateOf(android.provider.Settings.canDrawOverlays(context)) }
    LifecycleResumeEffect(Unit) { canOverlay = android.provider.Settings.canDrawOverlays(context); onPauseOrDispose {} }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { it?.let(vm::exportFavorites) }
    val import = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(vm::importFavorites) }
    fun percent(v: Float) = "${(v * 100).roundToInt()}%"

    Section("Theme") { ThemePicker(vm, s) }
    Section("Appearance") {
        SliderRow("Glow intensity", s.accent, 0f..2f, percent(s.accent)) { v -> vm.update { it.copy(accent = v) } }
        SliderRow("Glass transparency", s.glass, 0f..1f, percent(s.glass)) { v -> vm.update { it.copy(glass = v) } }
        SliderRow("Animation intensity", s.animation, 0f..1f, percent(s.animation)) { v -> vm.update { it.copy(animation = v) } }
        ToggleRow("Reduced motion", s.reducedMotion, "Turns off pulses, springs and transitions") { v -> vm.update { it.copy(reducedMotion = v) } }
        ToggleRow("Haptic feedback", s.haptics) { v -> vm.update { it.copy(haptics = v) } }
        ToggleRow("AMOLED black", s.amoled, "Pure black behind menus on dark themes") { v -> vm.update { it.copy(amoled = v) } }
        ToggleRow("Compact mode", s.compact, "Smaller navigation and controls") { v -> vm.update { it.copy(compact = v) } }
        ToggleRow("Zoom buttons on map", s.showZoom, "Pinch to zoom always works") { v -> vm.update { it.copy(showZoom = v) } }
        ToggleRow("Extra navigation spacing", s.navCompat, "Lifts controls above gesture bars or buttons") { v -> vm.update { it.copy(navCompat = v) } }
    }
    Section("Map") {
        ChipRow(MapStyle.entries.toList(), s.mapStyle, { if (it == MapStyle.DARK) "Themed" else it.label }, Modifier.padding(16.dp, 8.dp)) { v -> vm.update { it.copy(mapStyle = v) } }
        Column(Modifier.padding(16.dp, 4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Custom satellite provider (optional)", color = Muted, style = MaterialTheme.typography.bodySmall)
            var url by remember { mutableStateOf(s.satelliteUrl) }
            Field(url, { url = it.trim(); if (url.isEmpty() || validTileTemplate(url)) vm.update { c -> c.copy(satelliteUrl = url) } }, "https://…/{z}/{x}/{y}.jpg")
            if (url.isNotEmpty() && !validTileTemplate(url)) Text("Needs https and {z}, {x}, {y}.", color = Danger, style = MaterialTheme.typography.bodySmall)
            if (s.satelliteUrl.isNotEmpty()) Field(s.satelliteAttribution, { v -> vm.update { it.copy(satelliteAttribution = v.take(200)) } }, "Attribution required by that provider")
        }
    }
    Section("Joystick") {
        ToggleRow("Joystick on the map", s.joystickEnabled, "Shown only while a simulation runs") { v -> vm.update { it.copy(joystickEnabled = v) } }
        if (s.joystickEnabled) {
            SliderRow("Size", s.joystickSize, 110f..220f, "${s.joystickSize.roundToInt()} dp") { v -> vm.update { it.copy(joystickSize = v) } }
            SliderRow("Opacity", s.joystickOpacity, 0.3f..1f, percent(s.joystickOpacity)) { v -> vm.update { it.copy(joystickOpacity = v) } }
        }
        SliderRow("Sensitivity", s.sensitivity, 0.5f..2f, percent(s.sensitivity)) { v -> vm.update { it.copy(sensitivity = v) } }
        SliderRow("Dead zone", s.deadZone, 0f..0.4f, percent(s.deadZone)) { v -> vm.update { it.copy(deadZone = v) } }
    }
    Section("Simulation") {
        LinkRow("Reset to normal GPS", "Stops everything and removes the mock providers") { vm.resetGps() }
        ToggleRow("Confirm before starting", s.confirmStart) { v -> vm.update { it.copy(confirmStart = v) } }
        Text("Session timer", Modifier.padding(16.dp, 6.dp))
        TimerChips(s.timerMinutes, Modifier.padding(horizontal = 16.dp)) { vm.setTimer(it) }
        Text("Default for a new destination while running", Modifier.padding(16.dp, 8.dp), color = Muted, style = MaterialTheme.typography.bodySmall)
        ChipRow(listOf(false, true), s.moveByDefault, { if (it) "Move there" else "Jump there" }, Modifier.padding(horizontal = 16.dp)) { v ->
            vm.update { it.copy(moveByDefault = v) }
        }
        Column(Modifier.padding(16.dp, 10.dp)) { Text("Default speed and units"); SpeedControl(vm, s) }
        SliderRow("Update interval", s.updateMs.toFloat(), 100f..2000f, "${s.updateMs} ms") { v -> vm.update { it.copy(updateMs = (v / 100).roundToInt() * 100) } }
    }
    Section("Floating joystick (over other apps)") {
        ToggleRow("Show over other apps", s.overlayEnabled,
            if (s.overlayEnabled && !canOverlay) "Permission missing: allow display over other apps" else "Appears while a simulation runs and you leave Larp GPS") { v ->
            vm.update { it.copy(overlayEnabled = v) }
            if (v && !canOverlay) Device.overlaySettings(context)
        }
        if (s.overlayEnabled && !canOverlay) LinkRow("Grant overlay permission") { Device.overlaySettings(context) }
        SliderRow("Size", s.overlaySize, 110f..200f, "${s.overlaySize.roundToInt()} dp") { v -> vm.update { it.copy(overlaySize = v) } }
        SliderRow("Opacity", s.overlayOpacity, 0.3f..1f, percent(s.overlayOpacity)) { v -> vm.update { it.copy(overlayOpacity = v) } }
        ToggleRow("Speed, pause and stop controls", s.overlayControls) { v -> vm.update { it.copy(overlayControls = v) } }
        ToggleRow("Start collapsed", s.overlayCollapsed) { v -> vm.update { it.copy(overlayCollapsed = v) } }
        LinkRow("Reset position") { vm.update { it.copy(overlayX = 40, overlayY = 400) }; vm.toast = "Position reset" }
    }
    Section("Privacy") {
        ToggleRow("Keep location history", s.historyEnabled) { v -> vm.update { it.copy(historyEnabled = v) } }
        LinkRow("Export saved locations") { export.launch("larpgps-saved.json") }
        LinkRow("Import saved locations") { import.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) }
        LinkRow("Clear cached map data") {
            OfflineManager.getInstance(context).clearAmbientCache(object : OfflineManager.FileSourceCallback {
                override fun onSuccess() { vm.toast = "Map cache cleared" }
                override fun onError(message: String) { vm.toast = "Could not clear the cache: $message" }
            })
        }
        LinkRow("Clear local data", "Saved places, routes, schedules, history and searches") { clearing = true }
        LinkRow("Privacy policy") { open("Privacy policy") }
        LinkRow("Network providers") { open("Network providers") }
    }
    Section("Compatibility") {
        LinkRow("Permission diagnostics") { open("Diagnostics") }
        LinkRow(if (Device.isSamsung) "Samsung battery guide" else "Battery guide") { open("Battery guide") }
        LinkRow("Mock location setup") { open("Mock location setup") }
        LinkRow("Quick Settings tile") { open("Quick Settings tile") }
        LinkRow("Background service troubleshooting") { open("Troubleshooting") }
        LinkRow("Device information") { open("Diagnostics") }
        LinkRow("Run setup wizard again") { vm.update { it.copy(onboarded = false) } }
    }
    Section("About") {
        Text("Version ${BuildConfig.VERSION_NAME} (build ${BuildConfig.VERSION_CODE})", Modifier.padding(16.dp, 10.dp))
        LinkRow("Open-source licenses") { open("Open-source licenses") }
        LinkRow("Map attribution") { open("Map attribution") }
        LinkRow("Developer information") { open("Developer information") }
    }
    if (clearing) Confirm("Clear local data?", "This stops any simulation and permanently deletes saved places, folders, routes, history and recent searches.", "Clear everything", { clearing = false }) { vm.clearAllData() }
}
