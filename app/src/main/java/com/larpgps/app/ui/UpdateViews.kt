package com.larpgps.app.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.larpgps.app.BuildConfig
import com.larpgps.app.data.Settings
import com.larpgps.app.net.UpdateInfo
import java.text.DateFormat
import java.util.Date

private fun MainViewModel.openRelease(context: android.content.Context, info: UpdateInfo) =
    Device.openPage(context, larp.updater.pageFor(info.tag, info.url))

private fun released(info: UpdateInfo) = if (info.published > 0) DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(info.published)) else null

/** Markdown is shown as plain text, without its heading and emphasis marks. */
private fun plain(notes: String) = notes.lines().joinToString("\n") { it.trimStart('#', ' ').replace("**", "").replace("`", "") }.trim()

@Composable
private fun Notes(info: UpdateInfo) {
    var open by remember { mutableStateOf(false) }
    if (info.notes.isBlank()) return
    TextButton({ open = !open }, contentPadding = PaddingValues(0.dp)) { Text(if (open) "Hide changes" else "What's new", color = AccentLight) }
    if (open) Text(plain(info.notes), Modifier.heightIn(max = 220.dp).verticalScroll(rememberScrollState()), color = Muted, style = MaterialTheme.typography.bodySmall)
}

/** Shown on the map once per release, never while a simulation runs. */
@Composable
fun UpdateCard(vm: MainViewModel, info: UpdateInfo, modifier: Modifier) {
    val context = LocalContext.current
    fun later() = vm.update { it.copy(updates = it.updates.copy(dismissed = it.updates.tag)) }
    Column(modifier.fillMaxWidth().glass(22.dp, 0.97f).animateContentSize().padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Update, null, Modifier.size(20.dp), AccentLight)
            Spacer(Modifier.width(10.dp))
            Column {
                Text("Update available", style = MaterialTheme.typography.titleMedium)
                Text("${BuildConfig.VERSION_NAME} → ${info.tag.trimStart('v', 'V')}" + (released(info)?.let { " · $it" } ?: ""),
                    color = Muted, style = MaterialTheme.typography.bodySmall)
            }
        }
        Notes(info)
        Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Pill("Later", Modifier.weight(1f)) { later() }
            Pill("View update", Modifier.weight(1f), kind = Kind.PRIMARY) { vm.openRelease(context, info); later() }
        }
    }
}

@Composable
fun UpdatesPage(vm: MainViewModel, s: Settings) {
    val context = LocalContext.current
    val info = s.updates
    val checking by vm.larp.updater.checking.collectAsState()
    val newer = info.available(BuildConfig.VERSION_NAME)
    Section("") {
        Column(Modifier.padding(16.dp, 12.dp)) {
            Text(if (checking) "Checking…" else info.status(BuildConfig.VERSION_NAME), style = MaterialTheme.typography.titleMedium)
            // A failed check says nothing about being current, but an update already found stays on offer.
            if (info.problem != null && newer) Text("Version ${info.tag.trimStart('v', 'V')} was found earlier.", color = Muted, style = MaterialTheme.typography.bodySmall)
            Spacer(Modifier.height(10.dp))
            Fact("Installed", BuildConfig.VERSION_NAME)
            Fact("Latest", if (info.tag.isEmpty()) "Unknown" else info.tag.trimStart('v', 'V') + (released(info)?.let { " · $it" } ?: ""))
            Fact("Last successful check", if (info.checkedAt == 0L) "Never" else DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(info.checkedAt)))
            if (newer) Notes(info)
        }
    }
    Spacer(Modifier.height(12.dp))
    if (newer) Pill("View update", Modifier.fillMaxWidth().padding(bottom = 8.dp), Icons.Update, Kind.PRIMARY) { vm.openRelease(context, info) }
    Pill("Check for updates", Modifier.fillMaxWidth(), kind = if (newer) Kind.SECONDARY else Kind.PRIMARY, enabled = !checking) { vm.checkForUpdates(manual = true) }
    Spacer(Modifier.height(12.dp))
    Section("") {
        ToggleRow("Check automatically", info.auto, "At most once a day, when you open the app") { v -> vm.update { it.copy(updates = it.updates.copy(auto = v)) } }
        LinkRow("All releases on GitHub") { Device.openPage(context, vm.larp.updater.releasesPage) }
    }
    Text("Larp GPS only opens the release page. It never downloads or installs anything by itself.",
        Modifier.padding(6.dp, 12.dp), color = Muted, style = MaterialTheme.typography.bodySmall)
}

@Composable
fun Fact(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
        Text(label, Modifier.weight(1f).alignByBaseline(), color = Muted)
        Text(value, Modifier.alignByBaseline(), style = MaterialTheme.typography.bodyLarge.merge(Numeric))
    }
}
