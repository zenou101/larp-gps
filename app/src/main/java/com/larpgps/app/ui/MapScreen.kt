package com.larpgps.app.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.larpgps.app.BuildConfig
import com.larpgps.app.core.*
import com.larpgps.app.data.MapStyle
import com.larpgps.app.data.Settings
import com.larpgps.app.sim.Issue
import com.larpgps.app.sim.JoystickView
import com.larpgps.app.sim.Mode
import com.larpgps.app.sim.SimState
import com.larpgps.app.sim.Status
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

@Composable
fun MapScreen(
    vm: MainViewModel, settings: Settings, sim: SimState, map: MapController, mapError: String?,
    bottomPadding: androidx.compose.ui.unit.Dp, onStart: (move: Boolean) -> Unit, onSetup: () -> Unit, issue: Issue? = null,
) {
    // Streets and satellite are bright and busy, so the controls over them become more solid.
    val look = LocalLook.current
    val solid = if (settings.mapStyle == MapStyle.DARK && !look.palette.light) look else look.copy(glass = minOf(look.glass, 0.25f))
    CompositionLocalProvider(LocalLook provides solid) { MapControls(vm, settings, sim, map, mapError, bottomPadding, onStart, onSetup, issue) }
}

@Composable
private fun MapControls(
    vm: MainViewModel, settings: Settings, sim: SimState, map: MapController, mapError: String?,
    bottomPadding: androidx.compose.ui.unit.Dp, onStart: (move: Boolean) -> Unit, onSetup: () -> Unit, issue: Issue?,
) {
    var styles by remember { mutableStateOf(false) }
    var details by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var credits by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val selection = settings.selection
    val compact = LocalLook.current.compact

    Box(Modifier.fillMaxSize()) {
        // Top: wordmark, status, search and two map controls. Everything else is on request.
        Column(Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(horizontal = 14.dp, vertical = 8.dp).widthIn(max = 560.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.glass(18.dp).padding(horizontal = 12.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                    Wordmark(MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.width(10.dp))
                    StatusDot(sim.status)
                }
                if (sim.running && sim.endsAt != null) TimerBadge(sim.endsAt, Modifier.padding(start = 8.dp))
            }
            Spacer(Modifier.height(8.dp))
            Row(
                Modifier.fillMaxWidth().glass(24.dp).clickable(role = Role.Button, onClickLabel = "Search") { vm.searchTarget = SearchTarget.SELECT }
                    .padding(horizontal = 16.dp, vertical = if (compact) 9.dp else 13.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Search, null, Modifier.size(18.dp), AccentLight)
                Spacer(Modifier.width(10.dp))
                Text(selection?.name ?: "Search places or coordinates", color = if (selection == null) Muted else Ink,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            val error = sim.error.takeIf { sim.status == Status.ERROR }
            (error ?: vm.message)?.let { text ->
                val off = !context.getSystemService(android.location.LocationManager::class.java).isLocationEnabled
                val incomplete = issue?.step != null
                Banner(text, Modifier.padding(top = 8.dp), action = if (off) "Location settings" else if (incomplete) "Open setup" else null,
                    onAction = { if (off) Device.locationSettings(context) else onSetup() },
                    onDismiss = { vm.message = null; vm.larp.simulator.clearError() })
            }
            // A permission taken away later gets one quiet line, not the whole setup again.
            if (issue != null && error == null && vm.message == null) Banner(issue.message, Modifier.padding(top = 8.dp), color = AccentLight,
                action = if (issue.step == null) "Location settings" else "Fix this",
                onAction = { if (issue.step == null) Device.locationSettings(context) else onSetup() })
            val updates = settings.updates
            if (updates.available(BuildConfig.VERSION_NAME) && updates.dismissed != updates.tag && !sim.running && issue == null && vm.tour == 0)
                UpdateCard(vm, updates, Modifier.padding(top = 8.dp))
            val notice by vm.larp.notice.collectAsState()
            notice?.let { Banner(it, Modifier.padding(top = 8.dp), color = AccentLight, onDismiss = { vm.larp.notice.value = null }) }
            mapError?.let { Banner(it, Modifier.padding(top = 8.dp), action = "Retry map", onAction = { map.reload(settings) }, onDismiss = { map.onError(null) }) }
            Column(Modifier.align(Alignment.End).padding(top = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                GlassButton(Icons.Layers, "Map style", size = 40.dp) { styles = true }
                GlassButton(Icons.Locate, "Recentre", size = 40.dp, tint = if (sim.running && vm.follow) AccentLight else Ink) {
                    val point = sim.fix?.point ?: vm.larp.lastRealLocation() ?: selection?.point
                    vm.follow = true
                    if (point != null) map.flyTo(point) else vm.message = "No location to centre on yet. Allow location access or pick a place."
                }
                // The compass only appears once the map has been rotated.
                if (kotlin.math.abs(map.bearing.floatValue) > 1f) {
                    Box(Modifier.rotate(-map.bearing.floatValue)) { GlassButton(Icons.Compass, "Reset to north", size = 40.dp) { map.resetNorth() } }
                }
                if (settings.showZoom) {
                    GlassButton(Icons.Plus, "Zoom in", size = 40.dp) { map.zoom(1.0) }
                    GlassButton(Icons.Minus, "Zoom out", size = 40.dp) { map.zoom(-1.0) }
                }
            }
        }

        Column(Modifier.align(Alignment.BottomCenter).padding(start = 12.dp, end = 12.dp, bottom = bottomPadding).widthIn(max = 560.dp)) {
            if (vm.tour > 0) Tour(vm, selection?.point, sim.running, Modifier.padding(bottom = 10.dp))
            if (vm.undoOffered && vm.canUndo && vm.tour == 0) {
                LaunchedEffect(selection?.point) { kotlinx.coroutines.delay(6000); vm.undoOffered = false }
                Pill("Undo pin", Modifier.align(Alignment.CenterHorizontally).padding(bottom = 8.dp), Icons.Undo) { vm.undoSelection() }
            }
            // Once the journey has ended, its route can be removed right here.
            val restore = vm.restoreRoute
            if (vm.tour == 0) {
                val place = Modifier.align(Alignment.CenterHorizontally).padding(bottom = 8.dp)
                if (vm.hasRoute && !sim.travelling) Pill("Clear route", place, Icons.Trash, Kind.DANGER) { vm.removeRoute() }
                else if (!vm.hasRoute && restore != null) Pill("Undo clear route", place, Icons.Undo, onClick = restore)
            }
            Text(shortCredit(settings), Modifier.padding(start = 4.dp, bottom = 6.dp).clip(RoundedCornerShape(6.dp))
                .background(Elevated.copy(alpha = 0.92f)).clickable(onClickLabel = "Map credits") { credits = true }.padding(horizontal = 6.dp, vertical = 1.dp),
                style = MaterialTheme.typography.labelSmall, color = Muted, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                GlassButton(Icons.Up, "Location details", size = 48.dp) { details = true }
                if (!sim.running) {
                    if (selection == null) Pill("Choose a location", Modifier.weight(1f), Icons.Search, Kind.PRIMARY) { vm.searchTarget = SearchTarget.SELECT }
                    else Pill("Start simulation", Modifier.weight(1f), Icons.Play, Kind.PRIMARY) { onStart(false) }
                } else {
                    val changed = selection != null && sim.destination != selection.point &&
                        (sim.mode == Mode.TELEPORT || sim.mode == Mode.MOVE || sim.mode == Mode.JOYSTICK)
                    if (changed) {
                        Pill(if (settings.moveByDefault) "Move here" else "Jump here", Modifier.weight(1f), Icons.Pin, Kind.PRIMARY) {
                            vm.activate(settings.moveByDefault)
                        }
                        Pill(if (sim.travelling) "Stop here" else "Stop", icon = Icons.Stop, kind = Kind.DANGER) { vm.stop() }
                    } else {
                        Pill(if (sim.travelling) "Stop here" else "Stop simulation", Modifier.weight(1f), Icons.Stop, Kind.DANGER) { vm.stop() }
                        val paused = sim.status == Status.PAUSED
                        GlassButton(if (paused) Icons.Play else Icons.Pause, if (paused) "Resume" else "Pause", size = 48.dp) { vm.pauseOrResume() }
                    }
                }
            }
        }

        if (settings.joystickEnabled && sim.running) FloatingJoystick(vm, settings, map, Modifier.align(Alignment.CenterStart))
    }

    if (details) DetailsSheet(vm, settings, sim, onStart, onSave = { details = false; saving = true }) { details = false }
    if (styles) StyleSheet(settings.mapStyle, onDismiss = { styles = false }) { chosen ->
        vm.update { it.copy(mapStyle = chosen) }
        styles = false
    }
    if (credits) AlertDialog(onDismissRequest = { credits = false }, title = { Text("Map credits") }, text = { Text(attributionFor(settings)) },
        confirmButton = { TextButton({ credits = false }) { Text("Close") } })
    if (saving && selection != null) {
        FavoriteEditor(vm, com.larpgps.app.data.Favorite(name = selection.name, lat = selection.point.lat, lon = selection.point.lon)) { saving = false }
    }
}

internal fun shortCredit(settings: Settings) = when {
    settings.mapStyle != MapStyle.SATELLITE -> "OpenFreeMap © OpenMapTiles © OpenStreetMap"
    settings.satelliteUrl.isNotBlank() -> attributionFor(settings)
    else -> "Sentinel-2 cloudless © EOX · CC BY 4.0 · OpenFreeMap © OpenMapTiles © OpenStreetMap"
}

@Composable
private fun TimerBadge(endsAt: Long, modifier: Modifier) {
    var now by remember { mutableLongStateOf(android.os.SystemClock.elapsedRealtime()) }
    LaunchedEffect(endsAt) { while (true) { now = android.os.SystemClock.elapsedRealtime(); kotlinx.coroutines.delay(1000) } }
    Text("Stops in " + formatDuration(((endsAt - now) / 1000).coerceAtLeast(0)), modifier.glass(18.dp).padding(horizontal = 12.dp, vertical = 8.dp),
        style = MaterialTheme.typography.labelMedium.merge(Numeric))
}

@Composable
fun TimerChips(minutes: Int, modifier: Modifier = Modifier, onSelect: (Int) -> Unit) {
    val presets = listOf(0, 5, 15, 30, 60, 120)
    var custom by remember { mutableStateOf(false) }
    FlowRow(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        presets.forEach { m -> Chip(if (m == 0) "Off" else if (m < 60) "$m min" else "${m / 60} h", m == minutes) { onSelect(m) } }
        Chip(if (minutes !in presets) "$minutes min" else "Custom", minutes !in presets) { custom = true }
    }
    if (custom) TextPrompt("Stop after how many minutes?", "Minutes", "", { custom = false }) { text ->
        text.toIntOrNull()?.takeIf { it in 1..1440 }?.let(onSelect)
    }
}

/** The hands-on tutorial: every step waits for the real action, and the last one leads on to routes. */
@Composable
private fun Tour(vm: MainViewModel, point: GeoPoint?, running: Boolean, modifier: Modifier) {
    val from = remember { point }
    LaunchedEffect(vm.tour, point, running) {
        when (vm.tour) {
            1 -> if (running) vm.tour = 3 else if (point != null && point != from) vm.tour = 2
            2 -> if (running) vm.tour = 3
            3 -> if (!running) vm.tour = 4
        }
    }
    val (title, text) = when (vm.tour) {
        1 -> "Choose a place" to "Tap anywhere on the map, or search at the top."
        2 -> "Start" to "Press Start simulation. Other apps will now see that place."
        3 -> "Go back to normal" to "Press Stop simulation and your real GPS returns."
        else -> "Now try a route" to "Your real location is back. In Routes you choose a start and a destination, press Start route, and your location travels along the roads."
    }
    Column(modifier.fillMaxWidth().glass(22.dp, 0.97f).padding(start = 18.dp, end = 8.dp, top = 14.dp, bottom = 6.dp)) {
        Text("${vm.tour} of 4", color = AccentLight, style = MaterialTheme.typography.labelMedium)
        Text(title, Modifier.padding(top = 2.dp), style = MaterialTheme.typography.titleMedium)
        Text(text, Modifier.padding(end = 10.dp), color = Muted, style = MaterialTheme.typography.bodyMedium)
        Row(Modifier.align(Alignment.End)) {
            TextButton({ vm.tour = 0 }) { Text(if (vm.tour < 4) "Skip tutorial" else "Finish", color = Muted) }
            if (vm.tour >= 4) TextButton({ vm.tour = 0; vm.tab = Tab.ROUTES }) { Text("Plan a route", color = AccentLight) }
        }
    }
}

@Composable
private fun DetailsSheet(
    vm: MainViewModel, settings: Settings, sim: SimState, onStart: (Boolean) -> Unit, onSave: () -> Unit, onDismiss: () -> Unit,
) = Sheet(onDismiss) { DetailsContent(vm, settings, sim, onStart, onSave, onDismiss) }

/** Everything about the selected point and the session, shown only when asked for. */
@Composable
fun DetailsContent(
    vm: MainViewModel, settings: Settings, sim: SimState, onStart: (Boolean) -> Unit, onSave: () -> Unit, onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val selection = settings.selection
    val point = selection?.point
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).navigationBarsPadding(),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Column {
            Text(selection?.name ?: "No location chosen", style = MaterialTheme.typography.titleLarge)
            Text(selection?.region?.ifBlank { null } ?: if (selection == null) "Tap the map or search" else "Selected point",
                color = Muted, style = MaterialTheme.typography.bodySmall)
            if (point != null) Text(point.pretty(), color = AccentLight, style = MaterialTheme.typography.bodyMedium.merge(Numeric))
        }
        if (point != null) Row(Modifier.fillMaxWidth()) {
            val extend = vm.hasRoute && !vm.isTrack && vm.travelMode != TravelMode.AREA
            IconAction(Icons.Copy, "Copy", Modifier.weight(1f), description = "Copy coordinates") { Device.copy(context, point.pretty()); vm.toast = "Coordinates copied"; onDismiss() }
            IconAction(Icons.Share, "Share", Modifier.weight(1f), description = "Share coordinates") { Device.share(context, selection.name, point) }
            IconAction(Icons.Bookmark, "Save", Modifier.weight(1f), description = "Save location", onClick = onSave)
            IconAction(Icons.Route, "Route", Modifier.weight(1f), description = if (extend) "Extend the route to here" else "Plan a route to here") {
                onDismiss()
                if (extend) { vm.addStop(point, selection.name); vm.viewRoute() } else vm.newRoute(Stop(point, selection.name))
            }
            if (vm.canUndo) IconAction(Icons.Undo, "Undo", Modifier.weight(1f), description = "Undo selection") { vm.undoSelection() }
        }
        if (sim.running) {
            Text("${sim.mode.label} · ${sim.name}", style = MaterialTheme.typography.titleSmall)
            Text("Speed ${settings.unit.format(sim.fix?.speed ?: 0.0)} · accuracy ±${sim.accuracy.toInt()} m" +
                (sim.fix?.altitude?.takeIf { it > 1 }?.let { " · altitude ${it.toInt()} m" } ?: ""),
                color = Muted, style = MaterialTheme.typography.bodySmall.merge(Numeric))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val paused = sim.status == Status.PAUSED
                Pill(if (paused) "Resume" else "Pause", Modifier.weight(1f), if (paused) Icons.Play else Icons.Pause) { vm.pauseOrResume() }
                Pill(if (sim.travelling) "Stop here" else "Stop", Modifier.weight(1f), Icons.Stop, Kind.DANGER) { vm.stop(); onDismiss() }
            }
            if (point != null && sim.destination != point) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Pill("Jump here", Modifier.weight(1f), Icons.Pin) { vm.activate(false); onDismiss() }
                Pill("Move here", Modifier.weight(1f), Icons.Route) { vm.activate(true); onDismiss() }
            }
        } else if (point != null) {
            Pill("Start simulation", Modifier.fillMaxWidth(), Icons.Play, Kind.PRIMARY) { onDismiss(); onStart(false) }
        }
        Column {
            ToggleRow("Joystick", settings.joystickEnabled, "Shown while a simulation runs") { v -> vm.update { it.copy(joystickEnabled = v) } }
            ToggleRow("Floating joystick over other apps", settings.overlayEnabled) { v ->
                vm.update { it.copy(overlayEnabled = v) }
                if (v && !android.provider.Settings.canDrawOverlays(context)) Device.overlaySettings(context)
            }
        }
        Text("Session timer", style = MaterialTheme.typography.titleSmall)
        TimerChips(settings.timerMinutes) { vm.setTimer(it) }
        Text("Movement speed", style = MaterialTheme.typography.titleSmall)
        Column { SpeedControl(vm, settings) }
        Pill("Reset to normal GPS", Modifier.fillMaxWidth(), Icons.Locate) { vm.resetGps(); onDismiss() }
        Text("Android marks these locations as mock. Some apps reject them.", color = Muted, style = MaterialTheme.typography.bodySmall)
        Spacer(Modifier.height(12.dp))
    }
}

/** Logarithmic travel gives walking speeds as much precision as motorway speeds. */
fun speedToSlider(mps: Double): Float =
    ((kotlin.math.ln(mps) - kotlin.math.ln(MIN_SPEED_MPS)) / (kotlin.math.ln(MAX_SPEED_MPS) - kotlin.math.ln(MIN_SPEED_MPS))).toFloat().coerceIn(0f, 1f)

fun sliderToSpeed(position: Float): Double =
    kotlin.math.exp(kotlin.math.ln(MIN_SPEED_MPS) + position * (kotlin.math.ln(MAX_SPEED_MPS) - kotlin.math.ln(MIN_SPEED_MPS)))

@Composable
fun Wordmark(size: androidx.compose.ui.text.TextStyle = MaterialTheme.typography.titleMedium) {
    Text(buildAnnotatedString {
        append("larp")
        withStyle(SpanStyle(color = AccentLight, fontWeight = FontWeight.Bold)) { append("GPS") }
    }, style = size)
}

@Composable
private fun StatusDot(status: Status) {
    val (color, label) = when (status) {
        Status.IDLE -> Muted to "Inactive"
        Status.ACTIVE -> Success to "Active"
        Status.PAUSED -> Warning to "Paused"
        Status.ERROR -> Danger to "Error"
    }
    Box(Modifier.size(8.dp).clip(CircleShape).background(color))
    Spacer(Modifier.width(6.dp))
    Text(label, style = MaterialTheme.typography.labelMedium, color = color)
}

/** Profiles, slider and numeric entry, shared by the map sheet, routes and settings. */
@Composable
fun SpeedControl(vm: MainViewModel, settings: Settings) {
    val unit = settings.unit
    val profile = SpeedProfile.entries.firstOrNull { kotlin.math.abs(it.mps - settings.speedMps) < 0.01 }
    ChipRow(SpeedProfile.entries.toList(), profile, { "${it.label} ${unit.fromMps(it.mps).roundToInt()}" }) { vm.setSpeed(it.mps) }
    Slider(speedToSlider(settings.speedMps), { vm.setSpeed(sliderToSpeed(it)) },
        colors = SliderDefaults.colors(thumbColor = AccentLight, activeTrackColor = Accent, inactiveTrackColor = Line))
    var text by remember(unit) { mutableStateOf("") }
    FlowRow(verticalArrangement = Arrangement.spacedBy(8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically) {
        Field(text, { new ->
            text = new.filter { it.isDigit() || it == '.' || it == ',' }.take(7)
            text.replace(',', '.').toDoubleOrNull()?.takeIf { it > 0 }?.let { vm.setSpeed(unit.toMps(it)) }
        }, "Custom speed", Modifier.weight(1f).widthIn(min = 130.dp), keyboard = KeyboardType.Decimal)
        SpeedUnit.entries.forEach { u -> Chip(u.label, u == unit) { vm.update { it.copy(unit = u) } } }
    }
}

@Composable
private fun FloatingJoystick(vm: MainViewModel, settings: Settings, map: MapController, modifier: Modifier) {
    val density = LocalDensity.current
    var offset by remember { mutableStateOf(Offset(settings.joystickX, settings.joystickY)) }
    val screen = LocalConfiguration.current
    val maxX = with(density) { (screen.screenWidthDp.dp - settings.joystickSize.dp - 20.dp).toPx() }.coerceAtLeast(0f)
    val maxY = with(density) { (screen.screenHeightDp.dp / 2 - 90.dp).toPx() }.coerceAtLeast(0f)
    Column(
        modifier.offset { IntOffset(offset.x.coerceIn(0f, maxX).roundToInt(), offset.y.coerceIn(-maxY, maxY).roundToInt()) }.padding(start = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.size(88.dp, 34.dp).glass(17.dp).pointerInput(maxX, maxY) {
                detectDragGestures(onDragEnd = { vm.update { it.copy(joystickX = offset.x, joystickY = offset.y) } }) { change, drag ->
                    change.consume()
                    offset = Offset((offset.x + drag.x).coerceIn(0f, maxX), (offset.y + drag.y).coerceIn(-maxY, maxY))
                }
            },
            contentAlignment = Alignment.Center,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Drag, "Drag to move joystick", Modifier.size(18.dp), Muted)
                Spacer(Modifier.width(10.dp))
                Icon(Icons.Close, "Hide joystick", Modifier.clip(CircleShape).clickable { vm.update { it.copy(joystickEnabled = false) } }.padding(7.dp).size(18.dp), Muted)
            }
        }
        Spacer(Modifier.height(6.dp))
        AndroidView(
            factory = { JoystickView(it) },
            update = { view ->
                view.haptics = settings.haptics
                view.springy = !settings.reducedMotion
                view.palette = settings.palette
                view.alpha = settings.joystickOpacity
                view.onMove = { x, y ->
                    // Screen "up" follows the map's rotation, so convert to true east and north.
                    val b = Math.toRadians(map.bearing.floatValue.toDouble())
                    val east = x * cos(b) + y * sin(b)
                    val north = -x * sin(b) + y * cos(b)
                    vm.larp.simulator.stick = Stick(east, north)
                }
            },
            modifier = Modifier.size(settings.joystickSize.dp),
        )
    }
}

@Composable
private fun StyleSheet(current: MapStyle, onDismiss: () -> Unit, onPick: (MapStyle) -> Unit) {
    Sheet(onDismiss) {
        Text("Map style", Modifier.padding(horizontal = 20.dp), style = MaterialTheme.typography.titleLarge)
        Row(Modifier.fillMaxWidth().padding(16.dp).navigationBarsPadding(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            MapStyle.entries.forEach { style ->
                Column(Modifier.weight(1f).clip(RoundedCornerShape(18.dp)).clickable { onPick(style) }, horizontalAlignment = Alignment.CenterHorizontally) {
                    StylePreview(style, Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(18.dp))
                        .border(2.dp, if (style == current) Accent else Line, RoundedCornerShape(18.dp)))
                    Text(style.shown(), Modifier.padding(6.dp), color = if (style == current) AccentLight else Muted, style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}

/** The themed style is dark everywhere except under Pearl. */
@Composable
fun MapStyle.shown() = if (this == MapStyle.DARK && LocalLook.current.palette.light) "Light" else label

/** Small illustration of each style's palette. */
@Composable
private fun StylePreview(style: MapStyle, modifier: Modifier) {
    val p = LocalLook.current.palette
    val themed = listOf(Color(p.bg), lerp(Color(p.bg), Color(p.accent), 0.14f), Color(p.line), lerp(Color(p.bg), Color(p.accent), 0.6f))
    Canvas(modifier) {
        val (land, water, road, main) = when (style) {
            MapStyle.DARK -> themed
            MapStyle.STANDARD -> listOf(Color(0xFFF1EEE6), Color(0xFFA9D3E5), Color.White, Color(0xFFF6C667))
            MapStyle.SATELLITE -> listOf(Color(0xFF33432A), Color(0xFF17344A), Color(0xFF5C6B45), Color(0xFF8A7B5C))
        }
        val w = size.width
        val h = size.height
        drawRect(land)
        drawPath(Path().apply { moveTo(w, h * 0.35f); cubicTo(w * 0.6f, h * 0.45f, w * 0.75f, h * 0.8f, w * 0.45f, h); lineTo(w, h); close() }, water)
        for (i in 1..3) {
            drawLine(road, Offset(0f, h * i / 4f), Offset(w, h * i / 4f - h * 0.1f), 4f)
            drawLine(road, Offset(w * i / 4f, 0f), Offset(w * i / 4f + w * 0.08f, h), 4f)
        }
        drawPath(Path().apply { moveTo(0f, h * 0.85f); quadraticTo(w * 0.5f, h * 0.55f, w, h * 0.1f) }, main, style = Stroke(9f, cap = StrokeCap.Round))
    }
}
