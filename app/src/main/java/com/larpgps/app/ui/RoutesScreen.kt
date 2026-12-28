package com.larpgps.app.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.larpgps.app.core.*
import com.larpgps.app.sim.Mode
import com.larpgps.app.sim.Scheduler
import com.larpgps.app.sim.Status
import java.text.DateFormat
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.util.Date

@Composable
fun RoutesScreen(vm: MainViewModel, bottom: androidx.compose.ui.unit.Dp, onStart: () -> Unit) {
    val context = LocalContext.current
    val settings by vm.settings.collectAsStateWithLifecycle()
    val sim by vm.sim.collectAsStateWithLifecycle()
    val schedules by vm.schedules.collectAsStateWithLifecycle()
    val routes by vm.routes.collectAsStateWithLifecycle()
    var naming by remember { mutableStateOf(false) }
    var scheduling by remember { mutableStateOf(false) }
    var more by rememberSaveable { mutableStateOf(false) }
    var daily by remember { mutableStateOf<Boolean?>(null) }
    var exact by remember { mutableStateOf(Scheduler.canExact(context)) }
    LifecycleResumeEffect(Unit) { exact = Scheduler.canExact(context); onPauseOrDispose {} }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/gpx+xml")) { it?.let(vm::exportGpx) }
    val import = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(vm::importGpx) }
    val unit = settings.unit
    val mode = vm.travelMode
    val area = mode == TravelMode.AREA
    val running = sim.running && (sim.mode == Mode.ROUTE || sim.mode == Mode.AREA)
    val pattern = remember { DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT) }
    val pickGpx = { import.launch(arrayOf("application/gpx+xml", "application/xml", "text/xml", "application/octet-stream")) }

    LazyColumn(Modifier.fillMaxSize().statusBarsPadding().padding(horizontal = 16.dp), contentPadding = PaddingValues(bottom = bottom), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { Header("Routes") }

        if (running) item {
            Card {
                Text(if (sim.status == Status.PAUSED) "Paused · ${sim.name}" else sim.name, style = MaterialTheme.typography.titleMedium)
                if (sim.mode == Mode.ROUTE) {
                    val travelled = sim.routeTravelled
                    val fraction = if (sim.routeLength > 0) (travelled / sim.routeLength).toFloat().coerceIn(0f, 1f) else 0f
                    LinearProgressIndicator({ fraction }, Modifier.fillMaxWidth().padding(vertical = 10.dp), color = Accent, trackColor = Line)
                    Row { Stat("Travelled", formatDistance(travelled, unit)); Stat("Remaining", formatDistance((sim.routeLength - travelled).coerceAtLeast(0.0), unit)) }
                    Row(Modifier.padding(top = 8.dp)) {
                        Stat("Speed", unit.format(sim.fix?.speed ?: 0.0))
                        Stat("Time left", formatDuration(((sim.routeLength - travelled).coerceAtLeast(0.0) / sim.speedMps).toLong()))
                    }
                } else {
                    Text("Moving inside the area · ${unit.format(sim.fix?.speed ?: 0.0)}", color = Muted)
                }
                Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Pill(if (sim.status == Status.PAUSED) "Resume" else "Pause", Modifier.weight(1f)) { vm.pauseOrResume() }
                    Pill(if (sim.travelling) "Stop here" else "Stop", Modifier.weight(1f), Icons.Stop, Kind.DANGER) { vm.stop() }
                }
            }
        }

        if (!vm.hasRoute) {
            vm.restoreRoute?.let { undo -> item { Pill("Undo clear route", Modifier.fillMaxWidth(), Icons.Undo, onClick = undo) } }
            item {
                Card {
                    Icon(Icons.Route, null, Modifier.padding(top = 4.dp).size(30.dp), AccentLight)
                    Text("Plan a route", Modifier.padding(top = 10.dp), style = MaterialTheme.typography.titleLarge)
                    Text("Pick where it begins, then where it ends. The road between them is worked out for you.",
                        Modifier.padding(top = 4.dp, bottom = 16.dp), color = Muted)
                    Pill("Choose starting location", Modifier.fillMaxWidth().heightIn(min = 56.dp), Icons.Pin, Kind.PRIMARY) { vm.newRoute() }
                }
            }
            item {
                Section("Other ways to begin") {
                    if (routes.isNotEmpty()) LinkRow("Saved routes", if (routes.size == 1) "1 route in your Library" else "${routes.size} routes in your Library", Icons.Bookmark) { vm.libraryTab = LibraryTab.ROUTES; vm.tab = Tab.LIBRARY }
                    LinkRow("Wander inside an area", "Moves at random around a point you choose", Icons.Locate) { vm.newArea() }
                    LinkRow("Import a GPX file", "Plays a recorded track", Icons.Update) { pickGpx() }
                }
            }
        } else {
            item {
                Card {
                    if (!vm.isTrack && vm.routeName.isNotBlank()) Text(vm.routeName, Modifier.padding(bottom = 6.dp), style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    RoutePoints(vm, reorder = true)
                    Spacer(Modifier.height(10.dp))
                    RouteFacts(vm, unit)
                    Pill(if (running) "Restart route" else if (area) "Start moving in this area" else "Start route", Modifier.padding(top = 14.dp).fillMaxWidth(), Icons.Play, Kind.PRIMARY, enabled = vm.canStartRoute, onClick = onStart)
                    Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Pill("View on map", Modifier.weight(1f), Icons.Map) { vm.viewRoute() }
                        Pill("New route", Modifier.weight(1f), Icons.Plus) { vm.newRoute() }
                    }
                    Pill("Clear route", Modifier.padding(top = 8.dp).fillMaxWidth(), Icons.Trash, Kind.DANGER) { vm.removeRoute() }
                }
            }
            item {
                Column(Modifier.fillMaxWidth().panel()) {
                    Row(Modifier.fillMaxWidth().clickable(role = Role.Button, onClickLabel = if (more) "Hide options" else "Show options") { more = !more }.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Sliders, null, Modifier.size(20.dp), AccentLight)
                        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                            Text("Route options", style = MaterialTheme.typography.bodyLarge)
                            Text("${mode.label} · ${unit.format(vm.routeSpeed)}", color = Muted, style = MaterialTheme.typography.bodySmall)
                        }
                        Icon(if (more) Icons.Up else Icons.Down, null, Modifier.size(16.dp), Muted)
                    }
                    val motion = LocalLook.current.motion
                    AnimatedVisibility(more, enter = fadeIn(tween((200 * motion).toInt())) + expandVertically(tween((240 * motion).toInt())),
                        exit = fadeOut(tween((120 * motion).toInt())) + shrinkVertically(tween((200 * motion).toInt()))) {
                        Column(Modifier.padding(bottom = 8.dp)) {
                            Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                if (area) RadiusRow(vm, settings) else ModePicker(vm)
                                RouteSpeed(vm, unit)
                                if (!area) {
                                    Text("At the destination", style = MaterialTheme.typography.bodyLarge)
                                    ChipRow(RouteEnd.entries.toList(), settings.routeEnd, { it.label }) { end -> vm.update { it.copy(routeEnd = end) } }
                                }
                                Spacer(Modifier.height(2.dp))
                            }
                            if (!area) LinkRow("Reverse", "Travel from the destination back to the start", Icons.Swap) { vm.reverseRoute() }
                            if (vm.canStartRoute) {
                                LinkRow("Save to Library", "Keeps the route for later, also offline", Icons.Bookmark) { vm.saveRoute() }
                                LinkRow("Schedule", "Run it at a set time, once or daily", Icons.Calendar) { scheduling = true }
                            }
                            LinkRow("Rename", vm.routeTitle, Icons.Edit) { naming = true }
                            if (!area) LinkRow("Export as GPX", "Saves a file other apps can open", Icons.Share) { export.launch("larpgps-route.gpx") }
                            LinkRow("Import a GPX file", "Replaces this route", Icons.Update) { pickGpx() }
                        }
                    }
                }
            }
        }

        if (schedules.isNotEmpty()) {
            item { Text("Schedules", Modifier.padding(top = 8.dp), style = MaterialTheme.typography.titleMedium) }
            if (!exact) item {
                Banner("Exact alarms are off, so schedules may run several minutes late.", color = AccentLight, action = "Allow exact timing",
                    onAction = { Device.exactAlarmSettings(context) })
            }
            items(schedules, key = { it.id }) { s ->
                val name = routes.firstOrNull { it.id == s.routeId }?.name ?: "Deleted route"
                Card {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(name, style = MaterialTheme.typography.titleSmall)
                            Text((if (s.daily) "Daily · next " else "Once · ") + pattern.format(Date(s.at)), color = Muted, style = MaterialTheme.typography.bodySmall)
                            if (s.lastResult.isNotEmpty()) Text(s.lastResult, color = Muted, style = MaterialTheme.typography.bodySmall)
                        }
                        Switch(s.enabled, { vm.setScheduleEnabled(s, it) }, Modifier.semantics { contentDescription = "Schedule for $name" })
                        IconButton({ vm.deleteSchedule(s) }) { Icon(Icons.Trash, "Delete schedule for $name", Modifier.size(19.dp), Muted) }
                    }
                }
            }
            item {
                Text(if (android.os.Build.VERSION.SDK_INT >= 34) "On this Android version a schedule sends a notification; tap it to start."
                    else "Schedules start automatically when Android allows it, otherwise you get a notification.",
                    color = Muted, style = MaterialTheme.typography.bodySmall)
            }
        }
        if (vm.hasRoute && vm.needsRoads) item {
            Text("Road routes: FOSSGIS OSRM · Data © OpenStreetMap contributors · openstreetmap.org/fixthemap", color = Muted, style = MaterialTheme.typography.labelSmall)
        }
    }
    if (naming) TextPrompt("Route name", "Name", vm.routeTitle, { naming = false }) { vm.routeName = it }
    daily?.let { d -> WhenPicker({ daily = null }) { at -> daily = null; vm.schedule(at, d) } }
    if (scheduling) AlertDialog(
        onDismissRequest = { scheduling = false },
        title = { Text("Schedule this route") },
        text = { Text("The route is saved, then runs at the date and time you pick.") },
        confirmButton = {
            Row {
                TextButton({ scheduling = false; daily = false }) { Text("Once") }
                TextButton({ scheduling = false; daily = true }) { Text("Daily") }
            }
        },
        dismissButton = { TextButton({ scheduling = false }) { Text("Cancel", color = Muted) } },
    )
}

/** Date, then time, in the app's own theme. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun WhenPicker(onDismiss: () -> Unit, onPicked: (Long) -> Unit) {
    val context = LocalContext.current
    val zone = remember { ZoneId.systemDefault() }
    val soon = remember { ZonedDateTime.now(zone).plusMinutes(5) }
    var date by remember { mutableStateOf<LocalDate?>(null) }
    val picked = date
    if (picked == null) {
        // The picker works in UTC midnights, so convert through a plain date.
        val today = soon.toLocalDate()
        fun utc(d: LocalDate) = d.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        val state = rememberDatePickerState(initialSelectedDateMillis = utc(today), selectableDates = object : SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long) = utcTimeMillis >= utc(ZonedDateTime.now(zone).toLocalDate())
        })
        DatePickerDialog(onDismiss, confirmButton = {
            TextButton({ state.selectedDateMillis?.let { date = Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate() } }) { Text("Next") }
        }, dismissButton = { TextButton(onDismiss) { Text("Cancel", color = Muted) } }) { DatePicker(state) }
    } else {
        val time = rememberTimePickerState(soon.hour, soon.minute, android.text.format.DateFormat.is24HourFormat(context))
        AlertDialog(onDismiss, title = { Text("Start time") }, text = { TimePicker(time) },
            confirmButton = { TextButton({ onPicked(picked.atTime(time.hour, time.minute).atZone(zone).toInstant().toEpochMilli()) }) { Text("Schedule") } },
            dismissButton = { TextButton(onDismiss) { Text("Cancel", color = Muted) } })
    }
}
