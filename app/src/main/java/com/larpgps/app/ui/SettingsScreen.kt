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
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.larpgps.app.BuildConfig
import com.larpgps.app.data.ErrorLog
import com.larpgps.app.data.MapStyle
import com.larpgps.app.data.Settings
import org.maplibre.android.offline.OfflineManager
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** Opens one level at a time; [page] is a path such as "Setup and help/Battery guide". */
@Composable
fun SettingsScreen(vm: MainViewModel, bottom: androidx.compose.ui.unit.Dp) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    var page by rememberSaveable { mutableStateOf("") }
    fun back() { page = page.substringBeforeLast('/', "") }
    fun open(name: String) { page = if (page.isEmpty()) name else "$page/$name" }
    BackHandler(page.isNotEmpty()) { back() }
    val title = page.substringAfterLast('/')
    Column(Modifier.fillMaxSize().statusBarsPadding().padding(horizontal = 16.dp)) {
        Header(title.ifEmpty { "Settings" }, onBack = if (page.isNotEmpty()) ::back else null)
        // Keeps each page's scroll position, so going back returns to the same place.
        val holder = rememberSaveableStateHolder()
        holder.SaveableStateProvider(page) {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = bottom)) {
                when (title) {
                    "" -> Root(vm, settings, ::open)
                    "Appearance" -> AppearancePage(vm, settings)
                    "Map" -> MapPage(vm, settings)
                    "Simulation" -> SimulationPage(vm, settings)
                    "Joystick" -> JoystickPage(vm, settings)
                    "Privacy and data" -> PrivacyPage(vm, settings, ::open)
                    "Setup and help" -> HelpPage(vm, ::open)
                    "Updates" -> UpdatesPage(vm, settings)
                    "Diagnostics" -> Diagnostics(vm)
                    "About" -> AboutPage(::open)
                    "Software licences" -> LicencesPage(::open)
                    in OpenSource.TEXTS -> LicenceText(OpenSource.TEXTS.getValue(title))
                    else -> Article(title)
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
            "Third-party acknowledgements" -> Guides.LICENSES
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

private val Level.icon get() = when (this) { Level.PASS -> Icons.Check; Level.FAIL -> Icons.Close; Level.WARN -> Icons.Alert; Level.INFO, Level.BUSY -> Icons.Info }

@Composable
fun Diagnostics(vm: MainViewModel) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    fun read() = listOf(Device.requirements(context), Device.optional(context), Device.systems(context))
    var groups by remember { mutableStateOf(read()) }
    var errors by remember { mutableStateOf(ErrorLog.recent()) }
    var tested by remember { mutableStateOf<List<Check>?>(null) }
    var testing by remember { mutableStateOf(false) }
    // Refreshed only while this page is on screen.
    LifecycleResumeEffect(Unit) {
        val job = scope.launch { while (true) { groups = read(); errors = ErrorLog.recent(); kotlinx.coroutines.delay(2000) } }
        onPauseOrDispose { job.cancel() }
    }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { it?.let { uri -> vm.exportDiagnostics(uri, Device.report(context)) } }

    Pill(if (testing) "Checking…" else "Run full check", Modifier.fillMaxWidth().padding(top = 4.dp), Icons.Pulse, Kind.PRIMARY, enabled = !testing) {
        testing = true
        scope.launch { try { Device.setupCheck(context) { tested = it } } finally { testing = false } }
    }
    tested?.let { Section("Full check") { it.forEach { c -> CheckRow(c) } } }
    listOf("Required", "Optional", "Right now").zip(groups).forEach { (name, checks) -> Section(name) { checks.forEach { CheckRow(it) } } }
    Section("This phone") { Column(Modifier.padding(16.dp, 6.dp)) { Device.facts().forEach { (k, v) -> Fact(k, v) } } }
    Section("Recent errors") {
        if (errors.isEmpty()) Text("None", Modifier.padding(16.dp, 10.dp), color = Muted)
        errors.take(8).forEach { Text(it, Modifier.padding(16.dp, 6.dp), color = Muted, style = MaterialTheme.typography.bodySmall) }
        if (errors.isNotEmpty()) LinkRow("Clear errors") { ErrorLog.clear(); errors = emptyList() }
    }
    Pill("Save report to a file", Modifier.fillMaxWidth().padding(top = 14.dp)) { export.launch("larpgps-report.txt") }
    Text("The report leaves out coordinates, place names and history. It is not sent anywhere.", Modifier.padding(6.dp, 10.dp), color = Muted, style = MaterialTheme.typography.bodySmall)
}

@Composable
fun CheckRow(check: Check) {
    val context = LocalContext.current
    val fix = check.fix?.takeIf { check.level == Level.FAIL || check.level == Level.WARN }
    val color = when (check.level) { Level.PASS -> Success; Level.FAIL -> Danger; Level.WARN -> Warning; else -> Muted }
    Row(Modifier.fillMaxWidth().then(if (fix != null) Modifier.clickable(onClickLabel = "Fix ${check.title}") { fix(context) } else Modifier)
        .padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
        if (check.level == Level.BUSY) CircularProgressIndicator(Modifier.size(19.dp), color = AccentLight, strokeWidth = 2.dp)
        else Icon(check.level.icon, check.level.name.lowercase(), Modifier.size(19.dp), color)
        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
            Text(check.title)
            Text(check.detail, color = Muted, style = MaterialTheme.typography.bodySmall)
        }
        if (fix != null) Text("Fix", color = AccentLight, style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
private fun Root(vm: MainViewModel, s: Settings, open: (String) -> Unit) {
    val updates = s.updates
    Section("") {
        LinkRow("Appearance", s.theme.label, Icons.Palette) { open("Appearance") }
        LinkRow("Map", if (s.mapStyle == MapStyle.DARK) "Themed" else s.mapStyle.label, Icons.Layers) { open("Map") }
        LinkRow("Simulation", "Speed, timer and confirmation", Icons.Play) { open("Simulation") }
        LinkRow("Joystick", when { s.joystickEnabled && s.overlayEnabled -> "On the map and floating"; s.joystickEnabled -> "On the map"; s.overlayEnabled -> "Floating"; else -> "Off" }, Icons.Joystick) { open("Joystick") }
    }
    Spacer(Modifier.height(14.dp))
    Section("") { LinkRow("Reset to normal GPS", "Stops everything and brings back your real location", Icons.Undo) { vm.resetGps() } }
    Spacer(Modifier.height(14.dp))
    Section("") {
        LinkRow("Privacy and data", icon = Icons.Shield) { open("Privacy and data") }
        LinkRow("Setup and help", icon = Icons.Phone) { open("Setup and help") }
        LinkRow("Diagnostics", icon = Icons.Pulse) { open("Diagnostics") }
        LinkRow("Updates", if (updates.available(BuildConfig.VERSION_NAME)) "Version ${updates.tag.trimStart('v', 'V')} is available" else null, Icons.Update) { open("Updates") }
        LinkRow("About", "Version ${BuildConfig.VERSION_NAME}", Icons.Info) { open("About") }
    }
}

@Composable
private fun AppearancePage(vm: MainViewModel, s: Settings) {
    fun percent(v: Float) = "${(v * 100).roundToInt()}%"
    Section("Theme") { ThemePicker(vm, s) }
    Section("Effects") {
        SliderRow("Glow intensity", s.accent, 0f..2f, percent(s.accent)) { v -> vm.update { it.copy(accent = v) } }
        SliderRow("Glass transparency", s.glass, 0f..1f, percent(s.glass)) { v -> vm.update { it.copy(glass = v) } }
        SliderRow("Animation intensity", s.animation, 0f..1f, percent(s.animation)) { v -> vm.update { it.copy(animation = v) } }
        ToggleRow("Reduced motion", s.reducedMotion, "Turns off pulses, springs and transitions") { v -> vm.update { it.copy(reducedMotion = v) } }
        ToggleRow("Haptic feedback", s.haptics) { v -> vm.update { it.copy(haptics = v) } }
        ToggleRow("AMOLED black", s.amoled, "Pure black behind menus on dark themes") { v -> vm.update { it.copy(amoled = v) } }
        ToggleRow("Compact mode", s.compact, "Smaller navigation and controls") { v -> vm.update { it.copy(compact = v) } }
        ToggleRow("Extra navigation spacing", s.navCompat, "Lifts controls above gesture bars or buttons") { v -> vm.update { it.copy(navCompat = v) } }
    }
}

@Composable
private fun MapPage(vm: MainViewModel, s: Settings) {
    Section("") {
        ToggleRow("Zoom buttons on map", s.showZoom, "Pinch to zoom always works") { v -> vm.update { it.copy(showZoom = v) } }
        ChipRow(MapStyle.entries.toList(), s.mapStyle, { if (it == MapStyle.DARK) "Themed" else it.label }, Modifier.padding(16.dp, 8.dp)) { v -> vm.update { it.copy(mapStyle = v) } }
        Column(Modifier.padding(16.dp, 4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Satellite photos from the free source show about 10 m per pixel, so the street map takes over when you zoom in close. A provider of your own can go closer (optional).", color = Muted, style = MaterialTheme.typography.bodySmall)
            var url by remember { mutableStateOf(s.satelliteUrl) }
            Field(url, { url = it.trim(); if (url.isEmpty() || validTileTemplate(url)) vm.update { c -> c.copy(satelliteUrl = url) } }, "https://…/{z}/{x}/{y}.jpg")
            if (url.isNotEmpty() && !validTileTemplate(url)) Text("Needs https and {z}, {x}, {y}.", color = Danger, style = MaterialTheme.typography.bodySmall)
            if (s.satelliteUrl.isNotEmpty()) Field(s.satelliteAttribution, { v -> vm.update { it.copy(satelliteAttribution = v.take(200)) } }, "Attribution required by that provider")
        }
    }
}

@Composable
private fun JoystickPage(vm: MainViewModel, s: Settings) {
    val context = LocalContext.current
    var canOverlay by remember { mutableStateOf(android.provider.Settings.canDrawOverlays(context)) }
    LifecycleResumeEffect(Unit) { canOverlay = android.provider.Settings.canDrawOverlays(context); onPauseOrDispose {} }
    fun percent(v: Float) = "${(v * 100).roundToInt()}%"
    Section("On the map") {
        ToggleRow("Joystick on the map", s.joystickEnabled, "Shown only while a simulation runs") { v -> vm.update { it.copy(joystickEnabled = v) } }
        if (s.joystickEnabled) {
            SliderRow("Size", s.joystickSize, 110f..220f, "${s.joystickSize.roundToInt()} dp") { v -> vm.update { it.copy(joystickSize = v) } }
            SliderRow("Opacity", s.joystickOpacity, 0.3f..1f, percent(s.joystickOpacity)) { v -> vm.update { it.copy(joystickOpacity = v) } }
        }
        SliderRow("Sensitivity", s.sensitivity, 0.5f..2f, percent(s.sensitivity)) { v -> vm.update { it.copy(sensitivity = v) } }
        SliderRow("Dead zone", s.deadZone, 0f..0.4f, percent(s.deadZone)) { v -> vm.update { it.copy(deadZone = v) } }
    }
    Section("Floating, over other apps") {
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
}

@Composable
private fun SimulationPage(vm: MainViewModel, s: Settings) {
    Section("") {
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
}

@Composable
private fun PrivacyPage(vm: MainViewModel, s: Settings, open: (String) -> Unit) {
    val context = LocalContext.current
    var clearing by remember { mutableStateOf(false) }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { it?.let(vm::exportFavorites) }
    val import = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(vm::importFavorites) }
    Section("") {
        ToggleRow("Keep location history", s.historyEnabled) { v -> vm.update { it.copy(historyEnabled = v) } }
        LinkRow("Export saved locations") { export.launch("larpgps-saved.json") }
        LinkRow("Import saved locations") { import.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) }
        LinkRow("Clear cached map data") {
            OfflineManager.getInstance(context).clearAmbientCache(object : OfflineManager.FileSourceCallback {
                override fun onSuccess() { vm.toast = "Map cache cleared" }
                override fun onError(message: String) { com.larpgps.app.data.ErrorLog.add("Map", null, message); vm.toast = "The map cache could not be cleared" }
            })
        }
        LinkRow("Clear local data", "Saved places, routes, schedules, history and searches") { clearing = true }
        LinkRow("Privacy policy") { open("Privacy policy") }
        LinkRow("Network providers") { open("Network providers") }
    }
    if (clearing) Confirm("Clear local data?", "This stops any simulation and permanently deletes saved places, folders, routes, schedules, history and recent searches.", "Clear everything", { clearing = false }) { vm.clearAllData() }
}

@Composable
private fun HelpPage(vm: MainViewModel, open: (String) -> Unit) {
    Section("") {
        LinkRow("Open the setup guide", "Checks what is done and what is missing") { vm.setupStep = 0 }
        LinkRow("Show the tutorial", "Choose, start, stop, routes") { vm.tour = 1; vm.tab = Tab.MAP }
    }
    Section("Guides") {
        LinkRow("Mock location setup") { open("Mock location setup") }
        LinkRow(if (Device.isSamsung) "Samsung battery guide" else "Battery guide") { open("Battery guide") }
        LinkRow("Quick Settings tile") { open("Quick Settings tile") }
        LinkRow("Troubleshooting") { open("Troubleshooting") }
    }
}

@Composable
private fun AboutPage(open: (String) -> Unit) {
    Column(Modifier.padding(6.dp, 10.dp)) {
        Wordmark(MaterialTheme.typography.titleLarge)
        Text("Version ${BuildConfig.VERSION_NAME} (build ${BuildConfig.VERSION_CODE})", color = Muted)
        Text("Free. No ads, accounts, purchases or tracking.", color = Muted)
    }
    OpenSourceSection(open)
    Section("More") {
        LinkRow("Map attribution") { open("Map attribution") }
        LinkRow("Developer information") { open("Developer information") }
    }
}
