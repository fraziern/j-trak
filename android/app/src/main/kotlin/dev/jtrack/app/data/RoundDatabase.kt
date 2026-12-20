package dev.jtrack.app.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase

/**
 * A saved round's record: the web app's record JSON (`roundJson`), so the file formats and the database agree. It is
 * always loaded, so the history list stays quick.
 */
@Entity(tableName = "rounds")
data class RoundRow(
    @PrimaryKey val endedAtMs: Long,
    val recordJson: String,
)

/** A saved round's detail JSON (the throws, arcs and the still): loaded only when a dashboard is opened. */
@Entity(tableName = "details")
data class DetailRow(
    @PrimaryKey val endedAtMs: Long,
    val detailJson: String,
)

@Dao
interface RoundDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertRound(row: RoundRow): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putDetail(row: DetailRow)

    @Query("SELECT * FROM rounds ORDER BY endedAtMs")
    suspend fun rounds(): List<RoundRow>

    @Query("SELECT endedAtMs FROM rounds")
    suspend fun endTimes(): List<Long>

    @Query("SELECT endedAtMs FROM details")
    suspend fun detailEndTimes(): List<Long>

    @Query("SELECT COUNT(*) FROM rounds")
    suspend fun count(): Int

    @Query("SELECT recordJson FROM rounds WHERE endedAtMs = :endedAtMs")
    suspend fun recordJson(endedAtMs: Long): String?

    @Query("SELECT detailJson FROM details WHERE endedAtMs = :endedAtMs")
    suspend fun detailJson(endedAtMs: Long): String?

    @Query("UPDATE rounds SET recordJson = :recordJson WHERE endedAtMs = :endedAtMs")
    suspend fun updateRecord(
        endedAtMs: Long,
        recordJson: String,
    )

    @Query("DELETE FROM rounds WHERE endedAtMs = :endedAtMs")
    suspend fun deleteRound(endedAtMs: Long)

    @Query("DELETE FROM details WHERE endedAtMs = :endedAtMs")
    suspend fun deleteDetail(endedAtMs: Long)

    @Query("DELETE FROM rounds")
    suspend fun clearRounds()

    @Query("DELETE FROM details")
    suspend fun clearDetails()
}

@Database(entities = [RoundRow::class, DetailRow::class], version = 1, exportSchema = true)
abstract class RoundDatabase : RoomDatabase() {
    abstract fun dao(): RoundDao

    companion object {
        @Volatile private var instance: RoundDatabase? = null

        /** The bytes the database takes on this device (its file and the write-ahead log beside it). */
        fun sizeBytes(context: Context): Long {
            val file = context.applicationContext.getDatabasePath("rounds.db")
            return listOf(file, java.io.File(file.path + "-wal")).sumOf { if (it.exists()) it.length() else 0L }
        }

        fun get(context: Context): RoundDatabase =
            instance ?: synchronized(this) {
                instance ?: Room
                    .databaseBuilder(context.applicationContext, RoundDatabase::class.java, "rounds.db")
                    .build()
                    .also { instance = it }
            }
    }
}
