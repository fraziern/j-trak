package dev.jtrack.app.data

import android.database.sqlite.SQLiteException
import androidx.room.withTransaction
import dev.jtrack.core.game.MAX_RECORDS
import dev.jtrack.core.game.RoundDetail
import dev.jtrack.core.game.RoundEdit
import dev.jtrack.core.game.RoundRecord
import dev.jtrack.core.game.StoredRound
import dev.jtrack.core.game.ThumbDot
import dev.jtrack.core.game.detailText
import dev.jtrack.core.game.editRound
import dev.jtrack.core.game.exportEntryText
import dev.jtrack.core.game.exportHeader
import dev.jtrack.core.game.exportRounds
import dev.jtrack.core.game.parseDetailText
import dev.jtrack.core.game.parseRecordText
import dev.jtrack.core.game.recordText
import dev.jtrack.core.game.roundStops
import dev.jtrack.core.game.thumbDots
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.Reader
import java.io.StringReader
import java.io.Writer

/** What an import did: rounds added, and how many of the file's were already here or unreadable. */
data class ImportResult(
    val added: Int,
    val alreadyHere: Int,
    val withoutDetail: Int,
)

/**
 * The saved rounds: each round's record (always loaded) and detail (opened on demand), kept in [RoundDatabase]. The
 * newest [MAX_RECORDS] are kept, the oldest are dropped with their details. Rounds are keyed by when they ended, like
 * the web app's, so an import skips a round already here.
 */
class RoundRepository(
    private val db: RoundDatabase,
) {
    private val dao = db.dao()

    /** Saves a round with its detail. A round with the same end time is left as it is. */
    suspend fun save(round: StoredRound) {
        db.withTransaction {
            insert(round)
            trim()
        }
    }

    private suspend fun insert(round: StoredRound): Boolean {
        val key = round.record.endedAtMs
        if (dao.insertRound(RoundRow(key, recordText(round.record))) == -1L) return false
        round.detail?.let { dao.putDetail(DetailRow(key, detailText(it))) }
        return true
    }

    /** Drops the oldest rounds past the limit. */
    private suspend fun trim() {
        val over = dao.count() - MAX_RECORDS
        if (over <= 0) return
        dao.endTimes().sorted().take(over).forEach {
            dao.deleteRound(it)
            dao.deleteDetail(it)
        }
    }

    /** Every record, oldest first. A row that cannot be read is skipped. */
    suspend fun records(): List<RoundRecord> = dao.rounds().mapNotNull { parseRecordText(it.recordJson) }

    /** The detail of a round, or null if it has none (or it cannot be read). */
    suspend fun detail(endedAtMs: Long): RoundDetail? = dao.detailJson(endedAtMs)?.let { parseDetailText(it) }

    /**
     * The peaks of a round for its card's plot, or null if they cannot be read. Read off the main thread: a detail
     * holds the still and every arc, and the history asks for one as each card scrolls in.
     */
    suspend fun thumb(endedAtMs: Long): List<ThumbDot>? =
        withContext(Dispatchers.Default) {
            try {
                detail(endedAtMs)?.let { thumbDots(it.throws, it.mirrored) }
            } catch (_: SQLiteException) {
                null // a row too big to read must not close the history
            }
        }

    /**
     * Works out the stops of the rounds saved without them (by an earlier version or the web app) from their throws, and
     * keeps them. Returns how many it filled in. A round without a readable detail stays without.
     */
    suspend fun fillStops(): Int =
        withContext(Dispatchers.Default) {
            val detailed = withDetail()
            records().count { it.stops == null && it.endedAtMs in detailed && fillStops(it.endedAtMs) }
        }

    private suspend fun fillStops(endedAtMs: Long): Boolean {
        val detail =
            try {
                detail(endedAtMs)
            } catch (_: SQLiteException) {
                null // a row too big to read must not close the history
            } ?: return false
        val stops = roundStops(detail.throws, detail.endSec)
        return db.withTransaction {
            // Read again: the round may have been edited or deleted meanwhile.
            val record = dao.recordJson(endedAtMs)?.let { parseRecordText(it) } ?: return@withTransaction false
            dao.updateRecord(endedAtMs, recordText(record.copy(stops = stops)))
            true
        }
    }

    /** When the rounds that have a detail ended (an imported round may have none, and then it cannot be opened). */
    suspend fun withDetail(): Set<Long> = dao.detailEndTimes().toHashSet()

    /** Changes a saved round's ball count and pattern (the rest of it stays); false if the round is gone. */
    suspend fun edit(
        endedAtMs: Long,
        change: RoundEdit,
    ): Boolean =
        db.withTransaction {
            val record = dao.recordJson(endedAtMs)?.let { parseRecordText(it) } ?: return@withTransaction false
            dao.updateRecord(endedAtMs, recordText(editRound(record, change)))
            true
        }

    suspend fun delete(endedAtMs: Long) {
        db.withTransaction {
            dao.deleteRound(endedAtMs)
            dao.deleteDetail(endedAtMs)
        }
    }

    suspend fun clear() {
        db.withTransaction {
            dao.clearRounds()
            dao.clearDetails()
        }
    }

    /**
     * Writes the export file to [out], one round at a time (every detail at once could be hundreds of MB). Returns the
     * number of rounds written.
     */
    suspend fun export(out: Writer): Int {
        val rows = dao.rounds()
        out.write(exportHeader())
        var written = 0
        for (row in rows) {
            val record = parseRecordText(row.recordJson) ?: continue
            if (written > 0) out.write(",")
            out.write(exportEntryText(StoredRound(record, detail(row.endedAtMs))))
            written++
        }
        out.write("]}")
        out.flush()
        return written
    }

    /**
     * Adds the rounds of an export file that are not here yet, reading [input] one round at a time (a file can be far
     * bigger than the memory). All or nothing: a read error leaves the history as it was.
     */
    suspend fun import(input: Reader): ImportResult =
        db.withTransaction {
            val have = dao.endTimes().toHashSet()
            val inserted = HashMap<Long, Boolean>() // end time -> has a detail
            var read = 0
            for (round in exportRounds(input)) {
                read++
                val key = round.record.endedAtMs
                if (key !in have && insert(round)) {
                    have += key
                    inserted[key] = round.detail != null
                }
            }
            trim() // once, after the whole file
            // Rounds older than the newest MAX_RECORDS are gone again: they were not added.
            val kept = dao.endTimes().toHashSet()
            val added = inserted.filterKeys { it in kept }
            ImportResult(added.size, read - added.size, added.values.count { !it })
        }

    suspend fun import(text: String): ImportResult = import(StringReader(text))
}
