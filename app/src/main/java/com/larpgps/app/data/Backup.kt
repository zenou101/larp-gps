package com.larpgps.app.data

import com.larpgps.app.core.GeoPoint
import org.json.JSONArray
import org.json.JSONObject

/** Local JSON export and import of saved locations. */
object Backup {
    fun export(favorites: List<Favorite>): String = JSONObject()
        .put("app", "LarpGPS").put("version", 1)
        .put("favorites", JSONArray(favorites.map {
            JSONObject().put("name", it.name).put("lat", it.lat).put("lon", it.lon).put("folder", it.folder)
                .put("icon", it.icon).put("notes", it.notes).put("createdAt", it.createdAt)
        }))
        .toString(2)

    fun parse(text: String): List<Favorite> {
        val items = runCatching { JSONObject(text).also { require(it.getString("app") == "LarpGPS") }.getJSONArray("favorites") }
            .getOrElse { throw IllegalArgumentException("This is not a Larp GPS backup file") }
        require(items.length() <= 10_000) { "Backup has too many entries" }
        return (0 until items.length()).map { i ->
            val o = requireNotNull(items.optJSONObject(i)) { "This backup file is damaged" }
            val point = GeoPoint(o.optDouble("lat"), o.optDouble("lon"))
            require(point.isValid) { "Backup contains an invalid coordinate" }
            Favorite(
                name = o.optString("name").ifBlank { "Saved location" }.take(120), lat = point.lat, lon = point.lon,
                folder = o.optString("folder").take(60), icon = o.optString("icon", "pin"),
                notes = o.optString("notes").take(2000), createdAt = o.optLong("createdAt", System.currentTimeMillis()),
            )
        }
    }
}
