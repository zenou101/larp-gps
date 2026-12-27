package com.larpgps.app.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.larpgps.app.data.Favorite
import com.larpgps.app.data.Folder

@Composable
fun SavedScreen(vm: MainViewModel, bottom: androidx.compose.ui.unit.Dp, header: Boolean = true) {
    val favorites by vm.favorites.collectAsStateWithLifecycle()
    val folders by vm.folders.collectAsStateWithLifecycle()
    var query by rememberSaveable { mutableStateOf("") }
    var byName by rememberSaveable { mutableStateOf(false) }
    var folder by rememberSaveable { mutableStateOf<String?>(null) }
    var newFolder by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<Favorite?>(null) }
    var deleting by remember { mutableStateOf<Favorite?>(null) }
    var deletingFolder by remember { mutableStateOf<String?>(null) }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { it?.let(vm::exportFavorites) }
    val import = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(vm::importFavorites) }

    val shown = favorites
        .filter { folder == null || it.folder == folder }
        .filter { query.isBlank() || it.name.contains(query, true) || it.notes.contains(query, true) || it.folder.contains(query, true) }
        .let { list -> if (byName) list.sortedBy { it.name.lowercase() } else list.sortedByDescending { it.createdAt } }

    LazyColumn(Modifier.fillMaxSize().then(if (header) Modifier.statusBarsPadding() else Modifier).padding(horizontal = 16.dp), contentPadding = PaddingValues(bottom = bottom), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (header) item { Header("Saved") }
        item { Field(query, { query = it }, "Search saved places", icon = Icons.Search) }
        item {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Chip("All", folder == null) { folder = null }
                folders.forEach { f -> Chip(f.name, folder == f.name) { folder = f.name } }
                Chip("+ Folder", false) { newFolder = true }
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Chip("Newest", !byName) { byName = false }
                Chip("Name", byName) { byName = true }
                Spacer(Modifier.weight(1f))
                if (folder != null) TextButton({ deletingFolder = folder }) { Text("Delete folder", color = Danger) }
            }
        }
        items(shown, key = { it.id }) { f ->
            Card {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.favoriteChoices[f.icon] ?: Icons.Pin, null, Modifier.size(22.dp), AccentLight)
                    Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                        Text(f.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(f.point.pretty() + if (f.folder.isNotBlank()) " · ${f.folder}" else "", color = Muted, style = MaterialTheme.typography.bodySmall)
                        if (f.notes.isNotBlank()) Text(f.notes, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    GlassButton(Icons.Play, "Simulate ${f.name}", size = 40.dp) { vm.activate(f.point, f.name) }
                }
                Row(Modifier.padding(top = 4.dp)) {
                    TextButton({ vm.show(f.point, f.name, f.folder) }) { Text("View on map", color = AccentLight) }
                    Spacer(Modifier.weight(1f))
                    IconButton({ editing = f }) { Icon(Icons.Edit, "Edit ${f.name}", Modifier.size(19.dp), Muted) }
                    IconButton({ deleting = f }) { Icon(Icons.Trash, "Delete ${f.name}", Modifier.size(19.dp), Muted) }
                }
            }
        }
        if (shown.isEmpty()) item {
            EmptyState(Icons.Bookmark, if (favorites.isEmpty()) "Nothing saved yet" else "No matches",
                if (favorites.isEmpty()) "Pick a place on the map and tap the bookmark." else "Change the search or folder.")
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Pill("Export", Modifier.weight(1f), enabled = favorites.isNotEmpty()) { export.launch("larpgps-saved.json") }
                Pill("Import", Modifier.weight(1f)) { import.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) }
            }
        }
    }

    if (newFolder) TextPrompt("New folder", "Folder name", onDismiss = { newFolder = false }) { name ->
        vm.db { addFolder(Folder(name.take(60))) }
        folder = name.take(60)
    }
    editing?.let { FavoriteEditor(vm, it) { editing = null } }
    deleting?.let { f -> Confirm("Delete location?", "“${f.name}” will be removed. This cannot be undone.", "Delete", { deleting = null }) { vm.db { delete(f) } } }
    deletingFolder?.let { name ->
        Confirm("Delete folder?", "“$name” will be removed. Its locations are kept.", "Delete", { deletingFolder = null }) {
            vm.db { deleteFolder(name) }
            folder = null
        }
    }
}

@Composable
fun Card(content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Bg2).border(1.dp, Line, RoundedCornerShape(20.dp)).padding(14.dp), content = content)
}

@Composable
fun FavoriteEditor(vm: MainViewModel, initial: Favorite, onDone: () -> Unit) {
    val folders by vm.folders.collectAsStateWithLifecycle()
    var name by remember { mutableStateOf(initial.name) }
    var icon by remember { mutableStateOf(initial.icon) }
    var folder by remember { mutableStateOf(initial.folder) }
    var notes by remember { mutableStateOf(initial.notes) }
    AlertDialog(
        onDismissRequest = onDone,
        title = { Text(if (initial.id == 0L) "Save location" else "Edit location") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Field(name, { name = it.take(120) }, "Name")
                Row(Modifier.horizontalScroll(rememberScrollState())) {
                    Icons.favoriteChoices.forEach { (key, vector) ->
                        IconButton({ icon = key }) { Icon(vector, "Icon $key", Modifier.size(22.dp), if (icon == key) AccentLight else Muted) }
                    }
                }
                Field(folder, { folder = it.take(60) }, "Folder (optional)")
                if (folders.isNotEmpty()) ChipRow(folders.map { it.name }, folder, { it }) { folder = if (folder == it) "" else it }
                Field(notes, { notes = it.take(2000) }, "Notes", singleLine = false)
            }
        },
        confirmButton = {
            TextButton({
                val saved = initial.copy(name = name.trim(), icon = icon, folder = folder.trim(), notes = notes.trim())
                vm.db {
                    save(saved)
                    if (saved.folder.isNotBlank()) addFolder(Folder(saved.folder))
                }
                if (initial.id == 0L) vm.toast = "Location saved"
                onDone()
            }, enabled = name.isNotBlank()) { Text("Save") }
        },
        dismissButton = { TextButton(onDone) { Text("Cancel", color = Muted) } },
    )
}
