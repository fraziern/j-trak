package dev.jtrack.app.contribute

import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.util.Log
import dev.jtrack.app.BuildConfig
import dev.jtrack.core.contribute.BallKind
import dev.jtrack.core.contribute.Lighting
import dev.jtrack.core.contribute.RecordedRound
import dev.jtrack.core.contribute.SubmissionInfo
import dev.jtrack.core.contribute.recordedRounds
import dev.jtrack.core.contribute.writeSubmission
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Where players send their zip: an https page that takes a file, such as a form. While it is empty,
 * release builds do not offer the screen (SPEC A-D11). A build of your own needs a page of your own.
 */
const val SUBMISSION_PAGE = "https://submit.jtrak.app"

/** Without a page to send to, only a debug build shows the screen, to try it. */
fun offersContributing(
    page: String = SUBMISSION_PAGE,
    debug: Boolean = BuildConfig.DEBUG,
): Boolean = page.isNotEmpty() || debug

/** What the player filled in for a clip. */
data class ClipDetails(
    val ballCount: Int,
    val balls: BallKind,
    val lighting: Lighting,
    val note: String,
) : java.io.Serializable // so the form survives the activity being made again behind the file picker

sealed interface PackState {
    data object Idle : PackState

    data object Packing : PackState

    data class Saved(
        val id: String,
    ) : PackState

    data class Failed(
        val why: String,
    ) : PackState
}

/**
 * The recorded rounds in [roundsDir] (called off the main thread; it may wait for a round being saved), and packing one into a zip where the player chooses. The app sends nothing: it has
 * no network permission (SPEC A-D7), so the player uploads the zip in their browser.
 */
class Contributions(
    private val context: Context,
    private val scope: CoroutineScope,
    private val roundsDir: () -> File,
) {
    private val stateFlow = MutableStateFlow<PackState>(PackState.Idle)
    val state: StateFlow<PackState> get() = stateFlow

    suspend fun rounds(): List<RecordedRound> = withContext(Dispatchers.IO) { recordedRounds(roundsDir()) }

    suspend fun delete(round: RecordedRound) {
        withContext(Dispatchers.IO) { round.files.forEach { it.delete() } }
    }

    /** Forgets the last result: another clip was picked. */
    fun reset() {
        if (stateFlow.value != PackState.Packing) stateFlow.value = PackState.Idle
    }

    /** Writes [round] and [details] as the submission [id] to the file [uri] the player chose. */
    fun pack(
        uri: Uri,
        id: String,
        round: RecordedRound,
        details: ClipDetails,
    ) {
        stateFlow.value = PackState.Packing
        val info =
            SubmissionInfo(
                id,
                round.video.name,
                details.ballCount,
                details.balls,
                details.lighting,
                details.note,
                BuildConfig.VERSION_NAME,
                BuildConfig.GIT_COMMIT,
                "${Build.MANUFACTURER} ${Build.MODEL}",
            )
        scope.launch {
            stateFlow.value =
                try {
                    val out = context.contentResolver.openOutputStream(uri, "wt") ?: error("the file cannot be written")
                    writeSubmission(out, round, info)
                    PackState.Saved(id)
                } catch (
                    @Suppress("TooGenericExceptionCaught") e: Exception,
                ) {
                    Log.w("jtrak", "clip not packed", e)
                    // Half a zip must not be sent.
                    runCatching { DocumentsContract.deleteDocument(context.contentResolver, uri) }
                    PackState.Failed(e.message ?: "the file cannot be written")
                }
        }
    }
}
