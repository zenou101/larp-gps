package com.larpgps.app.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.larpgps.app.core.*
import com.larpgps.app.sim.Mode
import com.larpgps.app.sim.Scheduler
import com.larpgps.app.sim.Status
import kotlinx.coroutines.launch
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
    var more by remember { mutableStateOf(false) }
    var daily by remember { mutableStateOf<Boolean?>(null) }
    var exact by remember { mutableStateOf(Scheduler.canExact(context)) }
    LifecycleResumeEffect(Unit) { exact = Scheduler.canExact(context); onPauseOrDispose {} }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/gpx+xml")) { it?.let(vm::exportGpx) }
    val import = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(vm::importGpx) }
    val unit = settings.unit
    val mode = vm.travelMode
    val area = mode == TravelMode.AREA
    val running = sim.running && (sim.mode == Mode.ROUTE || sim.mode == Mode.AREA)
    val center = vm.areaCenter
    val when_ = remember { DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT) }

    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()
    LazyColumn(state = list, modifier = Modifier.fillMaxSize().statusBarsPadding().padding(horizontal = 16.dp), contentPadding = PaddingValues(bottom = bottom), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Header("Routes") {
                // Jumps to the schedule manager at the end of the list.
                Chip(if (schedules.isEmpty()) "Schedules" else "Schedules · ${schedules.count { it.enabled }}", false) {
                    scope.launch { list.animateScrollToItem((list.layoutInfo.totalItemsCount - schedules.size - 2).coerceAtLeast(0)) }
                }
            }
        }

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
                        Stat("Progress", "${(fraction * 100).toInt()}%")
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

        item { ChipRow(TravelMode.entries.toList(), mode, { it.label }) { vm.chooseMode(it) } }

        if (vm.stops.size > 30) item {
            Card {
                Text("${vm.stops.size} track points", style = MaterialTheme.typography.titleSmall)
                Text("Large tracks are not listed point by point. Preview them on the map.", color = Muted, style = MaterialTheme.typography.bodySmall)
            }
        } else if (!area) itemsIndexed(vm.stops) { i, stop ->
            fun swap(other: Int) = vm.updateStops(vm.stops.toMutableList().also { it[i] = it[other].also { _ -> it[other] = it[i] } })
            Card {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(if (i == 0) "A" else if (i == vm.stops.lastIndex) "B" else "$i", color = AccentLight, style = MaterialTheme.typography.titleMedium)
                    Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                        Text(stop.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(if (i == 0) "Start" else if (i == vm.stops.lastIndex) "Destination" else "Waypoint", color = Muted, style = MaterialTheme.typography.bodySmall)
                    }
                    IconButton({ swap(i - 1) }, enabled = i > 0) { Icon(Icons.Up, "Move point up", Modifier.size(18.dp)) }
                    IconButton({ swap(i + 1) }, enabled = i < vm.stops.lastIndex) { Icon(Icons.Down, "Move point down", Modifier.size(18.dp)) }
                    IconButton({ vm.updateStops(vm.stops.filterIndexed { n, _ -> n != i }) }) { Icon(Icons.Close, "Remove point", Modifier.size(18.dp), Muted) }
                }
            }
        }

        if (area) item {
            Card {
                Text(if (center == null) "Choose the centre of the area" else "Centre: ${vm.areaName}", style = MaterialTheme.typography.titleSmall)
                SliderRow("Radius", settings.areaRadius, 50f..5000f, formatDistance(settings.areaRadius.toDouble(), unit)) { v -> vm.update { it.copy(areaRadius = v) } }
            }
        }

        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Pill(if (area) "Search centre" else if (vm.stops.isEmpty()) "Add start" else if (vm.stops.size == 1) "Add destination" else "Add waypoint",
                    Modifier.weight(1f), Icons.Plus) { vm.searchTarget = SearchTarget.ROUTE_STOP }
                Pill("Use map pin", Modifier.weight(1f), Icons.Pin, enabled = settings.selection != null) {
                    settings.selection?.let { vm.addStop(it.point, it.name) }
                }
            }
        }

        vm.routeError?.let { error ->
            item {
                Banner(error, action = if (vm.needsRoads) "Retry" else null, onAction = { vm.requestRoad() }, onDismiss = { vm.routeError = null })
                if (vm.needsRoads) TextButton({ vm.chooseMode(TravelMode.STRAIGHT) }) { Text("Use a straight line instead", color = AccentLight) }
            }
        }
        if (vm.routing) item { LinearProgressIndicator(Modifier.fillMaxWidth(), color = Accent, trackColor = Line) }

        item {
            Card {
                Text(vm.routeName, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(when {
                    area -> "Random movement within the radius"
                    vm.roadActive -> "Follows roads and paths"
                    vm.needsRoads -> "Road route appears once two points are set"
                    mode == TravelMode.FLIGHT -> "Great-circle flight path with climb and descent"
                    else -> "Straight lines between points (not roads)"
                }, color = if (vm.roadActive) Success else Muted, style = MaterialTheme.typography.bodySmall)
                if (!area) Row(Modifier.padding(top = 10.dp)) {
                    Stat("Distance", formatDistance(vm.routeLength, unit))
                    Stat("Travel time", formatDuration((vm.routeLength / vm.routeSpeed).toLong()))
                }
                SliderRow("Speed", speedToSlider(vm.routeSpeed), 0f..1f, unit.format(vm.routeSpeed)) { vm.changeRouteSpeed(sliderToSpeed(it)) }
                if (mode == TravelMode.CUSTOM) ToggleRow("Follow roads", vm.customRoads) { vm.setRoads(it) }
                if (!area) ChipRow(RouteEnd.entries.toList(), settings.routeEnd, { it.label }) { end -> vm.update { it.copy(routeEnd = end) } }
            }
        }

        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Pill(if (running) "Restart" else "Start", Modifier.fillMaxWidth(), Icons.Play, Kind.PRIMARY, enabled = vm.canStartRoute, onClick = onStart)
                Row(Modifier.fillMaxWidth().panel().padding(horizontal = 4.dp)) {
                    IconAction(Icons.Map, "Preview", Modifier.weight(1f), if (area) center != null else vm.stops.isNotEmpty()) { vm.preview() }
                    IconAction(Icons.Swap, "Reverse", Modifier.weight(1f), !area && vm.stops.size >= 2) { vm.reverseRoute() }
                    IconAction(Icons.Bookmark, "Save", Modifier.weight(1f), vm.canStartRoute) { vm.saveRoute() }
                    IconAction(Icons.Calendar, "Schedule", Modifier.weight(1f), vm.canStartRoute) { scheduling = true }
                    IconAction(Icons.More, "More", Modifier.weight(1f)) { more = true }
                }
            }
        }

        item { Text("Schedules", Modifier.padding(top = 8.dp), style = MaterialTheme.typography.titleMedium) }
        if (schedules.isEmpty()) item { Text("Nothing scheduled. Set up a route and tap Schedule.", color = Muted, style = MaterialTheme.typography.bodySmall) }
        if (!exact && schedules.isNotEmpty()) item {
            Banner("Exact alarms are off, so schedules may run several minutes late.", color = AccentLight, action = "Allow exact timing",
                onAction = { Device.exactAlarmSettings(context) })
        }
        items(schedules) { s ->
            Card {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(routes.firstOrNull { it.id == s.routeId }?.name ?: "Deleted route", style = MaterialTheme.typography.titleSmall)
                        Text((if (s.daily) "Daily · next " else "Once · ") + when_.format(Date(s.at)), color = Muted, style = MaterialTheme.typography.bodySmall)
                        if (s.lastResult.isNotEmpty()) Text(s.lastResult, color = Muted, style = MaterialTheme.typography.bodySmall)
                    }
                    Switch(s.enabled, { vm.setScheduleEnabled(s, it) })
                    IconButton({ vm.deleteSchedule(s) }) { Icon(Icons.Trash, "Delete schedule", Modifier.size(19.dp), Muted) }
                }
            }
        }
        item {
            Text(if (android.os.Build.VERSION.SDK_INT >= 34) "On this Android version a schedule sends a notification; tap it to start."
                else "Schedules start automatically when Android allows it, otherwise you get a notification.",
                color = Muted, style = MaterialTheme.typography.bodySmall)
            Text("Road routes: FOSSGIS OSRM · Data © OpenStreetMap contributors · openstreetmap.org/fixthemap",
                Modifier.padding(top = 8.dp), color = Muted, style = MaterialTheme.typography.labelSmall)
        }
    }
    if (naming) TextPrompt("Route name", "Name", vm.routeName, { naming = false }) { vm.routeName = it }
    if (more) Sheet({ more = false }) {
        Column(Modifier.padding(horizontal = 8.dp).navigationBarsPadding().padding(bottom = 12.dp)) {
            LinkRow("Rename route", vm.routeName, Icons.Edit) { more = false; naming = true }
            LinkRow("Import GPX", "Replaces the route on screen", Icons.Update) {
                more = false; import.launch(arrayOf("application/gpx+xml", "application/xml", "text/xml", "application/octet-stream"))
            }
            if (!area && vm.stops.isNotEmpty()) LinkRow("Export GPX", icon = Icons.Share) { more = false; export.launch("larpgps-route.gpx") }
            if (vm.stops.isNotEmpty()) LinkRow("Clear route", icon = Icons.Trash) { more = false; vm.updateStops(emptyList()); vm.routeError = null }
        }
    }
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

@Composable
private fun RowScope.Stat(label: String, value: String) {
    Column(Modifier.weight(1f)) {
        Text(label, color = Muted, style = MaterialTheme.typography.labelSmall)
        Text(value, style = MaterialTheme.typography.titleMedium.merge(Numeric))
    }
}
