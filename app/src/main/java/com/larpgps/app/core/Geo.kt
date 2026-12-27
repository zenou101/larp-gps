package com.larpgps.app.core

import java.util.Locale
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

data class GeoPoint(val lat: Double, val lon: Double) {
    val isValid get() = lat.isFinite() && lon.isFinite() && lat in -90.0..90.0 && lon in -180.0..180.0
    fun pretty(): String = String.format(Locale.US, "%.6f, %.6f", lat, lon)
}

/** Spherical-earth maths. Distances are metres, bearings are degrees clockwise from north. */
object Geo {
    private const val EARTH_RADIUS_M = 6_371_008.8

    fun distance(a: GeoPoint, b: GeoPoint): Double {
        val p1 = Math.toRadians(a.lat)
        val p2 = Math.toRadians(b.lat)
        val dp = p2 - p1
        val dl = Math.toRadians(b.lon - a.lon)
        val h = sin(dp / 2) * sin(dp / 2) + cos(p1) * cos(p2) * sin(dl / 2) * sin(dl / 2)
        return 2 * EARTH_RADIUS_M * asin(sqrt(h.coerceIn(0.0, 1.0)))
    }

    fun bearing(a: GeoPoint, b: GeoPoint): Double {
        val p1 = Math.toRadians(a.lat)
        val p2 = Math.toRadians(b.lat)
        val dl = Math.toRadians(b.lon - a.lon)
        val y = sin(dl) * cos(p2)
        val x = cos(p1) * sin(p2) - sin(p1) * cos(p2) * cos(dl)
        return normalizeBearing(Math.toDegrees(atan2(y, x)))
    }

    fun destination(from: GeoPoint, bearingDeg: Double, metres: Double): GeoPoint {
        val d = metres / EARTH_RADIUS_M
        val t = Math.toRadians(bearingDeg)
        val p1 = Math.toRadians(from.lat)
        val l1 = Math.toRadians(from.lon)
        val p2 = asin((sin(p1) * cos(d) + cos(p1) * sin(d) * cos(t)).coerceIn(-1.0, 1.0))
        val l2 = l1 + atan2(sin(t) * sin(d) * cos(p1), cos(d) - sin(p1) * sin(p2))
        return GeoPoint(Math.toDegrees(p2), normalizeLon(Math.toDegrees(l2)))
    }

    /** Intermediate points along the great circle, so long flights follow the earth's curve. */
    fun greatCircle(points: List<GeoPoint>, stepMetres: Double = 50_000.0): List<GeoPoint> {
        if (points.size < 2) return points
        val out = mutableListOf(points.first())
        points.zipWithNext().forEach { (a, b) ->
            val length = distance(a, b)
            val heading = bearing(a, b)
            var d = stepMetres
            while (d < length) { out += destination(a, heading, d); d += stepMetres }
            out += b
        }
        return out
    }

    fun normalizeBearing(deg: Double) = ((deg % 360) + 360) % 360
    fun normalizeLon(lon: Double) = ((lon + 540) % 360) - 180
}

/** A polyline that can be sampled by distance travelled. */
class RoutePath(val points: List<GeoPoint>) {
    private val cumulative = DoubleArray(points.size)

    init {
        require(points.size >= 2) { "A route needs at least two points" }
        for (i in 1 until points.size) cumulative[i] = cumulative[i - 1] + Geo.distance(points[i - 1], points[i])
    }

    val length: Double get() = cumulative.last()

    /** Position and heading after [metres] along the path, clamped to both ends. */
    fun sample(metres: Double): Pair<GeoPoint, Double> {
        val d = metres.coerceIn(0.0, length)
        val found = cumulative.binarySearch(d)
        var i = if (found >= 0) found else -found - 2
        i = i.coerceIn(0, points.size - 2)
        while (i < points.size - 2 && cumulative[i + 1] - cumulative[i] <= 0.0) i++
        val a = points[i]
        val b = points[i + 1]
        val initial = Geo.bearing(a, b)
        val point = if (d >= length) points.last() else Geo.destination(a, initial, d - cumulative[i])
        // On long great-circle legs the heading changes along the way.
        val heading = if (Geo.distance(point, b) > 1.0) Geo.bearing(point, b) else initial
        return point to heading
    }
}

object CoordinateParser {
    private val decimal = Regex("""^\s*\(?\s*([+-]?\d{1,3}(?:\.\d+)?)\s*°?\s*([NSns])?\s*[,;\s]\s*([+-]?\d{1,3}(?:\.\d+)?)\s*°?\s*([EWew])?\s*\)?\s*$""")

    /** Accepts "lat, lon" in decimal degrees, optionally with N/S and E/W suffixes. */
    fun parse(text: String): GeoPoint? {
        // Also accepts a pasted geo: link.
        val cleaned = text.trim().let { if (it.startsWith("geo:", true)) it.substring(4).substringBefore('?').substringBefore(';') else it }
        val m = decimal.matchEntire(cleaned) ?: return null
        var lat = m.groupValues[1].toDouble()
        var lon = m.groupValues[3].toDouble()
        if (m.groupValues[2].equals("S", true)) lat = -kotlin.math.abs(lat)
        if (m.groupValues[4].equals("W", true)) lon = -kotlin.math.abs(lon)
        return GeoPoint(lat, lon).takeIf { it.isValid }
    }
}

enum class SpeedUnit(val label: String, private val perMps: Double) {
    KMH("km/h", 3.6), MPH("mph", 2.2369362920544), MPS("m/s", 1.0);

    fun fromMps(mps: Double) = mps * perMps
    fun toMps(value: Double) = value / perMps
    fun format(mps: Double): String = String.format(Locale.US, "%.1f %s", fromMps(mps), label)
}

enum class SpeedProfile(val label: String, val kmh: Double) {
    WALK("Walk", 5.0), RUN("Run", 10.0), CYCLE("Cycle", 20.0), DRIVE("Drive", 60.0), HIGHWAY("Highway", 100.0);
    val mps get() = kmh / 3.6
}

/** Route movement modes. [kmh] is the default speed, [routing] the road network used, if any. */
enum class TravelMode(val label: String, val kmh: Double?, val routing: String?) {
    WALK("Walking", 5.0, "routed-foot"), RUN("Running", 10.0, "routed-foot"), CYCLE("Cycling", 20.0, "routed-bike"),
    DRIVE("Driving", 60.0, "routed-car"), HIGHWAY("Highway", 100.0, "routed-car"), STRAIGHT("Straight line", null, null),
    FLIGHT("Flight", 800.0, null), CUSTOM("Custom", null, null), AREA("Area", 5.0, null)
}

const val FLIGHT_CRUISE_M = 10_600.0
const val MIN_SPEED_MPS = 0.1
const val MAX_SPEED_MPS = 340.0

fun formatDistance(metres: Double, unit: SpeedUnit): String = when {
    unit == SpeedUnit.MPH -> if (metres < 160.9) "${(metres * 3.28084).toInt()} ft" else String.format(Locale.US, "%.2f mi", metres / 1609.344)
    metres < 1000 -> "${metres.toInt()} m"
    else -> String.format(Locale.US, "%.2f km", metres / 1000)
}

fun formatDuration(seconds: Long): String {
    val h = seconds / 3600
    val m = seconds % 3600 / 60
    val s = seconds % 60
    return if (h > 0) "${h}h ${m}m" else if (m > 0) "${m}m ${s}s" else "${s}s"
}
