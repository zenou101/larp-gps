package com.larpgps.app.data

import androidx.room.*
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.larpgps.app.core.Geo
import com.larpgps.app.core.GeoPoint
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "favorites")
data class Favorite(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val lat: Double,
    val lon: Double,
    val folder: String = "",
    val icon: String = "pin",
    val notes: String = "",
    val createdAt: Long = System.currentTimeMillis(),
) {
    val point get() = GeoPoint(lat, lon)
}

@Entity(tableName = "folders")
data class Folder(@PrimaryKey val name: String)

@Entity(tableName = "history")
data class HistoryEntry(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val lat: Double,
    val lon: Double,
    val mode: String,
    val startedAt: Long,
    val durationMs: Long = 0,
) {
    val point get() = GeoPoint(lat, lon)
}

@Entity(tableName = "routes")
data class SavedRoute(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    /** "lat,lon;lat,lon" */
    val waypoints: String,
    /** Road-following geometry in the same form, empty for straight lines. */
    val roadPath: String,
    val speedMps: Double,
    val createdAt: Long = System.currentTimeMillis(),
    /** A TravelMode name. */
    val mode: String = "STRAIGHT",
    /** Area movement radius in metres; 0 for ordinary routes. */
    val radius: Double = 0.0,
)

@Entity(tableName = "schedules")
data class Schedule(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val routeId: Long,
    val at: Long,
    val daily: Boolean = false,
    val enabled: Boolean = true,
    val lastResult: String = "",
)

@Entity(tableName = "searches")
data class RecentSearch(@PrimaryKey val label: String, val region: String, val lat: Double, val lon: Double, val at: Long = System.currentTimeMillis())

/** Android cannot read back a row over about 2 MB, so long tracks are simplified before they are stored. */
const val MAX_STORED_POINTS = 30_000

private fun short(v: Double) = Math.round(v * 1e6) / 1e6
fun List<GeoPoint>.encode() = Geo.fitTo(this, MAX_STORED_POINTS).joinToString(";") { "${short(it.lat)},${short(it.lon)}" }
fun String.decodePoints(): List<GeoPoint> = split(';').mapNotNull { pair ->
    val p = pair.split(',')
    val lat = p.getOrNull(0)?.toDoubleOrNull()
    val lon = p.getOrNull(1)?.toDoubleOrNull()
    if (lat != null && lon != null) GeoPoint(lat, lon).takeIf { it.isValid } else null
}

@Dao
interface LarpDao {
    @Query("SELECT * FROM favorites ORDER BY createdAt DESC") fun favorites(): Flow<List<Favorite>>
    @Query("SELECT * FROM favorites ORDER BY createdAt DESC") suspend fun allFavorites(): List<Favorite>
    @Upsert suspend fun save(favorite: Favorite)
    @Delete suspend fun delete(favorite: Favorite)

    @Query("SELECT * FROM folders ORDER BY name") fun folders(): Flow<List<Folder>>
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun addFolder(folder: Folder)
    @Query("DELETE FROM folders WHERE name = :name") suspend fun deleteFolderRow(name: String)
    @Query("UPDATE favorites SET folder = '' WHERE folder = :name") suspend fun unfile(name: String)
    @Transaction suspend fun deleteFolder(name: String) { unfile(name); deleteFolderRow(name) }

    @Query("SELECT * FROM history ORDER BY startedAt DESC LIMIT 500") fun history(): Flow<List<HistoryEntry>>
    @Insert suspend fun add(entry: HistoryEntry): Long
    @Query("UPDATE history SET durationMs = :durationMs WHERE id = :id") suspend fun setDuration(id: Long, durationMs: Long)
    @Delete suspend fun delete(entry: HistoryEntry)
    @Query("DELETE FROM history") suspend fun clearHistory()

    // Rows too big for Android to load (possible with 1.1.0) are skipped rather than crashing the app.
    @Query("SELECT * FROM routes WHERE length(waypoints) + length(roadPath) < 1800000 ORDER BY createdAt DESC") fun routes(): Flow<List<SavedRoute>>
    @Upsert suspend fun save(route: SavedRoute): Long
    @Query("SELECT * FROM routes WHERE id = :id AND length(waypoints) + length(roadPath) < 1800000") suspend fun route(id: Long): SavedRoute?

    @Query("SELECT * FROM schedules ORDER BY at") fun schedules(): Flow<List<Schedule>>
    @Query("SELECT * FROM schedules") suspend fun allSchedules(): List<Schedule>
    @Query("SELECT * FROM schedules WHERE id = :id") suspend fun schedule(id: Long): Schedule?
    @Upsert suspend fun save(schedule: Schedule): Long
    @Delete suspend fun delete(schedule: Schedule)
    @Query("DELETE FROM schedules") suspend fun clearSchedules()
    @Delete suspend fun delete(route: SavedRoute)

    @Query("SELECT * FROM searches ORDER BY at DESC LIMIT 8") fun searches(): Flow<List<RecentSearch>>
    @Upsert suspend fun remember(search: RecentSearch)
    @Query("DELETE FROM searches") suspend fun clearSearches()

    @Query("DELETE FROM favorites") suspend fun clearFavorites()
    @Query("DELETE FROM folders") suspend fun clearFolders()
    @Query("DELETE FROM routes") suspend fun clearRoutes()
}

@Database(entities = [Favorite::class, Folder::class, HistoryEntry::class, SavedRoute::class, RecentSearch::class, Schedule::class], version = 2, exportSchema = false)
abstract class LarpDb : RoomDatabase() {
    abstract fun dao(): LarpDao

    companion object {
        /** 1.0.0 to 1.1.0: keeps every saved place, route and history entry. */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `routes` ADD COLUMN `mode` TEXT NOT NULL DEFAULT 'STRAIGHT'")
                db.execSQL("UPDATE `routes` SET `mode` = 'DRIVE' WHERE `roadPath` != ''")
                db.execSQL("ALTER TABLE `routes` ADD COLUMN `radius` REAL NOT NULL DEFAULT 0")
                db.execSQL("CREATE TABLE IF NOT EXISTS `schedules` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `routeId` INTEGER NOT NULL, " +
                    "`at` INTEGER NOT NULL, `daily` INTEGER NOT NULL, `enabled` INTEGER NOT NULL, `lastResult` TEXT NOT NULL)")
            }
        }
    }
}
