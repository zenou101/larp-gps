package com.larpgps.app.core

import org.w3c.dom.Element
import java.io.ByteArrayInputStream
import java.io.InputStream
import javax.xml.parsers.DocumentBuilderFactory

object Gpx {
    const val MAX_BYTES = 8 * 1024 * 1024
    const val MAX_POINTS = 50_000

    data class Track(val name: String, val points: List<GeoPoint>)

    /** Reads track points, else route points, else waypoints. Throws IllegalArgumentException on bad input. */
    fun parse(input: InputStream): Track {
        val bytes = input.readLimited(MAX_BYTES)
        // GPX never needs a DTD; refusing one blocks entity-expansion attacks on every XML parser.
        require(!String(bytes, Charsets.ISO_8859_1).contains("<!DOCTYPE", ignoreCase = true)) { "GPX files with a DOCTYPE are not supported" }
        val doc = try {
            DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(ByteArrayInputStream(bytes))
        } catch (e: Exception) {
            throw IllegalArgumentException("This is not a readable GPX file")
        }
        require(doc.documentElement.tagName.substringAfter(':') == "gpx") { "This is not a GPX file" }
        val points = listOf("trkpt", "rtept", "wpt").firstNotNullOfOrNull { tag ->
            val nodes = doc.getElementsByTagName(tag)
            if (nodes.length == 0) return@firstNotNullOfOrNull null
            require(nodes.length <= MAX_POINTS) { "GPX file has more than $MAX_POINTS points" }
            (0 until nodes.length).map { i ->
                val e = nodes.item(i) as Element
                val lat = e.getAttribute("lat").toDoubleOrNull()
                val lon = e.getAttribute("lon").toDoubleOrNull()
                require(lat != null && lon != null && GeoPoint(lat, lon).isValid) { "GPX file contains an invalid coordinate" }
                GeoPoint(lat, lon)
            }
        }.orEmpty()
        require(points.isNotEmpty()) { "GPX file contains no points" }
        val names = doc.getElementsByTagName("name")
        val name = if (names.length > 0) names.item(0).textContent.trim().take(80) else ""
        return Track(name.ifEmpty { "Imported route" }, points)
    }

    fun write(name: String, waypoints: List<GeoPoint>, path: List<GeoPoint>): String = buildString {
        append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
        append("<gpx version=\"1.1\" creator=\"Larp GPS\" xmlns=\"http://www.topografix.com/GPX/1/1\">\n")
        append("  <metadata><name>").append(escape(name)).append("</name></metadata>\n")
        waypoints.forEach { append("  <wpt lat=\"${it.lat}\" lon=\"${it.lon}\"/>\n") }
        append("  <trk><name>").append(escape(name)).append("</name><trkseg>\n")
        path.forEach { append("    <trkpt lat=\"${it.lat}\" lon=\"${it.lon}\"/>\n") }
        append("  </trkseg></trk>\n</gpx>\n")
    }

    private fun escape(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

    private fun InputStream.readLimited(max: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (true) {
            val n = read(buffer)
            if (n < 0) break
            require(out.size() + n <= max) { "File is too large" }
            out.write(buffer, 0, n)
        }
        return out.toByteArray()
    }
}
