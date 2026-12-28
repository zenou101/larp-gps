package com.larpgps.app.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.larpgps.app.core.formatDuration
import com.larpgps.app.data.Favorite
import java.text.DateFormat
import java.util.Date

@Composable
fun HistoryScreen(vm: MainViewModel, bottom: androidx.compose.ui.unit.Dp, header: Boolean = true) {
    val entries by vm.history.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    var clearing by remember { mutableStateOf(false) }
    var favorite by remember { mutableStateOf<Favorite?>(null) }
    val dates = remember { DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT) }

    LazyColumn(Modifier.fillMaxSize().then(if (header) Modifier.statusBarsPadding() else Modifier).padding(horizontal = 16.dp), contentPadding = PaddingValues(bottom = bottom), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (header) item { Header("History") }
        item {
            Section("") {
                ToggleRow("Keep history", settings.historyEnabled, "Simulated locations only, stored on this phone") { on -> vm.update { it.copy(historyEnabled = on) } }
            }
        }
        items(entries, key = { it.id }) { e ->
            Card {
                Text(e.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("${e.point.pretty()} · ${e.mode}", color = Muted, style = MaterialTheme.typography.bodySmall)
                Text(dates.format(Date(e.startedAt)) + if (e.durationMs > 0) " · ${formatDuration(e.durationMs / 1000)}" else "",
                    color = Muted, style = MaterialTheme.typography.bodySmall)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton({ vm.show(e.point, e.name) }) { Text("View on map", color = AccentLight) }
                    TextButton({ favorite = Favorite(name = e.name, lat = e.lat, lon = e.lon) }) { Text("Save", color = AccentLight) }
                    Spacer(Modifier.weight(1f))
                    IconButton({ vm.db { delete(e) } }) { Icon(Icons.Trash, "Delete ${e.name} from history", Modifier.size(19.dp), Muted) }
                }
            }
        }
        if (entries.isNotEmpty()) item {
            TextButton({ clearing = true }, Modifier.fillMaxWidth()) { Text("Clear all history", color = Danger) }
        }
        if (entries.isEmpty()) item {
            EmptyState(Icons.Clock, "No history", if (settings.historyEnabled) "Your simulated locations will appear here." else "History is turned off.")
        }
    }
    if (clearing) Confirm("Clear all history?", "Every history entry will be deleted. This cannot be undone.", "Clear", { clearing = false }) { vm.db { clearHistory() } }
    favorite?.let { FavoriteEditor(vm, it) { favorite = null } }
}
