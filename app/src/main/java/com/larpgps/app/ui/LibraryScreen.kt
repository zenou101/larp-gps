package com.larpgps.app.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.larpgps.app.core.TravelMode
import com.larpgps.app.data.SavedRoute

enum class LibraryTab(val label: String) { PLACES("Places"), ROUTES("Routes"), HISTORY("History") }

/** Saved places, saved routes and history in one place. */
@Composable
fun LibraryScreen(vm: MainViewModel, bottom: Dp, onPlay: (SavedRoute) -> Unit) {
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Column(Modifier.padding(horizontal = 16.dp)) {
            Header("Library")
            ChipRow(LibraryTab.entries.toList(), vm.libraryTab, { it.label }, Modifier.padding(bottom = 8.dp)) { vm.libraryTab = it }
        }
        when (vm.libraryTab) {
            LibraryTab.PLACES -> SavedScreen(vm, bottom, header = false)
            LibraryTab.ROUTES -> SavedRoutes(vm, bottom, onPlay)
            LibraryTab.HISTORY -> HistoryScreen(vm, bottom, header = false)
        }
    }
}

@Composable
private fun SavedRoutes(vm: MainViewModel, bottom: Dp, onPlay: (SavedRoute) -> Unit) {
    val routes by vm.routes.collectAsStateWithLifecycle()
    var deleting by remember { mutableStateOf<SavedRoute?>(null) }
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp), contentPadding = PaddingValues(bottom = bottom), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items(routes, key = { it.id }) { route ->
            val mode = TravelMode.entries.firstOrNull { it.name == route.mode } ?: TravelMode.STRAIGHT
            Card {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(route.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(mode.label + if (route.roadPath.isNotEmpty()) " · plays offline along roads" else "", color = Muted, style = MaterialTheme.typography.bodySmall)
                    }
                    GlassButton(Icons.Play, "Play ${route.name}", size = 40.dp) { onPlay(route) }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton({ vm.load(route); vm.tab = Tab.ROUTES }) { Text("Open", color = AccentLight) }
                    Spacer(Modifier.weight(1f))
                    IconButton({ deleting = route }) { Icon(Icons.Trash, "Delete ${route.name}", Modifier.size(19.dp), Muted) }
                }
            }
        }
        if (routes.isEmpty()) item { EmptyState(Icons.Route, "No saved routes", "Plan a route, then save it from its options.", action = "Plan a route") { vm.newRoute() } }
    }
    deleting?.let { r -> Confirm("Delete route?", "“${r.name}” and its schedules will be removed. This cannot be undone.", "Delete", { deleting = null }) { vm.deleteRoute(r) } }
}
