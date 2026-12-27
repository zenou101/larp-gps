package com.larpgps.app.net

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.SystemClock
import com.larpgps.app.BuildConfig
import com.larpgps.app.core.GeoPoint
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject
import java.io.IOException
import java.net.URLEncoder
import java.util.Locale

data class Place(val name: String, val region: String, val point: GeoPoint)

class NetException(message: String) : IOException(message)

/** Search by Photon (komoot), road routing by the FOSSGIS OSRM servers. Both use OpenStreetMap data. */
class Net(private val context: Context, private val fetch: suspend (String, Map<String, String>) -> Reply = Http::get) {
    private val routeLock = Mutex()
    private var lastRouteAt = 0L

    fun isOnline(): Boolean {
        val cm = context.getSystemService(ConnectivityManager::class.java)
        return cm.getNetworkCapabilities(cm.activeNetwork)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
    }

    suspend fun search(query: String, near: GeoPoint?): List<Place> {
        var url = "https://photon.komoot.io/api/?limit=10&q=" + URLEncoder.encode(query.take(200), "UTF-8")
        if (near != null) url += "&lat=%.2f&lon=%.2f".format(Locale.US, near.lat, near.lon)
        return places(get(url, "Search"))
    }

    suspend fun reverse(point: GeoPoint): Place? =
        places(get("https://photon.komoot.io/reverse?lat=${point.lat}&lon=${point.lon}", "Search")).firstOrNull()?.copy(point = point)

    private fun places(json: JSONObject): List<Place> {
        val features = json.optJSONArray("features") ?: return emptyList()
        return (0 until features.length()).mapNotNull { i ->
            val f = features.optJSONObject(i)
            val c = f?.optJSONObject("geometry")?.optJSONArray("coordinates") ?: return@mapNotNull null
            val p = f.optJSONObject("properties") ?: return@mapNotNull null
            val point = GeoPoint(c.optDouble(1), c.optDouble(0))
            val street = listOf(p.optString("housenumber"), p.optString("street")).filter { it.isNotBlank() }.joinToString(" ")
            val name = p.optString("name").ifBlank { street }.ifBlank { p.optString("city") }.ifBlank { p.optString("country") }
            if (name.isBlank() || !point.isValid) return@mapNotNull null
            val region = listOf(street, p.optString("district"), p.optString("city"), p.optString("state"), p.optString("country"))
                .filter { it.isNotBlank() && it != name }.distinct().joinToString(", ")
            Place(name, region, point)
        }
    }

    /** Returns road-following geometry through [points]. Limited to one request per second. */
    suspend fun route(points: List<GeoPoint>, network: String): List<GeoPoint> = routeLock.withLock {
        require(points.size in 2..25) { "Road routing supports 2 to 25 points" }
        delay((lastRouteAt + 1100 - SystemClock.elapsedRealtime()).coerceAtLeast(0))
        lastRouteAt = SystemClock.elapsedRealtime()
        val coords = points.joinToString(";") { "${it.lon},${it.lat}" }
        val json = get("https://routing.openstreetmap.de/$network/route/v1/driving/$coords?overview=full&geometries=geojson", "Routing")
        if (json.optString("code") != "Ok") throw NetException("No road route was found between these points.")
        val line = json.optJSONArray("routes")?.optJSONObject(0)?.optJSONObject("geometry")?.optJSONArray("coordinates")
        val path = (0 until (line?.length() ?: 0)).mapNotNull { i ->
            line?.optJSONArray(i)?.let { c -> GeoPoint(c.optDouble(1), c.optDouble(0)) }?.takeIf { it.isValid }
        }
        if (path.size < 2) throw NetException("No road route was found between these points.")
        path
    }

    /** Recent answers, so going back to a search or pin does not ask the free servers again. */
    private val cache = object : LinkedHashMap<String, JSONObject>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: Map.Entry<String, JSONObject>) = size > 24
    }
    private val pausedUntil = HashMap<String, Long>()

    private suspend fun get(url: String, service: String): JSONObject {
        synchronized(cache) { cache[url] }?.let { return it }
        if (!isOnline()) throw NetException("You are offline. Coordinates still work without a connection.")
        val wait = synchronized(pausedUntil) { pausedUntil[service] ?: 0L } - SystemClock.elapsedRealtime()
        if (wait > 0) throw NetException("$service is busy. Try again in ${wait / 1000 + 1} seconds.")
        val reply = try {
            fetch(url, mapOf("User-Agent" to "LarpGPS/${BuildConfig.VERSION_NAME} (Android)"))
        } catch (e: IOException) {
            throw NetException("$service could not be reached. Check your connection and try again.")
        }
        when (reply.code) {
            200 -> Unit
            400 -> throw NetException(if (service == "Routing") "No route was found between these points." else "$service could not handle that request.")
            429, 503 -> {
                val seconds = (reply.header("Retry-After")?.toLongOrNull() ?: 60).coerceIn(5, 3600)
                synchronized(pausedUntil) { pausedUntil[service] = SystemClock.elapsedRealtime() + seconds * 1000 }
                throw NetException("$service is busy. Try again in $seconds seconds.")
            }
            else -> throw NetException("$service is unavailable right now. Try again later.")
        }
        val json = try { JSONObject(reply.body) } catch (e: Exception) { throw NetException("$service sent an answer that could not be read. Try again later.") }
        synchronized(cache) { cache[url] = json }
        return json
    }
}
