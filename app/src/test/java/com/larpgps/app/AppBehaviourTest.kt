package com.larpgps.app

import android.Manifest
import android.app.AppOpsManager
import android.app.Application
import android.content.Intent
import android.location.LocationManager
import android.os.Looper
import android.os.Process
import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.Composable
import androidx.test.core.app.ApplicationProvider
import com.larpgps.app.core.GeoPoint
import com.larpgps.app.data.Selection
import com.larpgps.app.sim.*
import com.larpgps.app.ui.*
import kotlinx.coroutines.flow.first
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration

/** The real application minus the native map engine, which cannot load on a JVM. */
class TestApp : LarpApp() {
    override fun initMaps() = Unit
}

private val app: LarpApp get() = ApplicationProvider.getApplicationContext()

private fun authorise(mock: Boolean = true) {
    shadowOf(app as Application).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.POST_NOTIFICATIONS)
    shadowOf(app.getSystemService(AppOpsManager::class.java)).setMode(AppOpsManager.OPSTR_MOCK_LOCATION, Process.myUid(), app.packageName,
        if (mock) AppOpsManager.MODE_ALLOWED else AppOpsManager.MODE_ERRORED)
    shadowOf(app.getSystemService(LocationManager::class.java)).setLocationEnabled(true)
}

private fun idle(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28, 36], application = TestApp::class)
class ServiceTest {
    // Robolectric does not implement test providers, so positions are asserted on the engine that feeds them.
    private val at get() = app.simulator.state.value.fix!!.point

    @Test fun startIsRefusedWithoutMockAuthorisation() {
        authorise(mock = false)
        val problem = SimService.start(app, GeoPoint(1.0, 2.0), "x")
        assertTrue(problem!!.contains("mock location"))
        assertEquals(Status.IDLE, app.simulator.state.value.status)
    }

    @Test fun serviceMovesPublishesAndReleases() {
        authorise()
        assertNull(SimService.start(app, GeoPoint(10.0, 20.0), "Start"))
        val started = shadowOf(app as Application).nextStartedService
        assertEquals(SimService::class.java.name, started.component!!.className)
        val service = Robolectric.buildService(SimService::class.java, started).create().startCommand(0, 1)
        assertEquals(10.0, at.lat, 1e-9)

        app.simulator.setSpeed(100.0)
        app.simulator.moveTo(GeoPoint(11.0, 20.0), "North")
        idle(3000)
        assertTrue("service clock should move the position", at.lat > 10.001)

        service.get().onStartCommand(Intent(SimService.ACTION_PAUSE), 0, 2)
        assertEquals(Status.PAUSED, app.simulator.state.value.status)
        val held = app.simulator.state.value.fix!!.point
        idle(2000)
        assertEquals(held, app.simulator.state.value.fix!!.point)

        service.get().onStartCommand(Intent(SimService.ACTION_STOP), 0, 3)
        idle(500)
        assertEquals(Status.IDLE, app.simulator.state.value.status)
        assertTrue(shadowOf(service.get()).isStoppedBySelf)
        service.destroy()
    }

    @Test fun systemKillingTheServiceIsReportedAsAnError() {
        authorise()
        SimService.start(app, GeoPoint(10.0, 20.0), "Start")
        val service = Robolectric.buildService(SimService::class.java).create().startCommand(0, 1)
        service.destroy()
        assertEquals(Status.ERROR, app.simulator.state.value.status)
    }

    @Test fun historyRecordsOneEntryPerDestination() {
        authorise()
        app.settings.update { it.copy(historyEnabled = true) }
        SimService.start(app, GeoPoint(10.0, 20.0), "Recorded")
        idle(200)
        app.simulator.stop()
        repeat(20) { idle(100); Thread.sleep(20) }
        val entries = kotlinx.coroutines.runBlocking { app.dao.history().first() }
        assertEquals(listOf("Recorded"), entries.map { it.name })
    }
}

@RunWith(RobolectricTestRunner::class)
@org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], application = TestApp::class, qualifiers = "w384dp-h832dp-xxhdpi")
class ScreenTest {
    // DataStore is a process-wide singleton, so settings would otherwise carry over between tests.
    @Before fun reset() { app.settings.update { com.larpgps.app.data.Settings() } }
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val vm by lazy { ViewModelProvider(rule.activity)[MainViewModel::class.java] }
    // The activity's application, which is not always the instance ApplicationProvider returns after the first test.
    private val app: LarpApp get() = vm.larp

    private fun show(content: @Composable () -> Unit) {
        rule.setContent { LarpTheme(Look()) { content() } }
    }

    private fun await(text: String) = rule.waitUntil(5000) {
        shadowOf(Looper.getMainLooper()).idle()
        rule.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
    }

    @Test fun onboardingWalksToTheMap() {
        show { Onboarding(vm) }
        rule.onNodeWithText("Get started").tap()
        repeat(6) { rule.onNodeWithText("Continue").tap() }
        rule.onNodeWithText("Run test").assertExists()
        rule.onNodeWithText("Open map").tap()
        assertTrue(app.settings.value.onboarded)
    }

    @Test fun mapScreenShowsSelectionAndControls() {
        authorise()
        app.settings.update { it.copy(selection = Selection(GeoPoint(48.8584, 2.2945), "Eiffel Tower", "Paris, France")) }
        var requested: Boolean? = null
        show {
            val settings by vm.settings.collectAsStateWithLifecycle()
            val sim by vm.sim.collectAsStateWithLifecycle()
            MapScreen(vm, settings, sim, MapController(rule.activity), null, 80.dp, onStart = { requested = it }, onSetup = {})
        }
        rule.onNodeWithText("Eiffel Tower").assertExists()
        rule.onNodeWithText("Start simulation").tap()
        assertEquals(false, requested)
        rule.runOnIdle { vm.activate(false) }
        await("Stop simulation")
        rule.onNodeWithContentDescription("Pause").tap()
        rule.waitUntil(5000) { shadowOf(Looper.getMainLooper()).idle(); rule.onAllNodesWithContentDescription("Resume").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("Stop simulation").tap()
        await("Start simulation")
        rule.onNodeWithContentDescription("Map style").tap()
        await("Satellite")
    }

    @Test fun everySettingsPageOpens() {
        show { SettingsScreen(vm, 80.dp) }
        listOf("Privacy policy", "Network providers", "Permission diagnostics", "Battery guide", "Mock location setup",
            "Quick Settings tile", "Background service troubleshooting", "Device information", "Open-source licenses",
            "Map attribution", "Developer information").forEach {
            rule.onNodeWithText(it).performScrollTo().tap()
            rule.onNodeWithContentDescription("Back").tap()
        }
        rule.onNodeWithText("Reduced motion").performScrollTo().tap()
        assertTrue(app.settings.value.reducedMotion)
    }

    // Typing inside dialogs cannot be tested here: Compose never goes idle with a text field in a dialog under Robolectric.
    @Test fun savedLocationIsListedAndCanBeDeleted() {
        show { SavedScreen(vm, 80.dp) }
        rule.runOnIdle { vm.db { save(com.larpgps.app.data.Favorite(name = "Opera House", lat = -33.85, lon = 151.21)) } }
        await("Opera House")
        rule.onNodeWithContentDescription("Delete Opera House").tap()
        rule.onNodeWithText("Delete").tap()
        await("Nothing saved yet")
    }

    @Test fun routePlannerBuildsReversesAndSaves() {
        show { RoutesScreen(vm, 80.dp) {} }
        rule.runOnIdle { vm.chooseMode(com.larpgps.app.core.TravelMode.STRAIGHT); vm.addStop(GeoPoint(0.0, 0.0), "First"); vm.addStop(GeoPoint(0.0, 0.01), "Second") }
        await("1.11 km")
        rule.onNodeWithText("Reverse").performScrollTo()
        rule.onNodeWithText("Reverse").tap()
        assertEquals("Second", vm.stops.first().name)
        rule.runOnIdle { vm.saveRoute() }
        rule.waitUntil(5000) { shadowOf(Looper.getMainLooper()).idle(); kotlinx.coroutines.runBlocking { app.dao.routes().first().size == 1 } }
    }

    @Test fun searchAcceptsCoordinatesOffline() {
        vm.searchTarget = SearchTarget.SELECT
        show { SearchScreen(vm) }
        rule.runOnIdle { vm.search("35.6762, 139.6503") }
        rule.onNodeWithText("Use these coordinates").assertIsDisplayed().tap()
        assertEquals(GeoPoint(35.6762, 139.6503), app.settings.value.selection!!.point)
    }

    private fun map(settingsHook: () -> Unit = {}) {
        settingsHook()
        show {
            val settings by vm.settings.collectAsStateWithLifecycle()
            val sim by vm.sim.collectAsStateWithLifecycle()
            MapScreen(vm, settings, sim, MapController(rule.activity), null, 80.dp, onStart = { vm.activate(it) }, onSetup = {})
        }
    }

    @Test fun mapIsUnclutteredByDefault() {
        authorise()
        map { app.settings.update { it.copy(selection = Selection(GeoPoint(1.0, 2.0), "Place")) } }
        rule.runOnIdle { vm.activate(false) }
        await("Stop simulation")
        // Coordinates, speed, accuracy and the joystick stay out of sight until asked for.
        listOf("1.000000", "km/h", "accuracy", "Joystick", "Session timer").forEach {
            rule.onAllNodesWithText(it, substring = true).assertCountEquals(0)
        }
        rule.onAllNodesWithContentDescription("Hide joystick").assertCountEquals(0)
        rule.runOnIdle { vm.update { it.copy(joystickEnabled = true) } }
        rule.waitForIdle()
        rule.onNodeWithContentDescription("Hide joystick").performClick()
        rule.waitForIdle()
        assertFalse(app.settings.value.joystickEnabled)
        assertTrue("hiding the joystick must not stop the session", app.simulator.state.value.running)
        rule.runOnIdle { vm.stop() }
    }

    @Test fun detailsRevealCoordinatesAndControls() {
        app.settings.update { it.copy(selection = Selection(GeoPoint(48.8584, 2.2945), "Eiffel Tower")) }
        show {
            val settings by vm.settings.collectAsStateWithLifecycle()
            val sim by vm.sim.collectAsStateWithLifecycle()
            DetailsContent(vm, settings, sim, {}, {}, {})
        }
        rule.onNodeWithText("48.858400", substring = true).assertExists()
        rule.onNodeWithContentDescription("Copy coordinates").tap()
        val clipboard = app.getSystemService(android.content.ClipboardManager::class.java)
        assertTrue(clipboard.primaryClip!!.getItemAt(0).text.toString().startsWith("48.858400"))
        rule.onNodeWithText("Session timer").assertExists()
        rule.onNodeWithText("15 min").performScrollTo().tap()
        assertEquals(15, app.settings.value.timerMinutes)
    }

    @Test fun confirmationHoldsTheStartUntilAccepted() {
        authorise()
        app.settings.update { it.copy(confirmStart = true, selection = Selection(GeoPoint(1.0, 2.0), "x")) }
        rule.runOnIdle { vm.activate(false) }
        assertFalse(app.simulator.state.value.running)
        rule.runOnIdle { vm.confirm!!.invoke() }
        assertTrue(app.simulator.state.value.running)
        rule.runOnIdle { vm.resetGps() }
        assertEquals(Status.IDLE, app.simulator.state.value.status)
    }

    @Test fun undoRestoresThePreviousSelection() {
        rule.runOnIdle {
            vm.select(GeoPoint(1.0, 1.0), "First")
            vm.select(GeoPoint(2.0, 2.0), "Second")
            vm.undoSelection()
        }
        assertEquals("First", app.settings.value.selection!!.name)
    }

    @Test fun themePickerChangesTheTheme() {
        show {
            val settings by vm.settings.collectAsStateWithLifecycle()
            ThemePicker(vm, settings)
        }
        rule.onNodeWithText("Glacier").tap()
        assertEquals(com.larpgps.app.data.ThemeId.GLACIER, app.settings.value.theme)
    }

    @Test fun libraryHoldsPlacesRoutesAndHistory() {
        show { LibraryScreen(vm, 80.dp) {} }
        await("Nothing saved yet")
        rule.onNodeWithText("Routes").tap()
        await("No saved routes")
        rule.onNodeWithText("History").tap()
        await("Keep history")
    }

    @Test fun routeModesKeepAdvancedControlsInRoutes() {
        show { RoutesScreen(vm, 80.dp) {} }
        rule.onNodeWithText("Flight").performScrollTo().tap()
        assertEquals(com.larpgps.app.core.TravelMode.FLIGHT, vm.travelMode)
        assertEquals(800 / 3.6, vm.routeSpeed, 1e-9)
        rule.onNodeWithText("Area").performScrollTo().tap()
        rule.onNodeWithText("Radius").assertExists()
    }

    @Test fun historyScreenRenders() {
        show { HistoryScreen(vm, 80.dp) }
        rule.onNodeWithText("Keep history").assertExists()
    }
}

/** Invokes the click action directly; injected touches are unreliable after the first test in a Robolectric process. */
private fun SemanticsNodeInteraction.tap() = performSemanticsAction(SemanticsActions.OnClick)
