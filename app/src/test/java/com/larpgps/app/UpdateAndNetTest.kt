package com.larpgps.app

import android.app.Application
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.test.core.app.ApplicationProvider
import com.larpgps.app.core.*
import com.larpgps.app.data.*
import com.larpgps.app.net.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowNetworkCapabilities
import java.io.IOException

class VersionTest {
    private fun v(s: String) = Version.parse(s)!!

    @Test fun numbersCompareAsNumbers() {
        assertTrue(v("v1.10.0") > v("v1.9.0"))
        assertTrue(v("1.2.10") > v("1.2.9"))
        assertTrue(v("2.0.0") > v("1.99.99"))
        assertEquals(0, v("v1.2.0").compareTo(v("1.2")))
    }

    @Test fun prereleasesSortBeforeTheirRelease() {
        val order = listOf("1.0.0-alpha", "1.0.0-alpha.1", "1.0.0-beta.2", "1.0.0-beta.11", "1.0.0-rc.1", "1.0.0", "1.0.1")
        assertEquals(order.map(::v), order.shuffled(java.util.Random(3)).map(::v).sorted())
    }

    @Test fun strangeTagsAreNotVersions() {
        listOf("", "latest", "v", "1", "v1.x.0", "release-1.2.0", "1.2.3.4", "99999999999.0.0", "v1.2.0 beta", "-1.0.0").forEach {
            assertNull(it, Version.parse(it))
        }
    }

    @Test fun olderAndMalformedReleasesAreNeverOffered() {
        fun offered(tag: String) = UpdateInfo(tag = tag, checkedAt = 1).available("1.2.0")
        assertTrue(offered("v1.2.1")); assertTrue(offered("v1.10.0"))
        assertFalse(offered("v1.2.0")); assertFalse(offered("v1.1.9")); assertFalse(offered("nonsense")); assertFalse(offered(""))
    }

    @Test fun longTracksAreSimplifiedWithoutLosingTheirShape() {
        val line = List(60_000) { GeoPoint(50 + it * 1e-5, 8 + 0.01 * kotlin.math.sin(it / 500.0)) }
        val stored = line.encode()
        assertTrue("fits an Android database row", stored.length < 1_800_000)
        val back = stored.decodePoints()
        assertTrue(back.size in 2..MAX_STORED_POINTS)
        fun length(p: List<GeoPoint>) = p.zipWithNext().sumOf { (a, b) -> Geo.distance(a, b) }
        assertEquals(length(line), length(back), length(line) * 0.01)
        assertEquals(line.last().lat, back.last().lat, 1e-6)
    }

    @Test fun shortRoutesAreStoredExactly() {
        val points = listOf(GeoPoint(1.0, 2.0), GeoPoint(1.0, 2.0), GeoPoint(1.5, 2.5))
        assertEquals(points, points.encode().decodePoints())
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28, 36], application = TestApp::class)
class UpdaterTest {
    private val app: LarpApp get() = ApplicationProvider.getApplicationContext()
    private var clock = 1_800_000_000_000
    private var online = true
    private var calls = 0
    private var headers = emptyMap<String, String>()
    private var answer: () -> Reply = { release() }
    private val updater by lazy {
        Updater(app.settings, "zenou101/larp-gps", "1.2.0", { online }, { clock }) { url, h ->
            assertEquals("https://api.github.com/repos/zenou101/larp-gps/releases/latest", url)
            calls++; headers = h; answer()
        }
    }
    private val info get() = app.settings.value.updates

    @Before fun reset() { app.settings.update { Settings() } }

    private fun release(tag: String = "v1.10.0", link: String = "https://github.com/zenou101/larp-gps/releases/tag/$tag", extra: String = "") = Reply(200, mapOf("Etag" to "W/x"),
        """{"tag_name":"$tag","html_url":"$link","draft":false,"prerelease":false,"published_at":"2027-01-02T10:00:00Z","body":"Notes"$extra}""")

    private fun check(manual: Boolean = false) = runBlocking { updater.check(manual) }

    @Test fun aNewReleaseIsFoundOncePerDay() {
        check()
        assertEquals("Update available.", info.status("1.2.0"))
        assertEquals("Notes", info.notes)
        check(); clock += Updater.DAY - 1; check()
        assertEquals(1, calls)
        clock += 1; answer = { Reply(304, emptyMap(), "") }
        check()
        assertEquals(2, calls)
        assertEquals("W/x", headers["If-None-Match"])
        assertEquals("a 304 keeps the cached release", "v1.10.0", info.tag)
        assertEquals(clock, info.checkedAt)
    }

    @Test fun sameOrOlderReleaseIsUpToDate() {
        answer = { release("v1.2.0") }; check()
        assertEquals("You're up to date.", info.status("1.2.0"))
        clock += Updater.DAY; answer = { release("v1.1.0") }; check()
        assertEquals("You're up to date.", info.status("1.2.0"))
    }

    @Test fun failuresNeverLookUpToDate() {
        answer = { release("v1.2.0") }; check()
        fun after(text: String, reply: () -> Reply) {
            clock += Updater.DAY; answer = reply; check(manual = true)
            assertEquals(text, info.status("1.2.0"))
        }
        after("Unable to check for updates.") { throw IOException("reset") }
        after("Unable to check for updates.") { Reply(500, emptyMap(), "") }
        after("Unable to check for updates.") { Reply(200, emptyMap(), "<html>not json") }
        after("Unable to check for updates.") { Reply(200, emptyMap(), "[]") }
        after("Unable to check for updates.") { release("latest") }
        after("No published release found.") { Reply(404, emptyMap(), "") }
        online = false
        after("No internet connection.") { error("must not be called") }
    }

    @Test fun draftsAndPrereleasesAreIgnored() {
        listOf(""","draft":true""", ""","prerelease":true""").forEach { extra ->
            clock += Updater.DAY
            // The later key wins, as in any JSON object with a repeated name.
            answer = { Reply(200, emptyMap(), """{"tag_name":"v9.0.0"$extra}""") }
            check(manual = true)
            assertFalse(info.available("1.2.0"))
        }
        clock += Updater.DAY; answer = { release("v9.0.0-beta.1") }; check(manual = true)
        assertFalse(info.available("1.2.0"))
    }

    @Test fun rateLimitsAreRespectedEvenForManualChecks() {
        answer = { Reply(403, mapOf("X-RateLimit-Reset" to "${clock / 1000 + 1800}"), "") }
        check(manual = true)
        assertTrue(info.status("1.2.0").startsWith("Unable to check"))
        check(manual = true); clock += 1_700_000; check(manual = true)
        assertEquals(1, calls)
        clock += 200_000; answer = { release() }; check(manual = true)
        assertEquals(2, calls)
        assertTrue(info.available("1.2.0"))
    }

    @Test fun automaticChecksCanBeTurnedOffAndFailuresRetryHourly() {
        app.settings.update { it.copy(updates = it.updates.copy(auto = false)) }
        check(); assertEquals(0, calls)
        app.settings.update { it.copy(updates = it.updates.copy(auto = true)) }
        answer = { throw IOException() }
        check(); check(); assertEquals(1, calls)
        clock += Updater.HOUR; check(); assertEquals(2, calls)
    }

    @Test fun onlyOurOwnReleasePageIsOpened() {
        listOf("http://github.com/zenou101/larp-gps/releases/tag/v1.10.0", "https://evil.example/zenou101/larp-gps/releases/tag/v1.10.0",
            "https://github.com@evil.example/zenou101/larp-gps/releases/tag/v1", "https://github.com/other/larp-gps/releases/tag/v1.10.0",
            "https://github.com/zenou101/larp-gps/releases/tag/../../../../evil/x", "javascript:alert(1)", "").forEach { link ->
            clock += Updater.DAY; answer = { release(link = link) }; check(manual = true)
            assertEquals(link, "https://github.com/zenou101/larp-gps/releases/tag/v1.10.0", info.url)
        }
    }

    @Test fun nothingAboutTheUserIsSent() {
        app.settings.update { it.copy(selection = Selection(GeoPoint(48.8584, 2.2945), "Eiffel Tower")) }
        check()
        assertEquals(setOf("Accept", "X-GitHub-Api-Version", "User-Agent"), headers.keys)
        assertEquals("LarpGPS", headers["User-Agent"])
    }

    @Test fun updateStateSurvivesRestart() {
        check()
        assertEquals(app.settings.value, Settings.fromJson(app.settings.value.toJson()))
    }

    @Test fun damagedSettingsFallBackOneFieldAtATime() {
        val s = Settings.fromJson("""{"onboarded":true,"theme":"NOPE","sel":{"lat":"x"},"updates":"broken","camera":"a,b"}""")
        assertTrue(s.onboarded)
        assertNull(s.selection)
        assertEquals(ThemeId.AMETHYST, s.theme)
    }

    // Search and routing

    private fun net(reply: () -> Reply): Net {
        val cm = app.getSystemService(ConnectivityManager::class.java)
        val caps = ShadowNetworkCapabilities.newInstance()
        shadowOf(caps).addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        shadowOf(cm).setNetworkCapabilities(cm.activeNetwork, caps)
        return Net(app) { _, _ -> calls++; reply() }
    }

    private fun problem(block: suspend () -> Unit): String = runBlocking {
        try { block(); fail("expected a failure"); "" } catch (e: NetException) { e.message!! }
    }

    private val twoPoints = listOf(GeoPoint(0.0, 0.0), GeoPoint(0.0, 1.0))

    @Test fun repeatedSearchesAreAnsweredFromMemory() {
        val net = net { Reply(200, emptyMap(), """{"features":[null,{"geometry":{"coordinates":[2.29,48.85]},"properties":{"name":"Eiffel Tower"}},{"geometry":{}}]}""") }
        repeat(3) { assertEquals("Eiffel Tower", runBlocking { net.search("eiffel", null) }.single().name) }
        assertEquals(1, calls)
    }

    @Test fun aBusyServerIsLeftAlone() {
        val net = net { Reply(429, mapOf("retry-after" to "120"), "") }
        assertTrue(problem { net.search("one", null) }.contains("busy"))
        assertTrue(problem { net.search("two", null) }.contains("busy"))
        assertEquals(1, calls)
    }

    @Test fun badAnswersBecomePlainMessages() {
        assertTrue(problem { net { Reply(200, emptyMap(), "<html>") }.search("x", null) }.contains("could not be read"))
        assertTrue(problem { net { throw IOException("ECONNRESET") }.search("x", null) }.startsWith("Search could not be reached"))
        assertTrue(problem { net { Reply(400, emptyMap(), "") }.route(twoPoints, "routed-car") }.startsWith("No route was found"))
        assertTrue(problem { net { Reply(200, emptyMap(), """{"code":"Ok","routes":[]}""") }.route(twoPoints, "routed-car") }.startsWith("No road route"))
    }
}
