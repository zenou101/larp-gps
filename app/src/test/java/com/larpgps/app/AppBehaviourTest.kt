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

/** Robolectric allows mock locations unless told otherwise; a real phone does not. */
private fun forbidMock() = shadowOf(app.getSystemService(AppOpsManager::class.java))
    .setMode(AppOpsManager.OPSTR_MOCK_LOCATION, Process.myUid(), app.packageName, AppOpsManager.MODE_ERRORED)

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

        // The first stop ends the journey on the spot; the second gives the real GPS back.
        service.get().onStartCommand(Intent(SimService.ACTION_STOP), 0, 3)
        idle(2000)
        assertTrue(app.simulator.state.value.running && SimService.alive)
        assertEquals(held, app.simulator.state.value.fix!!.point)
        assertEquals(held, app.settings.value.selection!!.point)
        service.get().onStartCommand(Intent(SimService.ACTION_STOP), 0, 4)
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

    @Test fun aQuickStopAndStartKeepsTheClockRunning() {
        authorise()
        SimService.start(app, GeoPoint(10.0, 20.0), "First")
        val service = Robolectric.buildService(SimService::class.java, shadowOf(app as Application).nextStartedService).create().startCommand(0, 1)
        app.simulator.stop()
        idle(200)
        assertFalse(SimService.alive)
        // Android may hand the next start to the same instance.
        assertNull(SimService.start(app, GeoPoint(10.0, 20.0), "Second"))
        service.get().onStartCommand(Intent(), 0, 2)
        app.simulator.setSpeed(100.0)
        app.simulator.moveTo(GeoPoint(11.0, 20.0), "North")
        idle(3000)
        assertTrue(SimService.alive)
        assertTrue("clock should run for the second session", at.lat > 10.001)
        assertEquals(Status.ACTIVE, app.simulator.state.value.status)
        app.simulator.stop(); idle(200)
        service.destroy()
        assertEquals(Status.IDLE, app.simulator.state.value.status)
    }

    @Test fun timerEndingIsAnnounced() {
        authorise()
        app.settings.update { it.copy(timerMinutes = 1) }
        SimService.start(app, GeoPoint(10.0, 20.0), "Timed")
        val service = Robolectric.buildService(SimService::class.java, shadowOf(app as Application).nextStartedService).create().startCommand(0, 1)
        idle(62_000)
        app.settings.update { it.copy(timerMinutes = 0) }
        assertFalse(app.simulator.state.value.running)
        val shown = shadowOf(app.getSystemService(android.app.NotificationManager::class.java)).allNotifications
        assertTrue(shown.any { it.extras.getString("android.title") == "Session timer finished" })
        service.destroy()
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

    @Test fun setupCanBePostponedAndNeverClaimsSuccess() {
        forbidMock()
        show { Onboarding(vm) }
        rule.onNodeWithText("Get started").tap()
        rule.onNodeWithText("Your phone").assertExists()
        rule.onNodeWithText("Continue").tap()
        rule.onNodeWithText("Open Settings").assertExists()
        repeat(3) { rule.onNodeWithText("Do this later").tap() }
        rule.onNodeWithText("Continue").tap()
        // Nothing has been allowed, so the check must fail and the last page must not say it is ready.
        rule.onNodeWithText("Run check").tap()
        await("Try again")
        rule.onAllNodesWithText("Everything works").assertCountEquals(0)
        rule.onNodeWithText("Not tested yet").assertExists()
        rule.onNodeWithText("Continue anyway").tap()
        rule.onAllNodesWithText("Ready to go").assertCountEquals(0)
        rule.onNodeWithText("Setup saved").assertExists()
        rule.onNodeWithText("Start exploring").tap()
        assertTrue(app.settings.value.onboarded)
    }

    @Test fun setupPagesNoticeWhatIsAlreadyDone() {
        authorise()
        android.provider.Settings.Global.putInt(rule.activity.contentResolver, android.provider.Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, 1)
        show { Onboarding(vm) }
        rule.onNodeWithText("Get started").tap()
        rule.onNodeWithText("Continue").tap()
        rule.onNodeWithText("Developer options are on").assertExists()
        rule.onNodeWithText("Continue").tap()
        rule.onNodeWithText("Larp GPS is chosen").assertExists()
        rule.onNodeWithText("Continue").tap()
        rule.onNodeWithText("Two permissions").assertExists()
        rule.onNodeWithText("Continue").assertExists()
        rule.onAllNodesWithText("Do this later").assertCountEquals(0)
    }

    @Test fun aRevokedPermissionOpensOnlyItsOwnSetupPage() {
        forbidMock()
        app.settings.update { it.copy(onboarded = true) }
        rule.runOnIdle { vm.setupStep = SimService.issue(app)!!.step }
        show { Onboarding(vm) }
        rule.onNodeWithText("Choose Larp GPS").assertExists()
        rule.onAllNodesWithText("Skip setup").assertCountEquals(0)
        rule.onNodeWithText("Close").tap()
        assertNull(vm.setupStep)
        assertTrue(app.settings.value.onboarded)
    }

    @Test fun tourFollowsRealActions() {
        authorise()
        map()
        rule.runOnIdle { vm.tour = 1 }
        rule.onNodeWithText("Choose a place").assertExists()
        rule.runOnIdle { vm.select(GeoPoint(5.0, 6.0), "There") }
        await("Press Start simulation. Other apps will now see that place.")
        rule.runOnIdle { vm.activate(false) }
        await("Go back to normal")
        rule.runOnIdle { vm.stop() }
        rule.waitUntil(5000) { shadowOf(Looper.getMainLooper()).idle(); vm.tour == 0 }
    }

    @Test fun updateCardWaitsForTheSimulationAndCanBeDismissed() {
        authorise()
        val found = com.larpgps.app.net.UpdateInfo(tag = "v99.0.0", url = "https://github.com/zenou101/larp-gps/releases/tag/v99.0.0",
            notes = "## Better\n- Faster", checkedAt = 1)
        map { app.settings.update { it.copy(updates = found, selection = Selection(GeoPoint(1.0, 2.0), "Place")) } }
        // The banner about setup comes first when something is missing; here nothing is.
        rule.runOnIdle { vm.activate(false) }
        await("Stop simulation")
        rule.onAllNodesWithText("Update available").assertCountEquals(0)
        rule.runOnIdle { vm.stop() }
        await("Update available")
        rule.onNodeWithText("What's new").tap()
        rule.onNodeWithText("Faster", substring = true).assertExists()
        rule.onNodeWithText("View update").tap()
        val opened = generateSequence { shadowOf(app as Application).nextStartedActivity }.first { it.action == Intent.ACTION_VIEW }
        assertEquals(found.url, opened.dataString)
        rule.onAllNodesWithText("Update available").assertCountEquals(0)
        assertEquals("still offered in Settings", "Update available.", app.settings.value.updates.status(BuildConfig.VERSION_NAME))
    }

    @Test fun diagnosticsReportNamesNoPlace() {
        forbidMock()
        app.settings.update { it.copy(selection = Selection(GeoPoint(48.8584, 2.2945), "Eiffel Tower")) }
        com.larpgps.app.data.ErrorLog.add("Test", IllegalStateException("failed at 48.858400, 2.294500 via https://example.com/?q=secret"))
        val report = Device.report(app)
        listOf("48.858", "2.2945", "Eiffel", "example.com", "secret").forEach { assertFalse(it, report.contains(it)) }
        assertTrue(report.contains(BuildConfig.VERSION_NAME) && report.contains("[FAIL] Mock location app"))
        // An idle service is reported as idle, not as working.
        assertTrue(report.contains("[INFO] Background service"))
        com.larpgps.app.data.ErrorLog.clear()
    }

    @Test fun screensRenderInEveryTheme() {
        val theme = androidx.compose.runtime.mutableStateOf(com.larpgps.app.data.ThemeId.AMETHYST)
        val lite = androidx.compose.runtime.mutableStateOf(false)
        rule.setContent {
            LarpTheme(com.larpgps.app.data.Settings(theme = theme.value).look(lite.value)) { SettingsScreen(vm, 80.dp) }
        }
        com.larpgps.app.data.ThemeId.entries.forEach { t ->
            rule.runOnIdle { theme.value = t; lite.value = !lite.value }
            rule.onNodeWithText("Appearance").assertExists()
        }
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
        fun visit(vararg path: String) {
            path.forEach { rule.onNodeWithText(it).performScrollTo().tap() }
            path.forEach { _ -> rule.onNodeWithContentDescription("Back").tap() }
        }
        listOf("Appearance", "Map", "Simulation", "Joystick", "Diagnostics", "Updates").forEach { visit(it) }
        listOf("Privacy policy", "Network providers").forEach { visit("Privacy and data", it) }
        listOf("Mock location setup", "Battery guide", "Quick Settings tile", "Troubleshooting").forEach { visit("Setup and help", it) }
        listOf("Open-source licenses", "Map attribution", "Developer information").forEach { visit("About", it) }
        rule.onNodeWithText("Appearance").tap()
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

    @Test fun stoppingARouteStaysWhereItStopped() {
        authorise()
        val start = GeoPoint(0.0, 0.0)
        map { app.settings.update { it.copy(selection = Selection(start, "Start")) } }
        rule.runOnIdle {
            vm.chooseMode(com.larpgps.app.core.TravelMode.STRAIGHT)
            vm.addStop(start, "A"); vm.addStop(GeoPoint(0.0, 1.0), "B")
            vm.changeRouteSpeed(100.0)
            vm.startRoute()
            repeat(20) { app.simulator.tick(1.0) }
        }
        val here = app.simulator.state.value.fix!!.point
        assertTrue(here.lon > 0.001)
        await("Stop here")
        rule.onNodeWithText("Stop here").tap()
        await("Stop simulation")
        rule.runOnIdle { repeat(5) { app.simulator.tick(1.0) } }
        assertEquals(here, app.simulator.state.value.fix!!.point)
        assertEquals("the pin follows", here, app.settings.value.selection!!.point)
        rule.onNodeWithText("Stop simulation").tap()
        await("Start simulation")
        rule.runOnIdle { vm.activate(false) }
        assertEquals("starting again continues from there", here, app.simulator.state.value.fix!!.point)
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
