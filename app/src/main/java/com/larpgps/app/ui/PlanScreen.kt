package com.larpgps.app.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.larpgps.app.core.*
import com.larpgps.app.data.MapStyle
import com.larpgps.app.data.Settings

/** The guided flow over the full-screen map: pick A, pick B, look at the route, start. */
@Composable
fun PlanScreen(
    vm: MainViewModel, settings: Settings, map: MapController, mapError: String?,
    onPanel: (Int) -> Unit = {}, onStart: () -> Unit, onLocate: () -> Unit,
) {
    val look = LocalLook.current
    val solid = if (settings.mapStyle == MapStyle.DARK && !look.palette.light) look else look.copy(glass = minOf(look.glass, 0.25f))
    // Held while the screen fades out after the flow has closed.
    var step by remember { mutableStateOf(vm.plan ?: PlanStep.START) }
    vm.plan?.let { if (it != step) step = it }
    val motion = look.motion
    CompositionLocalProvider(LocalLook provides solid) {
        AnimatedContent(step, Modifier.fillMaxSize(), transitionSpec = {
            val side = if (targetState.ordinal > initialState.ordinal) 1 else -1
            (fadeIn(tween((240 * motion).toInt())) + slideInHorizontally(spring(1f, 450f)) { (it / 10 * side * motion).toInt() }) togetherWith fadeOut(tween((120 * motion).toInt()))
        }, label = "step") { page ->
            if (page == PlanStep.PREVIEW) Preview(vm, settings, map, mapError, onPanel, onStart) else Picker(vm, page, settings, map, mapError, onLocate)
        }
    }
}

@Composable
private fun TopBar(title: String, caption: String?, onBack: () -> Unit, onClose: () -> Unit, closeLabel: String) {
    Row(Modifier.fillMaxWidth().glass(26.dp, 0.95f).padding(6.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onBack) { Icon(Icons.Back, "Back", Modifier.size(20.dp)) }
        Column(Modifier.weight(1f).padding(horizontal = 4.dp)) {
            if (caption != null) Text(caption, color = AccentLight, style = MaterialTheme.typography.labelMedium)
            Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
        }
        IconButton(onClose) { Icon(Icons.Close, closeLabel, Modifier.size(20.dp), Muted) }
    }
}

@Composable
private fun Picker(vm: MainViewModel, step: PlanStep, settings: Settings, map: MapController, mapError: String?, onLocate: () -> Unit) {
    val haptics = LocalHapticFeedback.current
    var saved by remember { mutableStateOf(false) }
    val place = vm.draft
    Box(Modifier.fillMaxSize().systemBarsPadding().padding(12.dp), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 560.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val caption = when {
                vm.planEditing -> null
                step == PlanStep.START -> "Step 1 of 2"
                step == PlanStep.DESTINATION -> "Step 2 of 2"
                else -> null
            }
            TopBar(step.heading, caption, vm::planBack, vm::cancelPlan, "Cancel")
            Row(
                Modifier.fillMaxWidth().glass(24.dp, 0.95f).clickable(role = Role.Button) { vm.searchTarget = SearchTarget.ROUTE_POINT }
                    .heightIn(min = 48.dp).padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Search, null, Modifier.size(18.dp), AccentLight)
                Text("Search for an address or place", Modifier.padding(start = 10.dp), color = Muted)
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Shortcut(Icons.Locate, if (vm.locating) "Finding you…" else "My location", onLocate)
                Shortcut(Icons.Bookmark, "Saved") { saved = true }
                Shortcut(Icons.Compass, "Coordinates") { vm.searchTarget = SearchTarget.ROUTE_COORDINATES }
            }
            mapError?.let { Banner(it, action = "Retry map", onAction = { map.reload(settings) }, onDismiss = { map.onError(null) }) }
        }
        Column(Modifier.align(Alignment.BottomCenter).widthIn(max = 560.dp)) {
            vm.planError?.let { Banner(it, Modifier.padding(bottom = 8.dp).semantics { liveRegion = LiveRegionMode.Polite }, onDismiss = { vm.planError = null }) }
            Credit(settings)
            Column(Modifier.fillMaxWidth().glass(28.dp, 0.96f).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }, verticalAlignment = Alignment.CenterVertically) {
                    Badge(vm.draftLabel, place != null)
                    Column(Modifier.padding(start = 12.dp)) {
                        if (place == null) Text(step.hint, color = Muted)
                        else {
                            Text(place.name, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(place.point.pretty() + " · drag the marker to adjust", color = Muted, style = MaterialTheme.typography.bodySmall.merge(Numeric))
                        }
                    }
                }
                // The button appears with something to confirm instead of sitting there disabled.
                if (place != null) Pill(step.confirm, Modifier.fillMaxWidth(), Icons.Check, Kind.PRIMARY, quiet = true) {
                    val accepted = vm.confirmDraft()
                    if (settings.haptics) haptics.performHapticFeedback(if (accepted) HapticFeedbackType.Confirm else HapticFeedbackType.Reject)
                }
            }
        }
    }
    if (saved) SavedPlaces(vm) { saved = false }
}

@Composable
private fun Shortcut(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
    Row(Modifier.glass(24.dp, 0.95f).clickable(role = Role.Button, onClick = onClick).heightIn(min = 48.dp).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, Modifier.size(17.dp), AccentLight)
        Text(label, Modifier.padding(start = 7.dp), style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
private fun Credit(settings: Settings) = Text(shortCredit(settings), Modifier.padding(start = 6.dp, bottom = 6.dp).clip(RoundedCornerShape(6.dp))
    .background(Elevated.copy(alpha = 0.92f)).padding(horizontal = 6.dp, vertical = 1.dp), style = MaterialTheme.typography.labelSmall, color = Muted)

@Composable
private fun SavedPlaces(vm: MainViewModel, onDismiss: () -> Unit) = Sheet(onDismiss) {
    val favorites by vm.favorites.collectAsStateWithLifecycle()
    Text("Saved places", Modifier.padding(horizontal = 20.dp), style = MaterialTheme.typography.titleLarge)
    Column(Modifier.verticalScroll(rememberScrollState()).padding(8.dp).navigationBarsPadding()) {
        favorites.forEach { f ->
            LinkRow(f.name, f.folder.ifBlank { f.point.pretty() }, Icons.favoriteChoices[f.icon] ?: Icons.Pin) { onDismiss(); vm.placeDraft(f.point, f.name, fly = true) }
        }
        if (favorites.isEmpty()) EmptyState(Icons.Bookmark, "Nothing saved yet", "Places you save from the map appear here.")
    }
}

/** The round A, B or number that matches the marker on the map. */
@Composable
fun Badge(label: String, filled: Boolean = true) {
    Box(Modifier.defaultMinSize(30.dp, 30.dp).clip(CircleShape).background(if (filled) Accent else androidx.compose.ui.graphics.Color.Transparent).border(1.5.dp, Accent, CircleShape),
        contentAlignment = Alignment.Center) {
        if (label.isEmpty()) Icon(Icons.Pin, null, Modifier.size(16.dp), if (filled) OnAccent else AccentLight)
        else Text(label, color = if (filled) OnAccent else AccentLight, style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
private fun Preview(vm: MainViewModel, settings: Settings, map: MapController, mapError: String?, onPanel: (Int) -> Unit, onStart: () -> Unit) {
    val area = vm.travelMode == TravelMode.AREA
    val still = LocalLook.current.motion == 0f
    DisposableEffect(Unit) { onDispose { onPanel(0) } }
    Box(Modifier.fillMaxSize().systemBarsPadding().padding(12.dp), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 560.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            TopBar(if (area) "Your area" else step(vm), null, vm::planBack, vm::cancelPlan, "Close preview")
            mapError?.let { Banner(it, action = "Retry map", onAction = { map.reload(settings) }, onDismiss = { map.onError(null) }) }
            vm.message?.let { Banner(it, onDismiss = { vm.message = null }) }
        }
        Column(Modifier.align(Alignment.BottomCenter).widthIn(max = 560.dp)) {
            Credit(settings)
            Column(
                Modifier.fillMaxWidth().onSizeChanged { onPanel(it.height) }.glass(30.dp, 0.97f)
                    .heightIn(max = (LocalConfiguration.current.screenHeightDp * 0.62f).dp).animateContentSize(if (still) snap() else spring(1f, 500f)).padding(top = 14.dp, bottom = 14.dp),
            ) {
                Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    RoutePoints(vm)
                    if (!area && !vm.isTrack && vm.stops.size < 25) TextButton({ vm.addStopOnMap() }) {
                        Icon(Icons.Plus, null, Modifier.size(16.dp), AccentLight)
                        Text("Add stop", Modifier.padding(start = 8.dp), color = AccentLight)
                    }
                    RouteFacts(vm, settings.unit)
                    if (area) RadiusRow(vm, settings) else ModePicker(vm)
                    RouteSpeed(vm, settings.unit)
                }
                Pill(if (area) "Start moving in this area" else "Start route", Modifier.padding(start = 16.dp, end = 16.dp, top = 10.dp).fillMaxWidth(), Icons.Play, Kind.PRIMARY, enabled = vm.canStartRoute, onClick = onStart)
            }
        }
    }
}

private fun step(vm: MainViewModel) = vm.routeName.ifBlank { PlanStep.PREVIEW.heading }

/** Start, stops and destination. A tap on a name changes that point. */
@Composable
fun RoutePoints(vm: MainViewModel, reorder: Boolean = false) {
    val stops = vm.stops
    if (vm.travelMode == TravelMode.AREA) return Point("", vm.areaName, "Centre of the area") { vm.editPoint(stops.lastIndex) }
    if (vm.isTrack) return Column {
        Text(vm.routeTitle, style = MaterialTheme.typography.titleMedium)
        Text("Recorded track with ${stops.size} points", color = Muted, style = MaterialTheme.typography.bodySmall)
    }
    // Ordering needs the width, so names stay readable; swapping both ends is then under Reverse.
    val ordering = reorder && stops.size > 2
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            stops.forEachIndexed { i, stop ->
                val last = i == stops.lastIndex
                Point(if (i == 0) "A" else if (last) "B" else "$i", stop.name, if (i == 0) "Starting location" else if (last) "Destination" else "Stop $i", !ordering, {
                    if (ordering) {
                        if (i > 0) IconButton({ vm.moveStop(i, -1) }) { Icon(Icons.Up, "Move ${stop.name} up", Modifier.size(18.dp)) }
                        if (!last) IconButton({ vm.moveStop(i, 1) }) { Icon(Icons.Down, "Move ${stop.name} down", Modifier.size(18.dp)) }
                    }
                    if (i > 0 && !last) IconButton({ vm.removeStop(i) }) { Icon(Icons.Close, "Remove ${stop.name}", Modifier.size(18.dp), Muted) }
                }) { vm.editPoint(i) }
            }
        }
        if (!ordering) GlassButton(Icons.Swap, "Swap start and destination", Modifier.padding(start = 8.dp)) { vm.reverseRoute() }
    }
}

@Composable
private fun Point(label: String, name: String, role: String, pencil: Boolean = true, actions: @Composable RowScope.() -> Unit = {}, onClick: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).clip(RoundedCornerShape(16.dp)).clickable(onClickLabel = "Change ${role.lowercase()}", role = Role.Button, onClick = onClick)
            .heightIn(min = 52.dp).padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Badge(label)
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text(role, color = Muted, style = MaterialTheme.typography.labelMedium)
                Text(name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (pencil) Icon(Icons.Edit, null, Modifier.size(16.dp), Muted)
        }
        actions()
    }
}

/** Distance and time once they are real, progress or a way out until then. */
@Composable
fun RouteFacts(vm: MainViewModel, unit: SpeedUnit) {
    if (vm.travelMode == TravelMode.AREA) return
    val error = vm.routeError
    when {
        error != null -> Column(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
            Text(error, color = Danger, style = MaterialTheme.typography.bodyMedium)
            if (vm.needsRoads) FlowRow(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Pill("Try again") { vm.requestRoad() }
                Pill("Use a straight line instead") { vm.chooseMode(TravelMode.STRAIGHT) }
            }
        }
        vm.routing && !vm.roadActive -> Column {
            Text("Finding the way along real roads…", color = Muted, style = MaterialTheme.typography.bodyMedium)
            LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 8.dp), color = Accent, trackColor = Line)
        }
        vm.canStartRoute || vm.roadActive -> Column {
            Row {
                Stat("Distance", formatDistance(vm.routeLength, unit))
                Stat("Estimated time", formatDuration((vm.routeLength / vm.routeSpeed).toLong()))
            }
            Text(when {
                vm.roadActive -> "Follows roads and paths"
                vm.travelMode == TravelMode.FLIGHT -> "Curved flight path with climb and descent"
                vm.isTrack -> "Plays the track exactly as recorded"
                else -> "Straight lines, not roads"
            }, Modifier.padding(top = 4.dp), color = Muted, style = MaterialTheme.typography.bodySmall)
        }
    }
}

private val COMMON = listOf(TravelMode.DRIVE, TravelMode.CYCLE, TravelMode.WALK)

@Composable
fun ModePicker(vm: MainViewModel) {
    val mode = vm.travelMode
    var all by remember { mutableStateOf(false) }
    val shown = if (all) COMMON + (TravelMode.entries - COMMON.toSet() - TravelMode.AREA) else if (mode in COMMON) COMMON else COMMON + mode
    Column {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            shown.forEach { m -> Chip(m.label, m == mode) { vm.chooseMode(m) } }
            if (!all) Chip("More", false) { all = true }
        }
        if (mode == TravelMode.CUSTOM) ToggleRow("Follow roads", vm.customRoads) { vm.setRoads(it) }
    }
}

@Composable
fun RouteSpeed(vm: MainViewModel, unit: SpeedUnit) = SliderRow("Speed", speedToSlider(vm.routeSpeed), 0f..1f, unit.format(vm.routeSpeed), 0.dp) { vm.changeRouteSpeed(sliderToSpeed(it)) }

@Composable
fun RadiusRow(vm: MainViewModel, settings: Settings) =
    SliderRow("Radius", settings.areaRadius, 50f..5000f, formatDistance(settings.areaRadius.toDouble(), settings.unit), 0.dp) { v -> vm.update { it.copy(areaRadius = v) } }

@Composable
fun RowScope.Stat(label: String, value: String) {
    Column(Modifier.weight(1f)) {
        Text(label, color = Muted, style = MaterialTheme.typography.labelMedium)
        Text(value, style = MaterialTheme.typography.titleMedium.merge(Numeric))
    }
}
