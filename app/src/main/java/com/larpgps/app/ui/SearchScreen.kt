package com.larpgps.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.larpgps.app.core.CoordinateParser

@Composable
fun SearchScreen(vm: MainViewModel) {
    val recent by vm.recent.collectAsStateWithLifecycle()
    val favorites by vm.favorites.collectAsStateWithLifecycle()
    val focus = remember { FocusRequester() }
    fun close() { vm.searchTarget = null; vm.search("") }
    BackHandler { close() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    // Kept while the screen fades out, when the target is already gone.
    val title = remember {
        when (vm.searchTarget) {
            SearchTarget.ROUTE_COORDINATES -> "Enter coordinates"
            SearchTarget.ROUTE_POINT -> when (vm.plan) { PlanStep.START -> "Find a start"; PlanStep.STOP -> "Find a stop"; PlanStep.CENTER -> "Find a centre"; else -> "Find a destination" }
            else -> "Search"
        }
    }
    val coordinates = CoordinateParser.parse(vm.query)

    Column(Modifier.fillMaxSize().ambient().clickable(interactionSource = null, indication = null) {}.systemBarsPadding().imePadding().padding(horizontal = 16.dp)) {
        Header(title, onBack = ::close)
        Field(vm.query, { vm.search(it) }, if (vm.searchTarget == SearchTarget.ROUTE_COORDINATES) "Latitude, longitude" else "City, address, landmark or lat, lon", Modifier.focusRequester(focus), Icons.Search,
            onDone = { vm.search(vm.query, immediate = true) })
        val context = androidx.compose.ui.platform.LocalContext.current
        Row(Modifier.padding(top = 8.dp)) {
            Chip("Paste from clipboard", false) {
                val text = Device.paste(context)
                if (text.isNullOrBlank()) vm.toast = "Nothing to paste" else vm.search(text.trim().take(200), immediate = true)
            }
        }
        if (vm.searching) LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 8.dp), color = Accent, trackColor = Line)
        LazyColumn(Modifier.fillMaxSize().padding(top = 8.dp)) {
            if (coordinates != null) item {
                Result("Use these coordinates", coordinates.pretty(), Icons.Locate) { vm.choose(coordinates, "Custom coordinates", "", false) }
            }
            vm.searchError?.let { error ->
                item { Banner(error, action = "Try again", onAction = { vm.search(vm.query, immediate = true) }) }
            }
            items(vm.results) { place ->
                Result(place.name, place.region, Icons.Pin) { vm.choose(place.point, place.name, place.region, true) }
            }
            if (vm.searched && vm.results.isEmpty()) item {
                EmptyState(Icons.Search, "No matches", "Try a different spelling, add a city or country, or enter coordinates.")
            }
            if (vm.query.isBlank()) {
                if (recent.isNotEmpty()) {
                    item {
                        Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("Recent", Modifier.weight(1f), color = Muted, style = MaterialTheme.typography.labelMedium)
                            TextButton({ vm.db { clearSearches() } }) { Text("Clear", color = AccentLight) }
                        }
                    }
                    items(recent) { r -> Result(r.label, r.region, Icons.Clock) { vm.choose(com.larpgps.app.core.GeoPoint(r.lat, r.lon), r.label, r.region, false) } }
                }
                if (favorites.isNotEmpty()) {
                    item { Text("Saved", Modifier.padding(vertical = 10.dp), color = Muted, style = MaterialTheme.typography.labelMedium) }
                    items(favorites.take(6)) { f ->
                        Result(f.name, f.point.pretty(), Icons.favoriteChoices[f.icon] ?: Icons.Pin) { vm.choose(f.point, f.name, f.folder, false) }
                    }
                }
                if (recent.isEmpty() && favorites.isEmpty()) item {
                    EmptyState(Icons.Search, "Search anywhere", "Place search needs a connection. Coordinates work offline.")
                }
            } else if (coordinates == null && (vm.query.trim().length < 3 || vm.searchTarget == SearchTarget.ROUTE_COORDINATES)) item {
                Text(if (vm.searchTarget == SearchTarget.ROUTE_COORDINATES) "Example: 48.8584, 2.2945" else "Type at least 3 characters.", Modifier.padding(12.dp), color = Muted)
            }
            item { Text("Search: Photon by komoot · Data © OpenStreetMap contributors", Modifier.padding(12.dp), color = Muted, style = MaterialTheme.typography.labelSmall) }
        }
    }
}

@Composable
private fun Result(title: String, subtitle: String, icon: ImageVector, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 11.dp, horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, Modifier.size(20.dp), AccentLight)
        Column(Modifier.padding(start = 14.dp)) {
            Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (subtitle.isNotBlank()) Text(subtitle, color = Muted, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}
