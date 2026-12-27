package com.larpgps.app.ui

import android.Manifest
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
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
    LarpTheme(settings.look()) {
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
            if (settings.onboarded) Main(vm) else Onboarding(vm)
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

    map.onPick = { vm.follow = false; vm.select(it) }
    map.onUserPan = { vm.follow = false }
    map.onError = { mapError = it }
    map.onCamera = { view -> if (view != vm.settings.value.camera) vm.update { it.copy(camera = view) } }

    LifecycleResumeEffect(ready, sim.running) {
        if (!sim.running) vm.larp.lastRealLocation()?.let(map::showDevice)
        onPauseOrDispose {}
    }
    LaunchedEffect(ready, settings.selection?.point) { map.showSelected(settings.selection?.point) }
    LaunchedEffect(ready, sim.fix?.point) { map.showActive(sim.fix?.point, settings.updateMs, vm.follow && vm.tab == Tab.MAP) }
    LaunchedEffect(ready, settings.look().motion > 0f) { map.setPulse(settings.look().motion > 0f) }
    LaunchedEffect(ready, vm.tab) { map.setVisible(vm.tab == Tab.MAP) }
    // A running route is drawn even when it was started from the Library, a schedule or a notification.
    val playing = (sim.motion as? com.larpgps.app.core.Motion.Route)?.path?.points
    LaunchedEffect(ready, playing, vm.routeLine, vm.stops, vm.roadActive) {
        if (playing != null && playing != vm.routeLine) map.showRoute(playing, listOf(playing.first(), playing.last()), true)
        else map.showRoute(vm.routeLine, if (vm.stops.size > 30) emptyList() else vm.stops.map { it.point }, vm.roadActive)
    }
    LaunchedEffect(ready, vm.camera, vm.tab) {
        val request = vm.camera
        if (!ready || request == null || vm.tab != Tab.MAP) return@LaunchedEffect
        when (request) {
            is CameraRequest.To -> map.flyTo(request.point, request.zoom, !settings.reducedMotion)
            is CameraRequest.Fit -> map.fit(request.points)
        }
        vm.camera = null
    }

    val wander = sim.motion as? com.larpgps.app.core.Motion.Wander
    val planned = if (vm.travelMode == com.larpgps.app.core.TravelMode.AREA) vm.stops.lastOrNull()?.point else null
    LaunchedEffect(ready, wander?.center, wander?.radius, planned, settings.areaRadius) {
        if (wander != null) map.showArea(wander.center, wander.radius) else map.showArea(planned, settings.areaRadius.toDouble())
    }

    BackHandler(vm.tab != Tab.MAP && vm.searchTarget == null) { vm.tab = Tab.MAP }

    val navGap = if (settings.navCompat) 24.dp else 6.dp
    val navInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val contentBottom = navInset + navGap + if (settings.compact) 60.dp else 72.dp

    Box(Modifier.fillMaxSize()) {
        MapHost(map, settings, sim.fix?.point ?: settings.selection?.point)
        val duration = (220 * settings.look().motion).toInt()
        AnimatedContent(vm.tab, transitionSpec = { fadeIn(tween(duration)) togetherWith fadeOut(tween(duration)) }, label = "tabs") { tab ->
            holder.SaveableStateProvider(tab) {
                // Other tabs sit on an opaque layer that also stops touches reaching the map.
                val cover = Modifier.fillMaxSize().background(LocalLook.current.background).clickable(interactionSource = null, indication = null) {}
                when (tab) {
                    Tab.MAP -> MapScreen(vm, settings, sim, map, mapError, contentBottom,
                        onStart = { move -> withPermissions { vm.activate(move) } },
                        onSetup = { vm.message = null; vm.larp.simulator.clearError(); vm.update { it.copy(onboarded = false) } })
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
        NavBar(vm.tab, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(start = 10.dp, end = 10.dp, bottom = navGap).widthIn(max = 560.dp)) { vm.tab = it }

        vm.toast?.let { text ->
            LaunchedEffect(text) { delay(2600); vm.toast = null }
            Box(Modifier.align(Alignment.BottomCenter).padding(bottom = contentBottom + 8.dp, start = 24.dp, end = 24.dp).glass(22.dp, 0.97f).padding(18.dp, 11.dp)) {
                Text(text, style = MaterialTheme.typography.bodyMedium)
            }
        }
        if (vm.searchTarget != null) SearchScreen(vm)
        vm.confirm?.let { action ->
            AlertDialog(onDismissRequest = { vm.confirm = null }, title = { Text("Start simulation?") },
                text = { Text("Apps on this phone will see the simulated location until you stop.") },
                confirmButton = { TextButton({ vm.confirm = null; action() }) { Text("Start") } },
                dismissButton = { TextButton({ vm.confirm = null }) { Text("Cancel", color = Muted) } })
        }
    }
}

@Composable
private fun NavBar(current: Tab, modifier: Modifier, onSelect: (Tab) -> Unit) {
    val icons = mapOf(Tab.MAP to Icons.Map, Tab.ROUTES to Icons.Route, Tab.LIBRARY to Icons.Bookmark, Tab.SETTINGS to Icons.Sliders)
    val look = LocalLook.current
    Row(modifier.fillMaxWidth().glass(30.dp, 0.96f).padding(vertical = if (look.compact) 5.dp else 7.dp)) {
        Tab.entries.forEach { tab ->
            val selected = tab == current
            val color by animateColorAsState(if (selected) AccentLight else Muted, label = "tint")
            val bar by animateDpAsState(if (selected) 16.dp else 0.dp,
                if (look.motion > 0f) spring(dampingRatio = 0.6f, stiffness = 400f) else snap(), label = "indicator")
            Column(Modifier.weight(1f).selectable(selected, role = Role.Tab) { onSelect(tab) }.padding(vertical = 3.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(icons.getValue(tab), tab.label, Modifier.size(21.dp), color)
                if (!look.compact) Text(tab.label, color = color, style = MaterialTheme.typography.labelSmall, maxLines = 1)
                Box(Modifier.padding(top = 2.dp).size(bar.coerceAtLeast(0.dp), 3.dp).clip(CircleShape).background(Accent))
            }
        }
    }
}
