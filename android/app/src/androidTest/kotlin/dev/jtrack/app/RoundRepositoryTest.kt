package dev.jtrack.app

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.jtrack.app.data.RoundDatabase
import dev.jtrack.app.data.RoundRepository
import dev.jtrack.core.game.MAX_RECORDS
import dev.jtrack.core.game.parseExport
import dev.jtrack.core.game.roundStops
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.StringWriter

/** The saved rounds in a real database: the web app's export file goes in, comes back out, and the limit holds. */
@RunWith(AndroidJUnit4::class)
class RoundRepositoryTest {
    private lateinit var db: RoundDatabase
    private lateinit var repo: RoundRepository
    private val golden: String =
        InstrumentationRegistry
            .getInstrumentation()
            .context.assets
            .open("history-export.json")
            .bufferedReader()
            .use { it.readText() }

    @Before
    fun open() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, RoundDatabase::class.java).build()
        repo = RoundRepository(db)
    }

    @After
    fun close() = db.close()

    @Test
    fun theWebExportImportsOnceAndKeepsItsDetails() =
        runBlocking {
            val first = repo.import(golden)
            assertEquals(3, first.added)
            assertEquals(0, first.alreadyHere)
            assertEquals(1, first.withoutDetail)
            val again = repo.import(golden)
            assertEquals(0, again.added)
            assertEquals(3, again.alreadyHere)
            val records = repo.records()
            assertEquals(listOf(1_700_000_000_000, 1_700_000_100_000, 1_700_000_200_000), records.map { it.endedAtMs })
            assertEquals("552", records[0].pattern)
            assertNotNull(repo.detail(records[0].endedAtMs))
            assertNull(repo.detail(records[1].endedAtMs))
            assertEquals(repo.detail(records[0].endedAtMs)!!.throws.size, repo.thumb(records[0].endedAtMs)!!.size)
            assertNull(repo.thumb(records[1].endedAtMs))
        }

    @Test
    fun theExportReadsBackAsTheSameRounds() =
        runBlocking {
            repo.import(golden)
            val out = StringWriter()
            assertEquals(3, repo.export(out))
            assertEquals(parseExport(golden), parseExport(out.toString()))
        }

    @Test
    fun fillsInTheStopsOfRoundsSavedWithoutThemOnce() =
        runBlocking {
            repo.import(golden)
            val before = repo.records()
            assertEquals(2, repo.fillStops()) // the third has no detail
            val after = repo.records()
            assertNull(after[1].stops)
            val detail = repo.detail(after[0].endedAtMs)!!
            assertEquals(roundStops(detail.throws, detail.endSec), after[0].stops)
            assertEquals(before, after.map { it.copy(stops = null) })
            assertEquals(0, repo.fillStops())
        }

    @Test
    fun keepsOnlyTheNewestRounds() =
        runBlocking {
            val template = parseExport(golden)[1]
            for (i in 0 until MAX_RECORDS + 2) {
                repo.save(template.copy(record = template.record.copy(endedAtMs = 1_000L + i)))
            }
            val records = repo.records()
            assertEquals(MAX_RECORDS, records.size)
            assertEquals(1_002L, records.first().endedAtMs)
        }

    @Test
    fun deleteAndClearTakeTheDetailsToo() =
        runBlocking {
            repo.import(golden)
            repo.delete(1_700_000_000_000)
            assertEquals(2, repo.records().size)
            assertNull(repo.detail(1_700_000_000_000))
            repo.clear()
            assertEquals(0, repo.records().size)
            assertNull(repo.detail(1_700_000_200_000))
        }
}
