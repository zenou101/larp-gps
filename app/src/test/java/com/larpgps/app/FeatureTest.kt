package com.larpgps.app

import android.Manifest
import android.app.AppOpsManager
import android.app.Application
import android.app.NotificationManager
import android.database.sqlite.SQLiteDatabase
import android.location.LocationManager
import android.os.Looper
import android.os.Process
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.larpgps.app.core.*
import com.larpgps.app.data.*
import com.larpgps.app.sim.*
import com.larpgps.app.ui.themedStyle
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.util.Calendar
import kotlin.random.Random

private class Sink : LocationSink {
    var last: Fix? = null
    override fun open() = Unit
    override fun push(fix: Fix) { last = fix }
    override fun close() = Unit
}

class FeatureTest {
    private var clock = 0L
    private val sink = Sink()
    private val sim = Simulator(sink, { 0 }, { clock })

    private fun run(seconds: Int) = repeat(seconds) { clock += 1000; sim.tick(1.0) }

    @Test fun sessionTimerStopsTheSessionEvenWhilePaused() {
        sim.start(GeoPoint(1.0, 2.0), "x", timerMinutes = 1)
        run(30)
        sim.pause()
        assertEquals(30_000L, sim.remainingMs())
        run(29)
        assertTrue(sim.state.value.running)
        run(1)
        assertEquals(Status.IDLE, sim.state.value.status)
        assertTrue(sim.state.value.endedByTimer)
    }

    @Test fun everyWayOfEndingARouteReportsWhereItEnded() {
        var stoppedAt: GeoPoint? = null
        val sim = Simulator(sink, { 0 }, { clock }, onStopped = { stoppedAt = it })
        val path = RoutePath(listOf(GeoPoint(0.0, 0.0), GeoPoint(0.0, 1.0)))
        sim.startRoute(path, RouteEnd.STOP, "r", 50.0, timerMinutes = 1)
        repeat(60) { clock += 1000; sim.tick(1.0) }
        assertTrue(sim.state.value.endedByTimer)
        assertTrue(stoppedAt!!.lon > 0.01)
        // A paused route holds its paused position, and a fixed location stops at once.
        sim.startRoute(path, RouteEnd.LOOP, "r", 50.0)
        repeat(10) { sim.tick(1.0) }
        sim.pause()
        val paused = sim.state.value.fix!!.point
        assertTrue(sim.stopHere())
        assertEquals(paused, stoppedAt)
        assertEquals(Status.ACTIVE, sim.state.value.status)
        assertFalse(sim.stopHere())
        assertEquals(Status.IDLE, sim.state.value.status)
    }

    @Test fun timerCanBeAddedAndRemovedWhileRunning() {
        sim.start(GeoPoint(1.0, 2.0), "x")
        sim.setTimer(1)
        sim.setTimer(0)
        run(120)
        assertTrue(sim.state.value.running)
    }

    @Test fun areaMovementStaysInsideTheRadiusAndKeepsMoving() {
        val center = GeoPoint(51.5, -0.12)
        sim.start(center, "Area", 20.0, wander = Motion.Wander.start(center, 200.0, Random(1)))
        var travelled = 0.0
        var previous = center
        repeat(600) {
            run(1)
            val now = sim.state.value.fix!!.point
            assertTrue(Geo.distance(center, now) <= 201.0)
            travelled += Geo.distance(previous, now)
            previous = now
        }
        assertTrue("should keep wandering, moved $travelled m", travelled > 5000)
        assertEquals(Mode.AREA, sim.state.value.mode)
    }

    @Test fun flightClimbsCruisesAndDescends() {
        val line = Geo.greatCircle(listOf(GeoPoint(51.47, -0.45), GeoPoint(40.64, -73.78)))
        val path = RoutePath(line)
        sim.startRoute(path, RouteEnd.STOP, "LHR-JFK", 250.0, cruise = FLIGHT_CRUISE_M)
        assertEquals(0.0, sink.last!!.altitude, 1.0)
        // Great circle to New York leaves London heading north-west, not along a straight map line.
        assertTrue(sink.last!!.bearing in 280.0..295.0)
        repeat((path.length / 2 / 250).toInt()) { sim.tick(1.0) }
        assertEquals(FLIGHT_CRUISE_M, sink.last!!.altitude, 1.0)
        assertTrue("northern bulge", sink.last!!.point.lat > 50.0)
        repeat((path.length / 2 / 250).toInt() + 5) { sim.tick(1.0) }
        assertEquals(0.0, sink.last!!.altitude, 1.0)
        assertEquals(40.64, sink.last!!.point.lat, 1e-6)
    }

    @Test fun travelModesUseTheRightRoadNetwork() {
        assertEquals("routed-car", TravelMode.DRIVE.routing)
        assertEquals("routed-car", TravelMode.HIGHWAY.routing)
        assertEquals("routed-foot", TravelMode.WALK.routing)
        assertEquals("routed-bike", TravelMode.CYCLE.routing)
        assertNull(TravelMode.STRAIGHT.routing)
        assertNull(TravelMode.FLIGHT.routing)
    }

    @Test fun pastedGeoLinksParse() {
        assertEquals(GeoPoint(35.6762, 139.6503), CoordinateParser.parse("geo:35.6762,139.6503?z=12"))
    }

    @Test fun nextDailyOccurrenceIsTheSameTimeTomorrow() {
        fun at(day: Int, hour: Int) = Calendar.getInstance().apply { clear(); set(2027, 0, day, hour, 30) }.timeInMillis
        assertEquals(at(6, 8), Scheduler.nextDaily(at(5, 8), at(5, 9)))
        assertEquals(at(5, 18), Scheduler.nextDaily(at(1, 18), at(5, 9)))
    }

    @Test fun everyThemeHasReadableTextAndItsOwnAccent() {
        fun luminance(c: Int): Double {
            fun channel(v: Int) = (v / 255.0).let { if (it <= 0.04045) it / 12.92 else Math.pow((it + 0.055) / 1.055, 2.4) }
            return 0.2126 * channel(c shr 16 and 255) + 0.7152 * channel(c shr 8 and 255) + 0.0722 * channel(c and 255)
        }
        fun contrast(a: Int, b: Int) = (maxOf(luminance(a), luminance(b)) + 0.05) / (minOf(luminance(a), luminance(b)) + 0.05)
        val accents = ThemeId.entries.map { theme ->
            val p = Themes.palette(theme, 0xFFFFE066.toInt(), true)
            assertTrue("$theme ink", contrast(p.ink, p.surface) >= 7)
            assertTrue("$theme muted", contrast(p.muted, p.surface) >= 4.5)
            assertTrue("$theme button ${contrast(p.onAccent, p.accent)}", contrast(p.onAccent, p.accent) >= 3)
            p.accent
        }
        assertEquals(accents.size, accents.distinct().size)
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28, 36], application = TestApp::class)
class ScheduleAndDataTest {
    private val app: LarpApp get() = ApplicationProvider.getApplicationContext()

    private fun authorise() {
        shadowOf(app as Application).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.POST_NOTIFICATIONS)
        shadowOf(app.getSystemService(AppOpsManager::class.java)).setMode(AppOpsManager.OPSTR_MOCK_LOCATION, Process.myUid(), app.packageName, AppOpsManager.MODE_ALLOWED)
        shadowOf(app.getSystemService(LocationManager::class.java)).setLocationEnabled(true)
    }

    private suspend fun saveRoute(): Long {
        app.dao.save(SavedRoute(name = "Commute", waypoints = "0.0,0.0;0.0,0.01", roadPath = "0.0,0.0;0.001,0.005;0.0,0.01", speedMps = 10.0, mode = "DRIVE"))
        return app.dao.routes().first().first().id
    }

    @Test fun savedRoadRoutePlaysOfflineFromStoredGeometry() {
        authorise()
        val route = runBlocking { saveRoute(); app.dao.routes().first().first() }
        assertNull(SimService.startSaved(app, route))
        val state = app.simulator.state.value
        assertEquals(Mode.ROUTE, state.mode)
        assertTrue("follows the stored bend, not the straight line", state.routeLength > 1125)
    }

    @Test fun roadRouteWithoutGeometryIsNotSilentlyStraightened() {
        authorise()
        val problem = SimService.startSaved(app, SavedRoute(name = "x", waypoints = "0.0,0.0;0.0,0.01", roadPath = "", speedMps = 10.0, mode = "DRIVE"))
        assertTrue(problem!!.contains("road path"))
        assertFalse(app.simulator.state.value.running)
    }

    @Test fun dueScheduleStartsOrAsksForATap() = runBlocking {
        authorise()
        val routeId = saveRoute()
        val id = app.dao.save(Schedule(routeId = routeId, at = 1000))
        Scheduler.fire(app, id, 1000)
        val result = app.dao.schedule(id)!!
        assertFalse(result.enabled)
        val notifications = shadowOf(app.getSystemService(NotificationManager::class.java)).allNotifications
        if (android.os.Build.VERSION.SDK_INT >= 34) {
            assertTrue(result.lastResult.startsWith("Waiting for a tap"))
            assertFalse(app.simulator.state.value.running)
            assertEquals(1, notifications.size)
        } else {
            assertEquals("Started", result.lastResult)
            assertTrue(app.simulator.state.value.running)
        }
    }

    @Test fun scheduleThatCannotStartSaysWhy() = runBlocking {
        val id = app.dao.save(Schedule(routeId = saveRoute(), at = 1000, daily = true))
        Scheduler.fire(app, id, 1000)
        val result = app.dao.schedule(id)!!
        assertTrue(result.lastResult, result.lastResult.contains("permission"))
        assertTrue("daily schedules stay armed", result.enabled && result.at > 1000)
    }

    @Test fun missedSchedulesAreReportedAfterAReboot() = runBlocking {
        shadowOf(app as Application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val id = app.dao.save(Schedule(routeId = saveRoute(), at = 1000))
        Scheduler.restore(app, 5000)
        assertEquals("Missed: the phone was off or the app was stopped", app.dao.schedule(id)!!.lastResult)
        assertEquals(1, shadowOf(app.getSystemService(NotificationManager::class.java)).allNotifications.size)
    }

    @Test fun databaseFromVersion1KeepsItsData() = runBlocking {
        val file = app.getDatabasePath("old.db").apply { parentFile!!.mkdirs() }
        SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
            listOf(
                "CREATE TABLE `favorites` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `lat` REAL NOT NULL, `lon` REAL NOT NULL, `folder` TEXT NOT NULL, `icon` TEXT NOT NULL, `notes` TEXT NOT NULL, `createdAt` INTEGER NOT NULL)",
                "CREATE TABLE `folders` (`name` TEXT NOT NULL, PRIMARY KEY(`name`))",
                "CREATE TABLE `history` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `lat` REAL NOT NULL, `lon` REAL NOT NULL, `mode` TEXT NOT NULL, `startedAt` INTEGER NOT NULL, `durationMs` INTEGER NOT NULL)",
                "CREATE TABLE `routes` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `waypoints` TEXT NOT NULL, `roadPath` TEXT NOT NULL, `speedMps` REAL NOT NULL, `createdAt` INTEGER NOT NULL)",
                "CREATE TABLE `searches` (`label` TEXT NOT NULL, `region` TEXT NOT NULL, `lat` REAL NOT NULL, `lon` REAL NOT NULL, `at` INTEGER NOT NULL, PRIMARY KEY(`label`))",
                "INSERT INTO favorites VALUES (1,'Home',1.0,2.0,'','home','',5)",
                "INSERT INTO routes VALUES (1,'Road','0,0;0,1','0,0;0,1',5.0,1)",
                "INSERT INTO routes VALUES (2,'Line','0,0;0,1','',5.0,2)",
            ).forEach(db::execSQL)
            db.version = 1
        }
        val room = Room.databaseBuilder(app, LarpDb::class.java, "old.db").addMigrations(LarpDb.MIGRATION_1_2).build()
        val dao = room.dao()
        assertEquals("Home", dao.allFavorites().single().name)
        assertEquals(mapOf("Road" to "DRIVE", "Line" to "STRAIGHT"), dao.routes().first().associate { it.name to it.mode })
        assertTrue(dao.allSchedules().isEmpty())
        room.close()
    }

    @Test fun newSettingsSurviveARoundTripAndOldFilesStillLoad() {
        val s = Settings(theme = ThemeId.CRIMSON, joystickEnabled = true, timerMinutes = 45, camera = "1.0,2.0,3.0",
            travelMode = TravelMode.FLIGHT, confirmStart = true, compact = true)
        assertEquals(s, Settings.fromJson(s.toJson()))
        val old = Settings.fromJson("""{"onboarded":true,"speedMps":3.0}""")
        assertEquals(ThemeId.AMETHYST, old.theme)
        assertFalse(old.joystickEnabled)
        assertTrue(old.onboarded)
    }

    @Test fun themedMapStyleStaysValidJson() {
        ThemeId.entries.forEach { theme ->
            val json = themedStyle(app, Themes.palette(theme, 0xFF00FF00.toInt(), true))
            assertTrue(JSONObject(json).has("layers"))
            assertFalse("$theme left a placeholder", json.contains("@"+"0@"))
            if (theme == ThemeId.PEARL) assertFalse(json.contains("#08080C"))
        }
    }
}
