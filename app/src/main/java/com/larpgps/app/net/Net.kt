package com.larpgps.app.net

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.SystemClock
import com.larpgps.app.BuildConfig
import com.larpgps.app.core.GeoPoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale

data class Place(val name: String, val region: String, val point: GeoPoint)

class NetException(message: String) : IOException(message)

/** Search by Photon (komoot), road routing by the FOSSGIS OSRM servers. Both use OpenStreetMap data. */
class Net(private val context: Context) {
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
            val f = features.getJSONObject(i)
            val c = f.getJSONObject("geometry").getJSONArray("coordinates")
            val p = f.getJSONObject("properties")
            val point = GeoPoint(c.getDouble(1), c.getDouble(0))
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
        val line = json.getJSONArray("routes").getJSONObject(0).getJSONObject("geometry").getJSONArray("coordinates")
        (0 until line.length()).map { line.getJSONArray(it).let { c -> GeoPoint(c.getDouble(1), c.getDouble(0)) } }
    }

    private suspend fun get(url: String, service: String): JSONObject = withContext(Dispatchers.IO) {
        if (!isOnline()) throw NetException("You are offline. Coordinates still work without a connection.")
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 10_000
            connection.readTimeout = 15_000
            connection.setRequestProperty("User-Agent", "LarpGPS/${BuildConfig.VERSION_NAME} (Android)")
            when (val code = connection.responseCode) {
                200 -> JSONObject(connection.inputStream.bufferedReader().readText())
                400 -> throw NetException("$service could not handle that request.")
                429 -> throw NetException("$service is rate limiting requests. Wait a minute and try again.")
                else -> throw NetException("$service is unavailable (HTTP $code). Try again later.")
            }
        } catch (e: NetException) {
            throw e
        } catch (e: Exception) {
            throw NetException("$service could not be reached. Check your connection and try again.")
        } finally {
            connection.disconnect()
        }
    }
}
