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
        fun entries() = kotlinx.coroutines.runBlocking { app.dao.history().first() }
        SimService.start(app, GeoPoint(10.0, 20.0), "Recorded")
        // Saved on a background thread, so give it real time before the session ends.
        val deadline = System.nanoTime() + 10_000_000_000
        while (entries().isEmpty() && System.nanoTime() < deadline) { idle(100); Thread.sleep(20) }
        app.simulator.stop()
        repeat(20) { idle(100); Thread.sleep(20) }
        val entries = entries()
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
        await("Now try a route")
        rule.onNodeWithText("Plan a route").tap()
        assertEquals(0, vm.tour)
        assertEquals(Tab.ROUTES, vm.tab)
    }

    @Test fun tutorialCanBeSkippedAndNoticesAnEarlyStart() {
        authorise()
        map { app.settings.update { it.copy(selection = Selection(GeoPoint(1.0, 2.0), "Place")) } }
        rule.runOnIdle { vm.tour = 1 }
        rule.onNodeWithText("Choose a place").assertExists()
        rule.runOnIdle { vm.activate(false) }
        await("Go back to normal")
        rule.onNodeWithText("Skip tutorial").tap()
        assertEquals(0, vm.tour)
        rule.runOnIdle { vm.stop() }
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
        listOf("Third-party acknowledgements", "Privacy policy", "Map attribution", "Developer information").forEach { visit("About", it) }
        OpenSource.TEXTS.keys.forEach { visit("About", "Software licences", it) }
        rule.onNodeWithText("Appearance").tap()
        rule.onNodeWithText("Reduced motion").performScrollTo().tap()
        assertTrue(app.settings.value.reducedMotion)
    }

    @Test fun openSourceLinksLeadToTheProject() {
        show { SettingsScreen(vm, 80.dp) }
        rule.onNodeWithText("About").performScrollTo().tap()
        for ((row, url) in listOf("View source code" to OpenSource.SOURCE, "Report an issue" to OpenSource.BUG, "Suggest a feature" to OpenSource.IDEA, "Contribute on GitHub" to OpenSource.CONTRIBUTE)) {
            rule.onNodeWithText(row).performScrollTo().tap()
            assertEquals(url, shadowOf(app).nextStartedActivity.dataString)
        }
    }

    @Test fun theAppContainsTheProjectLicence() {
        fun words(text: String) = text.split(Regex("\\s+")).filter { it.isNotEmpty() }
        val inside = app.assets.open("licenses/larp-gps.txt").bufferedReader().use { it.readText() }
        assertEquals(words(java.io.File("../LICENSE").readText()), words(inside))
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
        rule.onNodeWithContentDescription("Swap start and destination").tap()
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

    @Test fun satellitePhotosGiveWayToStreetsUpClose() {
        val settings = app.settings.value.copy(mapStyle = com.larpgps.app.data.MapStyle.SATELLITE)
        val style = org.json.JSONObject(satelliteStyle(app, settings))
        val layers = style.getJSONArray("layers").let { l -> List(l.length()) { l.getJSONObject(it) } }
        assertEquals("the photos lie on top", "sat", layers.last().getString("id"))
        assertEquals(SATELLITE_FADE_TO, layers.last().getDouble("maxzoom"), 0.0)
        val streets = layers.dropLast(1).filter { it.getString("type") != "background" }
        assertTrue(streets.size > 10)
        assertTrue("no street data is requested under the photos", streets.all { it.getDouble("minzoom") >= SATELLITE_FADE_FROM })
        assertTrue(attributionFor(settings).contains("OpenStreetMap"))
        java.io.File(System.getProperty("java.io.tmpdir"), "larp-satellite.json").writeText(style.toString())
        // A provider chosen by the user is shown as it is, at every zoom.
        val own = org.json.JSONObject(satelliteStyle(app, settings.copy(satelliteUrl = "https://example.com/{z}/{x}/{y}.jpg")))
        assertEquals(2, own.getJSONArray("layers").length())
        assertEquals(19, own.getJSONObject("sources").getJSONObject("sat").getInt("maxzoom"))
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

    @Test fun routesScreenShowsOnlyWhatIsNeeded() {
        show { RoutesScreen(vm, 80.dp) {} }
        // Before a route exists: one clear way in, and no zeros, dead buttons or empty panels.
        rule.onNodeWithText("Choose starting location").assertExists()
        listOf("Distance", "0 m", "0s", "Start route", "Speed", "Schedules", "Use map pin", "Route options", "Flight").forEach {
            rule.onAllNodesWithText(it, substring = true).assertCountEquals(0)
        }
        rule.runOnIdle { vm.chooseMode(com.larpgps.app.core.TravelMode.STRAIGHT); vm.addStop(GeoPoint(0.0, 0.0), "First"); vm.addStop(GeoPoint(0.0, 0.01), "Second") }
        await("Start route")
        // Advanced controls stay folded away until asked for.
        rule.onAllNodesWithText("At the destination").assertCountEquals(0)
        rule.onNodeWithText("Route options").performScrollTo().tap()
        listOf("At the destination", "Go back and forth", "Reverse", "Save to Library", "Schedule", "Export as GPX", "Import a GPX file").forEach { await(it) }
        rule.onNodeWithText("More").performScrollTo().tap()
        rule.onNodeWithText("Flight").performScrollTo().tap()
        assertEquals(com.larpgps.app.core.TravelMode.FLIGHT, vm.travelMode)
        assertEquals(800 / 3.6, vm.routeSpeed, 1e-9)
    }

    @Test fun routeCanBeClearedFromTheRoutesScreenAndBroughtBack() {
        show { RoutesScreen(vm, 80.dp) {} }
        rule.runOnIdle {
            vm.chooseMode(com.larpgps.app.core.TravelMode.STRAIGHT)
            vm.addStop(GeoPoint(0.0, 0.0), "First"); vm.addStop(GeoPoint(0.0, 0.01), "Second"); vm.routeName = "Trip"
        }
        // Visible without opening the options.
        await("Clear route")
        rule.onAllNodesWithText("At the destination").assertCountEquals(0)
        rule.onNodeWithText("Clear route").performScrollTo().tap()
        await("Choose starting location")
        assertFalse(vm.hasRoute)
        rule.onNodeWithText("Undo clear route").tap()
        await("Start route")
        assertEquals(listOf("First", "Second"), vm.stops.map { it.name }); assertEquals("Trip", vm.routeName)
        rule.runOnIdle { vm.clearRoute() }
        assertNull("wiping data offers no undo", vm.restoreRoute)
    }

    @Test fun mapOffersClearRouteOnlyOnceTheJourneyHasEnded() {
        authorise()
        map()
        rule.runOnIdle {
            vm.chooseMode(com.larpgps.app.core.TravelMode.STRAIGHT)
            vm.addStop(GeoPoint(0.0, 0.0), "A"); vm.addStop(GeoPoint(0.0, 0.001), "B")
            vm.changeRouteSpeed(20.0)
            vm.startRoute()
        }
        await("Stop here")
        rule.onAllNodesWithText("Clear route").assertCountEquals(0)
        rule.runOnIdle { repeat(20) { app.simulator.tick(1.0) } }
        await("Clear route")
        val here = app.simulator.state.value.fix!!.point
        rule.onNodeWithText("Clear route").tap()
        assertFalse(vm.hasRoute)
        assertTrue("clearing the route does not end the simulation", app.simulator.state.value.running)
        assertEquals(here, app.simulator.state.value.fix!!.point)
        await("Undo clear route")
        rule.runOnIdle { vm.resetGps() }
    }

    private fun plan() = show {
        val settings by vm.settings.collectAsStateWithLifecycle()
        if (vm.plan != null) PlanScreen(vm, settings, MapController(rule.activity), null, onStart = { vm.startRoute() }, onLocate = {})
        else RoutesScreen(vm, 80.dp) { vm.startRoute() }
    }

    @Test fun guidedFlowGoesFromStartToRunningRoute() {
        authorise()
        val pin = Selection(GeoPoint(9.0, 9.0), "Pin")
        app.settings.update { it.copy(selection = pin) }
        vm.chooseMode(com.larpgps.app.core.TravelMode.STRAIGHT)
        plan()
        rule.onNodeWithText("Choose starting location").tap()
        await("Choose your starting location")
        rule.onAllNodesWithText("Confirm starting location").assertCountEquals(0)
        rule.runOnIdle { vm.placeDraft(GeoPoint(0.0, 0.0), "Home") }
        await("Confirm starting location")
        rule.onNodeWithText("Confirm starting location").tap()
        await("Where do you want to go?")
        assertEquals("the start stays on the map", listOf("A" to GeoPoint(0.0, 0.0)), vm.otherMarkers)
        assertEquals("B", vm.draftLabel)
        rule.runOnIdle { vm.placeDraft(GeoPoint(0.0, 0.01), "Work") }
        await("Confirm destination")
        rule.onNodeWithText("Confirm destination").tap()
        listOf("1.11 km", "Estimated time", "Add stop", "Home", "Work").forEach { await(it) }
        assertFalse("choosing places must not simulate anything", app.simulator.state.value.running)
        assertEquals("nor move the map pin", pin, app.settings.value.selection)
        rule.onNodeWithText("Start route").tap()
        rule.runOnIdle {}
        assertTrue(app.simulator.state.value.running)
        assertEquals("Home to Work", app.simulator.state.value.name)
        assertNull(vm.plan)
        assertEquals(Tab.MAP, vm.tab)
        rule.runOnIdle { vm.resetGps() }
    }

    @Test fun goingBackKeepsThePointsAlreadyChosen() {
        vm.chooseMode(com.larpgps.app.core.TravelMode.STRAIGHT)
        vm.newRoute()
        vm.placeDraft(GeoPoint(0.0, 0.0), "A place"); assertTrue(vm.confirmDraft())
        vm.placeDraft(GeoPoint(0.0, 0.01), "B place")
        vm.planBack()
        assertEquals(PlanStep.START, vm.plan); assertEquals("A place", vm.draft!!.name)
        assertTrue(vm.confirmDraft())
        assertEquals("the unconfirmed destination is still there", "B place", vm.draft!!.name)
        assertTrue(vm.confirmDraft())
        vm.planBack()
        assertEquals(PlanStep.DESTINATION, vm.plan); assertEquals("B place", vm.draft!!.name)
        vm.planBack(); vm.planBack()
        assertNull(vm.plan)
        assertEquals("a finished route survives leaving", listOf("A place", "B place"), vm.stops.map { it.name })
    }

    @Test fun cancellingANewRouteBringsTheOldOneBack() {
        vm.chooseMode(com.larpgps.app.core.TravelMode.STRAIGHT)
        vm.addStop(GeoPoint(0.0, 0.0), "Old A"); vm.addStop(GeoPoint(0.0, 0.01), "Old B")
        vm.newRoute()
        vm.placeDraft(GeoPoint(5.0, 5.0), "New"); vm.confirmDraft()
        vm.cancelPlan()
        assertNull(vm.plan)
        assertEquals(listOf("Old A", "Old B"), vm.stops.map { it.name })
        vm.newArea(); vm.cancelPlan()
        assertEquals(com.larpgps.app.core.TravelMode.STRAIGHT, vm.travelMode)
        assertTrue(vm.canStartRoute)
    }

    @Test fun duplicatePointsAreRefusedAndStopsGoInBetween() {
        vm.chooseMode(com.larpgps.app.core.TravelMode.STRAIGHT)
        vm.newRoute()
        vm.placeDraft(GeoPoint(0.0, 0.0), "Start"); vm.confirmDraft()
        vm.placeDraft(GeoPoint(0.0, 0.00001), "Same spot")
        assertFalse(vm.confirmDraft())
        assertTrue(vm.planError!!.contains("starting location"))
        assertEquals(1, vm.stops.size)
        vm.placeDraft(GeoPoint(0.0, 0.02), "End"); assertNull(vm.planError); assertTrue(vm.confirmDraft())
        repeat(2) { i ->
            vm.addStopOnMap()
            assertEquals("${i + 1}", vm.draftLabel)
            vm.placeDraft(GeoPoint(0.01, 0.005 + 0.005 * i), "Via $i"); assertTrue(vm.confirmDraft())
        }
        assertEquals(listOf("Start", "Via 0", "Via 1", "End"), vm.stops.map { it.name })
        assertEquals(listOf("A", "1", "2", "B"), vm.markers.map { it.first })
        vm.editPoint(1)
        assertEquals("1", vm.draftLabel)
        assertEquals(listOf("A", "2", "B"), vm.otherMarkers.map { it.first })
        vm.placeDraft(GeoPoint(0.02, 0.005), "Moved"); assertTrue(vm.confirmDraft())
        assertEquals("Moved", vm.stops[1].name); assertEquals(4, vm.stops.size)
        assertEquals(PlanStep.PREVIEW, vm.plan)
        vm.editPoint(0); vm.placeDraft(GeoPoint(3.0, 3.0), "Never confirmed"); vm.planBack()
        assertEquals("Start", vm.stops[0].name)
        vm.removeStop(2)
        assertEquals(listOf("Start", "Moved", "End"), vm.stops.map { it.name })
    }

    @Test fun areaIsChosenOnTheMapWithARadius() {
        plan()
        rule.onNodeWithText("Wander inside an area").performScrollTo().tap()
        await("Choose the centre of the area")
        rule.runOnIdle { vm.placeDraft(GeoPoint(1.0, 1.0), "Park"); vm.confirmDraft() }
        listOf("Radius", "Park", "Start moving in this area").forEach { await(it) }
        assertTrue(vm.canStartRoute)
    }

    @Test fun searchFillsTheRouteMarkerNotTheMapPin() {
        vm.newRoute()
        vm.searchTarget = SearchTarget.ROUTE_COORDINATES
        show { SearchScreen(vm) }
        rule.onNodeWithText("Enter coordinates").assertExists()
        rule.runOnIdle { vm.search("35.6762, 139.6503") }
        rule.onNodeWithText("Use these coordinates").tap()
        assertEquals(GeoPoint(35.6762, 139.6503), vm.draft!!.point)
        assertNull(app.settings.value.selection)
    }

    @Test fun historyScreenRenders() {
        show { HistoryScreen(vm, 80.dp) }
        rule.onNodeWithText("Keep history").assertExists()
    }
}

/** Invokes the click action directly; injected touches are unreliable after the first test in a Robolectric process. */
private fun SemanticsNodeInteraction.tap() = performSemanticsAction(SemanticsActions.OnClick)
