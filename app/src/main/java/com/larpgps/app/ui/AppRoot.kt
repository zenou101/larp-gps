package com.larpgps.app.ui

import android.Manifest
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.larpgps.app.sim.AndroidMockSink
import kotlinx.coroutines.delay

@Composable
fun AppRoot(vm: MainViewModel) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    val appContext = LocalContext.current
    val lite = remember { Device.lite(appContext) }
    LarpTheme(settings.look(lite)) {
        Surface(Modifier.fillMaxSize(), color = LocalLook.current.background, contentColor = Ink) {
            val view = androidx.compose.ui.platform.LocalView.current
            val light = settings.palette.light
            // Pearl needs dark status and navigation icons.
            SideEffect {
                (view.context as? android.app.Activity)?.window?.let { window ->
                    androidx.core.view.WindowCompat.getInsetsController(window, view).apply {
                        isAppearanceLightStatusBars = light
                        isAppearanceLightNavigationBars = light
                    }
                }
            }
            if (settings.onboarded && vm.setupStep == null) Main(vm) else Onboarding(vm)
        }
    }
}

@Composable
private fun Main(vm: MainViewModel) {
    val context = LocalContext.current
    val settings by vm.settings.collectAsStateWithLifecycle()
    val sim by vm.sim.collectAsStateWithLifecycle()
    val map = remember { MapController(context.applicationContext) }
    var mapError by remember { mutableStateOf<String?>(null) }
    val holder = rememberSaveableStateHolder()
    val ready by map.ready

    // Runs a start action once the permissions it needs have been asked for.
    var pending by remember { mutableStateOf<(() -> Unit)?>(null) }
    val permissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (AndroidMockSink.hasFineLocation(context)) pending?.invoke()
        else vm.message = "Precise location permission is needed to start. Allow it in app settings."
        pending = null
    }
    fun withPermissions(action: () -> Unit) {
        if (AndroidMockSink.hasFineLocation(context) && Device.hasNotifications(context)) return action()
        pending = action
        permissions.launch(buildList {
            add(Manifest.permission.ACCESS_FINE_LOCATION)
            add(Manifest.permission.ACCESS_COARSE_LOCATION)
            if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
        }.toTypedArray())
    }

    // Asks for location only, to place "My location" on a route.
    val locate = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (AndroidMockSink.hasFineLocation(context)) vm.placeAtMyLocation()
        else vm.planError = "Location permission is off, so your position is unknown. Tap the map or search instead."
    }
    val planning = vm.plan != null
    val picking = planning && vm.plan != PlanStep.PREVIEW
    val onMap = planning || vm.tab == Tab.MAP

    // While a route is being planned, taps place its marker and never move the simulation pin.
    map.onPick = { if (picking) vm.placeDraft(it) else if (!planning) { vm.follow = false; vm.select(it) } }
    map.onDraftMoved = { if (picking) vm.placeDraft(it) }
    map.onUserPan = { vm.follow = false }
    map.onError = { mapError = it }
    map.onCamera = { view -> if (view != vm.settings.value.camera) vm.update { it.copy(camera = view) } }

    // Settings can be changed while the app is away, so look again each time it returns.
    var issue by remember { mutableStateOf(com.larpgps.app.sim.SimService.issue(context)) }
    LifecycleResumeEffect(ready, sim.running) {
        issue = com.larpgps.app.sim.SimService.issue(context)
        if (!sim.running) vm.larp.lastRealLocation()?.let(map::showDevice)
        onPauseOrDispose {}
    }
    LaunchedEffect(ready, settings.selection?.point, planning) { map.showSelected(settings.selection?.point.takeIf { !planning }) }
    LaunchedEffect(ready, sim.fix?.point) { map.showActive(sim.fix?.point, settings.updateMs, vm.follow && onMap) }
    LaunchedEffect(ready, settings.look().motion > 0f) { map.setPulse(settings.look().motion > 0f) }
    LaunchedEffect(ready, onMap) { map.setVisible(onMap) }
    // A running route is drawn even when it was started from the Library, a schedule or a notification.
    val playing = (sim.motion as? com.larpgps.app.core.Motion.Route)?.path?.points
    // A road route has no line until the roads are known: a straight one would be misleading.
    val planned = if (vm.needsRoads && !vm.roadActive) emptyList() else vm.routeLine
    val foreign = !planning && playing != null && playing != vm.routeLine
    LaunchedEffect(ready, playing, planned, foreign, vm.roadActive) {
        if (foreign) map.showRoute(playing, true) else map.showRoute(planned, vm.roadActive, animate = planning && !settings.reducedMotion)
    }
    val markers = if (foreign) listOf("A" to playing.first(), "B" to playing.last()) else if (picking) vm.otherMarkers else vm.markers
    LaunchedEffect(ready, markers) { map.showMarkers(markers) }
    LaunchedEffect(ready, vm.draft?.point, vm.draftLabel) { map.showDraft(vm.draftLabel, vm.draft?.point) }
    // The preview frames the whole journey above its panel, again whenever the route changes.
    var panel by remember { mutableIntStateOf(0) }
    LaunchedEffect(ready, vm.plan, planned, vm.stops, panel > 0) {
        if (!ready || vm.plan != PlanStep.PREVIEW || panel == 0) return@LaunchedEffect
        delay(80)
        val center = vm.areaCenter
        val shape = if (vm.travelMode == com.larpgps.app.core.TravelMode.AREA && center != null)
            listOf(0.0, 90.0, 180.0, 270.0).map { com.larpgps.app.core.Geo.destination(center, it, settings.areaRadius.toDouble()) }
        else planned.ifEmpty { vm.stops.map { it.point } }
        map.fit(shape, panel, !settings.reducedMotion)
    }
    LaunchedEffect(ready, vm.camera, onMap) {
        val request = vm.camera
        if (!ready || request == null || !onMap) return@LaunchedEffect
        when (request) {
            is CameraRequest.To -> map.flyTo(request.point, request.zoom, !settings.reducedMotion)
        }
        vm.camera = null
    }

    val wander = sim.motion as? com.larpgps.app.core.Motion.Wander
    val around = if (vm.travelMode != com.larpgps.app.core.TravelMode.AREA) null else if (picking) vm.draft?.point else vm.areaCenter
    LaunchedEffect(ready, wander?.center, wander?.radius, around, planning, settings.areaRadius) {
        if (wander != null && !planning) map.showArea(wander.center, wander.radius) else map.showArea(around, settings.areaRadius.toDouble())
    }

    BackHandler(!planning && vm.tab != Tab.MAP && vm.searchTarget == null) { vm.tab = Tab.MAP }
    BackHandler(planning && vm.searchTarget == null) { vm.planBack() }

    val navGap = if (settings.navCompat) 24.dp else 6.dp
    val navInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val contentBottom = navInset + navGap + if (settings.compact) 60.dp else 72.dp

    Box(Modifier.fillMaxSize()) {
        MapHost(map, settings, sim.fix?.point ?: settings.selection?.point)
        val motion = LocalLook.current.motion
        AnimatedContent(planning, transitionSpec = { fadeIn(tween((260 * motion).toInt())) togetherWith fadeOut(tween((200 * motion).toInt())) }, label = "planning") { open ->
            if (open) PlanScreen(vm, settings, map, mapError, onPanel = { panel = it }, onStart = { withPermissions { vm.startRoute() } }, onLocate = {
                // Without permission the simulated place still works.
                if (sim.running || AndroidMockSink.hasFineLocation(context)) vm.placeAtMyLocation()
                else locate.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
            }) else Box(Modifier.fillMaxSize()) {
                AnimatedContent(vm.tab, transitionSpec = {
                    val side = if (targetState.ordinal > initialState.ordinal) 1 else -1
                    val time = (240 * motion).toInt()
                    (fadeIn(tween(time)) + slideInHorizontally(spring(1f, 500f)) { (it / 14 * side * motion).toInt() }) togetherWith fadeOut(tween(time / 2))
                }, label = "tabs") { tab ->
                    holder.SaveableStateProvider(tab) {
                        // Other tabs sit on an opaque layer that also stops touches reaching the map.
                        val cover = Modifier.fillMaxSize().ambient().clickable(interactionSource = null, indication = null) {}
                        when (tab) {
                            Tab.MAP -> MapScreen(vm, settings, sim, map, mapError, contentBottom, issue = issue,
                                onStart = { move -> withPermissions { vm.activate(move) } },
                                onSetup = { vm.message = null; vm.larp.simulator.clearError(); vm.setupStep = com.larpgps.app.sim.SimService.issue(context)?.step ?: 0 })
                            Tab.ROUTES -> Box(cover) { RoutesScreen(vm, contentBottom) { withPermissions { vm.startRoute() } } }
                            Tab.LIBRARY -> Box(cover) { LibraryScreen(vm, contentBottom) { route -> withPermissions { vm.play(route) } } }
                            Tab.SETTINGS -> Box(cover) { SettingsScreen(vm, contentBottom) }
                        }
                    }
                }
                // A start requested from Saved or History reports its problem here.
                if (vm.tab != Tab.MAP) vm.message?.let {
                    Banner(it, Modifier.align(Alignment.BottomCenter).padding(start = 14.dp, end = 14.dp, bottom = contentBottom), onDismiss = { vm.message = null })
                }
                NavBar(vm.tab, settings.updates.available(com.larpgps.app.BuildConfig.VERSION_NAME), Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(start = 10.dp, end = 10.dp, bottom = navGap).widthIn(max = 560.dp)) { vm.tab = it }
            }
        }

        vm.toast?.let { text ->
            LaunchedEffect(text) { delay(2600); vm.toast = null }
            Box(Modifier.align(Alignment.BottomCenter).padding(bottom = contentBottom + 8.dp, start = 24.dp, end = 24.dp).glass(22.dp, 0.97f).padding(18.dp, 11.dp)) {
                Text(text, style = MaterialTheme.typography.bodyMedium)
            }
        }
        AnimatedVisibility(vm.searchTarget != null,
            enter = fadeIn(tween((180 * motion).toInt())) + slideInVertically(spring(1f, 500f)) { (it / 20 * motion).toInt() },
            exit = fadeOut(tween((140 * motion).toInt()))) { SearchScreen(vm) }
        vm.confirm?.let { action ->
            AlertDialog(onDismissRequest = { vm.confirm = null }, title = { Text("Start simulation?") },
                text = { Text("Apps on this phone will see the simulated location until you stop.") },
                confirmButton = { TextButton({ vm.confirm = null; action() }) { Text("Start") } },
                dismissButton = { TextButton({ vm.confirm = null }) { Text("Cancel", color = Muted) } })
        }
    }
}

@Composable
internal fun NavBar(current: Tab, badge: Boolean, modifier: Modifier, onSelect: (Tab) -> Unit) {
    val look = LocalLook.current
    val haptics = androidx.compose.ui.platform.LocalHapticFeedback.current
    val position by animateFloatAsState(current.ordinal.toFloat(), if (look.motion > 0f) spring(0.72f, 420f) else snap(), label = "indicator")
    val pill = Accent.copy(alpha = if (look.palette.light) 0.12f else 0.2f)
    Row(
        modifier.fillMaxWidth().then(if (look.lite) Modifier else Modifier.shadow(18.dp, CircleShape)).glass(32.dp, 0.95f).padding(6.dp)
            // Read while drawing, so the sliding highlight never recomposes the bar.
            .drawBehind {
                val w = size.width / Tab.entries.size
                val x = if (layoutDirection == androidx.compose.ui.unit.LayoutDirection.Rtl) size.width - w * (position + 1) else w * position
                drawRoundRect(pill, androidx.compose.ui.geometry.Offset(x, 0f), androidx.compose.ui.geometry.Size(w, size.height),
                    androidx.compose.ui.geometry.CornerRadius(size.height / 2))
            },
    ) {
        Tab.entries.forEach { tab ->
            val selected = tab == current
            val color by animateColorAsState(if (selected) AccentLight else Muted, label = "tint")
            val icon = when (tab) {
                Tab.MAP -> if (selected) Icons.MapOn else Icons.Map
                Tab.ROUTES -> if (selected) Icons.RouteOn else Icons.Route
                Tab.LIBRARY -> if (selected) Icons.BookmarkOn else Icons.Bookmark
                Tab.SETTINGS -> if (selected) Icons.SlidersOn else Icons.Sliders
            }
            Column(
                Modifier.weight(1f).clip(CircleShape).selectable(selected, role = Role.Tab) {
                    if (look.haptics && !selected) haptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.ContextClick)
                    onSelect(tab)
                }.padding(vertical = if (look.compact) 10.dp else 7.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box {
                    Icon(icon, tab.label, Modifier.size(22.dp), color)
                    if (badge && tab == Tab.SETTINGS) Box(Modifier.align(Alignment.TopEnd).size(7.dp).clip(CircleShape).background(AccentLight))
                }
                if (!look.compact) Text(tab.label, Modifier.padding(top = 3.dp), color = color, style = MaterialTheme.typography.labelSmall, maxLines = 1)
            }
        }
    }
}
