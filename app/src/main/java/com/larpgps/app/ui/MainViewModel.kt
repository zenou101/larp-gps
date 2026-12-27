package com.larpgps.app.ui

import android.app.Application
import android.net.Uri
import androidx.compose.runtime.*
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.larpgps.app.core.*
import com.larpgps.app.data.*
import com.larpgps.app.larp
import com.larpgps.app.net.NetException
import com.larpgps.app.net.Place
import com.larpgps.app.sim.Scheduler
import com.larpgps.app.sim.SimService
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import java.util.Locale

enum class Tab(val label: String) { MAP("Map"), ROUTES("Routes"), LIBRARY("Library"), SETTINGS("Settings") }

enum class SearchTarget { SELECT, ROUTE_STOP }

data class Stop(val point: GeoPoint, val name: String)

sealed interface CameraRequest {
    data class To(val point: GeoPoint, val zoom: Double? = null) : CameraRequest
    data class Fit(val points: List<GeoPoint>) : CameraRequest
}

class MainViewModel(app: Application) : AndroidViewModel(app) {
    val larp = app.larp
    private val dao = larp.dao
    val settings = larp.settings.flow
    val sim = larp.simulator.state
    fun update(change: (Settings) -> Settings) = larp.settings.update(change)

    private fun <T> kotlinx.coroutines.flow.Flow<List<T>>.hold() = this
        .catch { ErrorLog.add("Database", it); emit(emptyList()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val favorites = dao.favorites().hold()
    val folders = dao.folders().hold()
    val history = dao.history().hold()
    val routes = dao.routes().hold()
    val recent = dao.searches().hold()
    val schedules = dao.schedules().hold()
    var libraryTab by mutableStateOf(LibraryTab.PLACES)

    var tab by mutableStateOf(Tab.MAP)
    var follow by mutableStateOf(true)
    var message by mutableStateOf<String?>(null)
    var toast by mutableStateOf<String?>(null)
    var camera by mutableStateOf<CameraRequest?>(null)

    fun db(block: suspend LarpDao.() -> Unit) {
        viewModelScope.launch {
            try { dao.block() } catch (e: CancellationException) { throw e } catch (e: Exception) { ErrorLog.add("Database", e); toast = "That change could not be saved. Check free storage." }
        }
    }

    // Selection

    /** Page of the setup guide to show over the app, or null. Above 0 it is a single fix, not the whole guide. */
    var setupStep by mutableStateOf<Int?>(null)

    /** Step of the short tour on the map; 0 when it is not running. */
    var tour by mutableIntStateOf(0)

    fun checkForUpdates(manual: Boolean) {
        viewModelScope.launch {
            if (!manual) delay(3000) // Let the app finish opening first.
            larp.updater.check(manual)
        }
    }

    private var naming: Job? = null
    private val previous = ArrayDeque<Selection?>()

    /** Set after a tap on the map, so an accidental one can be taken back. */
    var undoOffered by mutableStateOf(false)
    val canUndo get() = undoDepth > 0
    private var undoDepth by mutableIntStateOf(0)

    fun select(point: GeoPoint, name: String? = null, region: String = "", fly: Boolean = false) {
        naming?.cancel()
        previous.addLast(settings.value.selection)
        if (previous.size > 20) previous.removeFirst()
        undoDepth = previous.size
        undoOffered = name == null
        update { it.copy(selection = Selection(point, name ?: "Dropped pin", region)) }
        if (fly) { follow = false; camera = CameraRequest.To(point, 14.0) }
        if (name == null) naming = viewModelScope.launch {
            delay(350)
            // Naming is a nicety: offline or rate-limited lookups keep the plain pin label.
            val place = runCatching { larp.net.reverse(point) }.getOrNull() ?: return@launch
            update { s -> if (s.selection?.point == point) s.copy(selection = Selection(point, place.name, place.region)) else s }
        }
    }

    fun undoSelection() {
        naming?.cancel()
        val last = previous.removeLastOrNull()
        undoDepth = previous.size
        undoOffered = false
        update { it.copy(selection = last) }
    }

    fun show(point: GeoPoint, name: String, region: String = "") {
        select(point, name, region, fly = true)
        tab = Tab.MAP
    }

    // Simulation

    /** An action waiting for the user to confirm it. */
    var confirm by mutableStateOf<(() -> Unit)?>(null)

    private fun confirmed(action: () -> Unit) {
        if (settings.value.confirmStart && !larp.simulator.state.value.running) confirm = action else action()
    }

    /** Starts at, jumps to, or moves towards the current selection. */
    fun activate(move: Boolean) {
        val selection = settings.value.selection ?: run { message = "Pick a location on the map or search for one first."; return }
        val context = getApplication<Application>()
        confirmed {
            if (larp.simulator.state.value.running) {
                if (move) larp.simulator.moveTo(selection.point, selection.name) else larp.simulator.teleport(selection.point, selection.name)
                message = null
            } else {
                message = SimService.start(context, selection.point, selection.name)
            }
            undoOffered = false
            follow = true
            if (message == null) camera = CameraRequest.To(larp.simulator.state.value.fix?.point ?: selection.point)
        }
    }

    fun activate(point: GeoPoint, name: String) { show(point, name); activate(false) }

    fun pauseOrResume() = with(larp.simulator) { if (state.value.status == com.larpgps.app.sim.Status.PAUSED) resume() else pause() }
    fun stop() {
        if (larp.simulator.stopHere()) toast = "Stopped here. Stop again for your real GPS."
        message = null
        undoOffered = false
    }

    /** One tap back to the real GPS: ends the session and removes every mock provider. */
    fun resetGps() {
        larp.simulator.stop()
        message = null
        larp.notice.value = null
        follow = true
        toast = "Normal GPS restored"
    }

    fun setTimer(minutes: Int) {
        update { it.copy(timerMinutes = minutes) }
        larp.simulator.setTimer(minutes)
    }

    fun setSpeed(mps: Double) {
        larp.simulator.setSpeed(mps)
        update { it.copy(speedMps = larp.simulator.state.value.speedMps) }
    }

    private fun readable(e: Exception): String =
        (e as? NetException)?.message ?: "Something went wrong. Try again.".also { ErrorLog.add("Network", e) }

    // Search

    var searchTarget by mutableStateOf<SearchTarget?>(null)
    var query by mutableStateOf("")
    var results by mutableStateOf<List<Place>>(emptyList())
    var searching by mutableStateOf(false)
    var searchError by mutableStateOf<String?>(null)
    var searched by mutableStateOf(false)
    private var searchJob: Job? = null

    fun search(text: String, immediate: Boolean = false) {
        query = text
        searchJob?.cancel()
        results = emptyList(); searchError = null; searched = false; searching = false
        if (text.trim().length < 3 || CoordinateParser.parse(text) != null) return
        searchJob = viewModelScope.launch {
            if (!immediate) delay(600)
            searching = true
            try {
                results = larp.net.search(text.trim(), settings.value.selection?.point)
                searched = true
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                searchError = readable(e)
            }
            searching = false
        }
    }

    fun choose(point: GeoPoint, name: String, region: String, remember: Boolean) {
        if (remember) db { remember(RecentSearch(name, region, point.lat, point.lon)) }
        when (searchTarget) {
            SearchTarget.ROUTE_STOP -> addStop(point, name)
            else -> show(point, name, region)
        }
        searchTarget = null
        search("")
    }

    // Route planner

    var travelMode by mutableStateOf(settings.value.travelMode)
    var routeSpeed by mutableDoubleStateOf(defaultSpeed(settings.value.travelMode))
    var customRoads by mutableStateOf(false)
    var stops by mutableStateOf<List<Stop>>(emptyList())
    var roadPath by mutableStateOf<List<GeoPoint>>(emptyList())
    var routing by mutableStateOf(false)
    var routeError by mutableStateOf<String?>(null)
    var routeName by mutableStateOf("My route")
    private var routeJob: Job? = null

    private fun defaultSpeed(mode: TravelMode) = mode.kmh?.let { it / 3.6 } ?: settings.value.speedMps

    private val network: String? get() = travelMode.routing ?: "routed-car".takeIf { travelMode == TravelMode.CUSTOM && customRoads }
    val needsRoads get() = network != null
    val roadActive get() = needsRoads && roadPath.size >= 2
    // Derived once per change: a long track must not be measured again on every location update.
    val routeLine: List<GeoPoint> by derivedStateOf { when {
        travelMode == TravelMode.AREA -> emptyList()
        roadActive -> roadPath
        travelMode == TravelMode.FLIGHT -> Geo.greatCircle(stops.map { it.point })
        else -> stops.map { it.point }
    } }
    val routeLength: Double by derivedStateOf { routeLine.zipWithNext().sumOf { (a, b) -> Geo.distance(a, b) } }
    private val hasLine by derivedStateOf { routeLine.any { it != routeLine.first() } }
    val areaCenter: GeoPoint? get() = stops.lastOrNull()?.point ?: settings.value.selection?.point
    val areaName: String get() = stops.lastOrNull()?.name ?: settings.value.selection?.name ?: ""
    val canStartRoute get() = if (travelMode == TravelMode.AREA) areaCenter != null
        else !routing && hasLine && (!needsRoads || roadActive)

    fun chooseMode(mode: TravelMode) {
        if (mode == travelMode) return
        val before = network
        travelMode = mode
        routeSpeed = defaultSpeed(mode)
        routeError = null
        update { it.copy(travelMode = mode) }
        if (network != before) { routeJob?.cancel(); routing = false; roadPath = emptyList(); requestRoad() }
    }

    fun changeRouteSpeed(mps: Double) {
        routeSpeed = mps.coerceIn(MIN_SPEED_MPS, MAX_SPEED_MPS)
        val s = larp.simulator.state.value
        if (s.running && (s.mode == com.larpgps.app.sim.Mode.ROUTE || s.mode == com.larpgps.app.sim.Mode.AREA)) larp.simulator.setSpeed(routeSpeed)
    }

    fun addStop(point: GeoPoint, name: String) = updateStops(stops + Stop(point, name))

    fun updateStops(value: List<Stop>) {
        stops = value.take(Gpx.MAX_POINTS)
        roadPath = emptyList()
        requestRoad()
    }

    fun setRoads(enabled: Boolean) {
        customRoads = enabled
        routeJob?.cancel(); routing = false; roadPath = emptyList(); routeError = null
        requestRoad()
    }

    /** Fetches road geometry. A path already held is kept if the request fails. */
    fun requestRoad() {
        routeJob?.cancel()
        routing = false
        routeError = null
        val road = network ?: return
        if (stops.size < 2) return
        if (stops.size > 25) { routeError = "Road routing supports up to 25 points."; return }
        routeJob = viewModelScope.launch {
            delay(500)
            routing = true
            try {
                roadPath = larp.net.route(stops.map { it.point }, road)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (roadPath.isEmpty()) routeError = readable(e)
            }
            routing = false
        }
    }

    fun preview() {
        follow = false
        val center = areaCenter
        camera = if (travelMode == TravelMode.AREA && center != null) {
            val r = settings.value.areaRadius.toDouble()
            CameraRequest.Fit(listOf(0.0, 90.0, 180.0, 270.0).map { Geo.destination(center, it, r) })
        } else CameraRequest.Fit(routeLine)
        tab = Tab.MAP
    }

    fun startRoute() {
        if (!canStartRoute) { routeError = "Add a start and a destination."; return }
        val context = getApplication<Application>()
        confirmed {
            val mode = travelMode
            val center = areaCenter
            routeError = if (mode == TravelMode.AREA) {
                if (center == null) "Choose a centre point first." else SimService.startArea(context, center, settings.value.areaRadius.toDouble(), routeName, routeSpeed)
            } else {
                SimService.startRoute(context, RoutePath(routeLine), routeName, routeSpeed, if (mode == TravelMode.FLIGHT) FLIGHT_CRUISE_M else 0.0)
            }
            if (routeError == null) { follow = true; larp.simulator.state.value.fix?.let { camera = CameraRequest.To(it.point, 15.0) } }
        }
    }

    /** A saved route played straight from the Library. */
    fun play(route: SavedRoute) {
        confirmed {
            message = SimService.startSaved(getApplication(), route)
            if (message == null) { follow = true; tab = Tab.MAP; larp.simulator.state.value.fix?.let { camera = CameraRequest.To(it.point, 15.0) } }
        }
    }

    private fun current(): SavedRoute {
        val area = travelMode == TravelMode.AREA
        val points = if (area) listOfNotNull(areaCenter) else stops.map { it.point }
        return SavedRoute(name = routeName, waypoints = points.encode(), roadPath = if (roadActive) roadPath.encode() else "",
            speedMps = routeSpeed, mode = travelMode.name, radius = if (area) settings.value.areaRadius.toDouble() else 0.0)
    }

    fun saveRoute() {
        if (!canStartRoute) { routeError = "Add a start and a destination before saving."; return }
        val route = current()
        db { save(route); toast = "Route saved to Library" }
    }

    fun load(route: SavedRoute) {
        routeJob?.cancel()
        val points = route.waypoints.decodePoints()
        travelMode = TravelMode.entries.firstOrNull { it.name == route.mode } ?: TravelMode.STRAIGHT
        stops = points.mapIndexed { i, p -> Stop(p, "Point ${i + 1}") }
        roadPath = route.roadPath.decodePoints()
        customRoads = travelMode == TravelMode.CUSTOM && roadPath.size >= 2
        routeName = route.name; routing = false; routeError = null
        routeSpeed = route.speedMps
        if (route.radius > 0) update { it.copy(areaRadius = route.radius.toFloat()) }
        update { it.copy(travelMode = travelMode) }
        if (needsRoads && !roadActive) requestRoad()
    }

    fun reverseRoute() {
        stops = stops.reversed()
        // The reversed geometry works offline; a fresh route replaces it when online (one-way streets).
        roadPath = roadPath.reversed()
        requestRoad()
    }

    // Schedules

    fun schedule(at: Long, daily: Boolean) {
        val context = getApplication<Application>()
        if (!daily && at <= System.currentTimeMillis()) { toast = "Pick a time in the future"; return }
        val first = if (daily && at <= System.currentTimeMillis()) Scheduler.nextDaily(at, System.currentTimeMillis()) else at
        val route = current()
        db {
            // Reuse an identical saved route rather than piling up copies.
            val same = routes().first().firstOrNull { it.copy(id = 0, createdAt = route.createdAt) == route }
            val routeId = same?.id ?: save(route)
            val draft = Schedule(routeId = routeId, at = first, daily = daily)
            val id = save(draft)
            Scheduler.arm(context, draft.copy(id = id))
            toast = "Scheduled"
        }
    }

    fun setScheduleEnabled(schedule: Schedule, enabled: Boolean) {
        val now = System.currentTimeMillis()
        if (enabled && !schedule.daily && schedule.at <= now) { toast = "That time has passed. Create a new schedule."; return }
        val changed = schedule.copy(enabled = enabled, at = if (enabled && schedule.daily && schedule.at <= now) Scheduler.nextDaily(schedule.at, now) else schedule.at)
        db { save(changed); Scheduler.arm(getApplication(), changed) }
    }

    fun deleteSchedule(schedule: Schedule) {
        Scheduler.cancel(getApplication(), schedule.id)
        db { delete(schedule) }
    }

    fun deleteRoute(route: SavedRoute) {
        val context = getApplication<Application>()
        db {
            allSchedules().filter { it.routeId == route.id }.forEach { Scheduler.cancel(context, it.id); delete(it) }
            delete(route)
        }
    }

    // Files

    private fun <T> io(failure: String, block: () -> T, done: suspend (T) -> Unit) {
        viewModelScope.launch {
            try {
                done(withContext(Dispatchers.IO) { block() })
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ErrorLog.add("Files", e, failure)
                // Our own checks explain themselves; anything else gets plain advice.
                toast = if (e is IllegalArgumentException && e.message != null) "$failure. ${e.message}." else "$failure. The file could not be read or written."
            }
        }
    }

    private val resolver get() = getApplication<Application>().contentResolver

    private fun write(uri: Uri, text: String) =
        checkNotNull(resolver.openOutputStream(uri, "wt")) { "Cannot open file" }.use { it.write(text.toByteArray()) }

    fun exportGpx(uri: Uri) {
        val name = routeName
        val points = stops.map { it.point }
        val line = routeLine
        io("Export failed", { write(uri, Gpx.write(name, points, line)) }) { toast = "GPX exported" }
    }

    fun importGpx(uri: Uri) = io("Import failed", {
        checkNotNull(resolver.openInputStream(uri)) { "Cannot open file" }.use { Gpx.parse(it) }
    }) { track ->
        routeJob?.cancel()
        routeName = track.name
        // A recorded track already has its own shape, so play it as drawn.
        travelMode = TravelMode.STRAIGHT; routeSpeed = settings.value.speedMps
        roadPath = emptyList(); routing = false; routeError = null
        stops = track.points.mapIndexed { i, p -> Stop(p, "Point ${i + 1}") }
        camera = CameraRequest.Fit(track.points)
        toast = String.format(Locale.US, "Imported %d points", track.points.size)
    }

    fun exportDiagnostics(uri: Uri, text: String) = io("Export failed", { write(uri, text) }) { toast = "Report saved" }

    fun exportFavorites(uri: Uri) {
        db {
            val text = Backup.export(allFavorites())
            io("Export failed", { write(uri, text) }) { toast = "Saved locations exported" }
        }
    }

    fun importFavorites(uri: Uri) = io("Import failed", {
        val bytes = checkNotNull(resolver.openInputStream(uri)) { "Cannot open file" }.use { input ->
            val out = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                require(out.size() + n <= 4 * 1024 * 1024) { "File is too large" }
                out.write(buffer, 0, n)
            }
            out.toByteArray()
        }
        Backup.parse(String(bytes))
    }) { imported ->
        val known = dao.allFavorites().map { Triple(it.name, it.lat, it.lon) }.toSet()
        val fresh = imported.filter { Triple(it.name, it.lat, it.lon) !in known }
        fresh.forEach { dao.save(it); if (it.folder.isNotBlank()) dao.addFolder(Folder(it.folder)) }
        toast = "Imported ${fresh.size} locations"
    }

    fun clearAllData() {
        larp.simulator.stop()
        message = null
        val context = getApplication<Application>()
        db {
            allSchedules().forEach { Scheduler.cancel(context, it.id) }
            clearSchedules(); clearFavorites(); clearFolders(); clearHistory(); clearRoutes(); clearSearches()
        }
        previous.clear(); undoDepth = 0
        updateStops(emptyList())
        update { it.copy(selection = null, camera = "") }
        toast = "Local data cleared"
    }
}
