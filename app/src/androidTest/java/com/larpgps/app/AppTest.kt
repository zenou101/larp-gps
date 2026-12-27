package com.larpgps.app

import androidx.room.Room
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.larpgps.app.core.GeoPoint
import com.larpgps.app.data.*
import com.larpgps.app.sim.AndroidMockSink
import com.larpgps.app.sim.SimService
import com.larpgps.app.sim.Status
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AppTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test fun activityLaunches() {
        ActivityScenario.launch(MainActivity::class.java).use { it.recreate() }
    }

    @Test fun favoritesAndHistoryPersist() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context, LarpDb::class.java).build()
        val dao = db.dao()
        dao.addFolder(Folder("Trips"))
        dao.save(Favorite(name = "A", lat = 1.0, lon = 2.0, folder = "Trips"))
        dao.add(HistoryEntry(name = "A", lat = 1.0, lon = 2.0, mode = "Fixed", startedAt = 1))
        dao.deleteFolder("Trips")
        assertEquals("", dao.allFavorites().single().folder)
        db.close()
    }

    @Test fun settingsAndBackupRoundTrip() {
        val settings = Settings(overlayX = 7, selection = Selection(GeoPoint(1.0, 2.0), "x"))
        assertEquals(settings, Settings.fromJson(settings.toJson()))
        val favorite = Favorite(name = "Home", lat = 1.5, lon = -2.5, notes = "n", createdAt = 5)
        assertEquals(listOf(favorite), Backup.parse(Backup.export(listOf(favorite))))
    }

    /** Needs Larp GPS selected as mock location app and location permission granted. */
    @Test fun serviceStartsAndStops() {
        assumeTrue(AndroidMockSink.isMockAuthorized(context) && AndroidMockSink.hasFineLocation(context))
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { assertNull(SimService.start(it, GeoPoint(35.0, 139.0), "Test")) }
            Thread.sleep(1500)
            assertEquals(Status.ACTIVE, context.larp.simulator.state.value.status)
            scenario.onActivity { context.larp.simulator.stop() }
            assertEquals(Status.IDLE, context.larp.simulator.state.value.status)
        }
    }
}
