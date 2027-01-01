package dev.jtrack.app.ui

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.net.Uri
import android.view.View
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.core.app.ActivityOptionsCompat
import androidx.test.core.app.ApplicationProvider
import dev.jtrack.app.contribute.ClipDetails
import dev.jtrack.app.contribute.Contributions
import dev.jtrack.app.contribute.PackState
import dev.jtrack.app.contribute.offersContributing
import dev.jtrack.app.ui.contribute.ContributeScreen
import dev.jtrack.app.ui.contribute.roundLabel
import dev.jtrack.core.contribute.BallKind
import dev.jtrack.core.contribute.CONSENT_TERMS
import dev.jtrack.core.contribute.Lighting
import dev.jtrack.core.contribute.MAX_SUBMISSION_BYTES
import dev.jtrack.core.contribute.recordedRounds
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.RandomAccessFile
import java.util.zip.ZipFile
import kotlin.coroutines.CoroutineContext

private const val PAGE = "https://example.org/send"

/** Help improve tracking: nothing is saved without the consent, and the player is told where to send it. Drawn to `build/contribute/`. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = "w960dp-h411dp-420dpi")
class ContributeScreenTest {
    @get:Rule
    val compose = createComposeRule()

    @get:Rule
    val folder = TemporaryFolder()

    private lateinit var root: View
    private lateinit var contributions: Contributions
    private val opened = mutableListOf<String>()

    @Before
    fun setUp() {
        File(folder.root, "round-20261226-140500.mp4").writeBytes(ByteArray(2_000_000))
        File(folder.root, "round-20261226-140500.video.json").writeText("{}")
        contributions =
            Contributions(ApplicationProvider.getApplicationContext(), CoroutineScope(Dispatchers.IO)) { folder.root }
    }

    /** The file picker: keeps what was asked, for the test to answer. */
    private val picker =
        object : ActivityResultRegistryOwner {
            var code = 0
            var fileName = ""
            override val activityResultRegistry =
                object : ActivityResultRegistry() {
                    override fun <I, O> onLaunch(
                        requestCode: Int,
                        contract: ActivityResultContract<I, O>,
                        input: I,
                        options: ActivityOptionsCompat?,
                    ) {
                        code = requestCode
                        fileName = input.toString()
                    }
                }
        }

    private fun show(setContent: (@Composable () -> Unit) -> Unit = { compose.setContent(it) }) {
        val uris =
            object : UriHandler {
                override fun openUri(uri: String) {
                    opened += uri
                }
            }
        setContent {
            root = LocalView.current
            CompositionLocalProvider(LocalUriHandler provides uris, LocalActivityResultRegistryOwner provides picker) {
                JTrakTheme { ContributeScreen(contributions, 1f, 4, false, {}, {}, Modifier.fillMaxSize(), PAGE) }
            }
        }
        waitFor("Choose")
    }

    private fun waitFor(text: String) =
        compose.waitUntil(5000) { compose.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty() }

    private fun draw(name: String) {
        compose.waitForIdle()
        val file = File("build/contribute/$name.png").apply { parentFile?.mkdirs() }
        val picture = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        compose.runOnUiThread { root.draw(Canvas(picture)) }
        file.outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    fun savingNeedsEveryTermAgreed() {
        show()
        draw("list")
        compose.onNodeWithText("Choose").performScrollTo().performClick()
        draw("form")
        chooseBallsAndLight()
        val save = compose.onNodeWithText("Save the file").performScrollTo()
        for (term in CONSENT_TERMS) {
            save.assertIsNotEnabled()
            compose.onNodeWithText(term).performScrollTo().performClick()
        }
        save.performScrollTo().assertIsEnabled()
        draw("agreed")
        compose.onNodeWithText(CONSENT_TERMS[0]).performScrollTo().performClick()
        save.assertIsNotEnabled()
    }

    private fun chooseBallsAndLight() {
        compose.onNodeWithText("Plain").performScrollTo().performClick()
        compose.onNodeWithText("Dim room").performScrollTo().performClick()
    }

    @Test
    fun savingNeedsTheKindOfBallsAndTheLight() {
        show()
        compose.onNodeWithText("Choose").performScrollTo().performClick()
        for (kind in BallKind.entries) compose.onNodeWithText(kind.label).assertIsNotSelected()
        for (light in Lighting.entries) compose.onNodeWithText(light.label).assertIsNotSelected()
        for (term in CONSENT_TERMS) compose.onNodeWithText(term).performScrollTo().performClick()
        val save = compose.onNodeWithText("Save the file").performScrollTo().assertIsNotEnabled()
        compose.onNodeWithText("Plain").performScrollTo().performClick()
        save.assertIsNotEnabled()
        waitFor("Choose the kind of balls and the light")
        compose.onNodeWithText("Dim room").performScrollTo().performClick()
        save.assertIsEnabled()
        compose.onNodeWithText("Choose the kind of balls and the light", substring = true).assertDoesNotExist()
    }

    @Test
    fun aRoundTooLargeForThePageCannotBeSaved() {
        RandomAccessFile(File(folder.root, "round-20261226-140500.mp4"), "rw").use { it.setLength(MAX_SUBMISSION_BYTES) }
        show()
        compose.onNodeWithText("Choose").performScrollTo().performClick()
        waitFor("too long to send")
        compose.onNodeWithText("Save the file").assertDoesNotExist()
    }

    @Test
    fun thePickedFileGetsTheAnswersAlsoWhenTheScreenWasMadeAgain() {
        val restoration = StateRestorationTester(compose)
        show { restoration.setContent(it) }
        compose.onNodeWithText("Choose").performScrollTo().performClick()
        chooseBallsAndLight()
        compose.onNodeWithText("7").performScrollTo().performClick()
        draw("seven-balls")
        for (term in CONSENT_TERMS) compose.onNodeWithText(term).performScrollTo().performClick()
        compose.onNodeWithText("Save the file").performScrollTo().performClick()
        val id = picker.fileName.removePrefix("j-trak-clip-").removeSuffix(".zip")
        restoration.emulateSavedInstanceStateRestore()
        waitFor("Save the file")
        val zip = File(folder.root, "out.zip")
        compose.runOnUiThread { picker.activityResultRegistry.dispatchResult(picker.code, Uri.fromFile(zip)) }
        waitFor("Keep the ID $id")
        val json = ZipFile(zip).use { z -> z.getInputStream(z.getEntry("submission.json")).reader().readText() }
        val answers = listOf("\"$id\"", "\"ballCount\": 7", "\"plain\"", "\"dim\"", "round-20261226-140500.mp4")
        for (answer in answers) assertTrue("$answer in $json", answer in json)
    }

    @Test
    fun theClipCannotBeLeftWhileItIsSaved() {
        val waiting = mutableListOf<Runnable>()
        val held =
            object : CoroutineDispatcher() {
                override fun dispatch(
                    context: CoroutineContext,
                    block: Runnable,
                ) {
                    waiting += block
                }
            }
        contributions = Contributions(ApplicationProvider.getApplicationContext(), CoroutineScope(held)) { folder.root }
        show()
        compose.onNodeWithText("Choose").performScrollTo().performClick()
        pack(File(folder.root, "out.zip"))
        waitFor("Saving...")
        compose.onNodeWithText("Back").assertIsNotEnabled()
        waiting.single().run()
        waitFor("It has not been sent yet")
        compose.onNodeWithText("Back").assertIsEnabled()
    }

    private fun pack(target: File) =
        contributions.pack(
            Uri.fromFile(target),
            "abc",
            recordedRounds(folder.root).single(),
            ClipDetails(4, BallKind.PLAIN, Lighting.DIM, ""),
        )

    @Test
    fun aSavedFileIsNotCalledSentAndThePageOpens() {
        show()
        compose.onNodeWithText("Choose").performScrollTo().performClick()
        val zip = File(folder.root, "out.zip")
        pack(zip)
        waitFor("It has not been sent yet")
        draw("saved")
        compose.onNodeWithText("Open the page").performClick()
        assertEquals(listOf(PAGE), opened)
        compose.onNodeWithText("Keep the ID abc", substring = true).performScrollTo().assertIsDisplayed()
        ZipFile(zip).use { assertEquals(3, it.size()) }
    }

    @Test
    fun aFileThatCannotBeWrittenIsReported() {
        show()
        compose.onNodeWithText("Choose").performScrollTo().performClick()
        pack(File(folder.root, "no-such-folder/out.zip"))
        waitFor("Not saved")
        assertTrue(contributions.state.value is PackState.Failed)
    }

    @Test
    fun aRecordingIsDeletedOnlyAfterAsking() {
        show()
        compose.onNodeWithText("Delete").performScrollTo().performClick()
        assertEquals(1, recordedRounds(folder.root).size)
        compose.onAllNodesWithText("Delete")[1].performClick()
        waitFor("No recorded rounds yet")
        assertEquals(
            0,
            folder.root
                .listFiles()
                .orEmpty()
                .size,
        )
    }

    @Test
    fun aReleaseWithoutAPageDoesNotOfferIt() {
        assertFalse(offersContributing(page = "", debug = false))
        assertTrue(offersContributing(page = PAGE, debug = false))
        assertTrue(offersContributing(page = "", debug = true))
    }

    @Test
    fun aRoundIsNamedByItsTimeAndSize() {
        assertEquals("2026-12-26 14:05 \u00b7 96 MB", roundLabel("round-20261226-140500.mp4", 96_000_000))
        assertEquals("other.mp4 \u00b7 1 MB", roundLabel("other.mp4", 1_000_000))
    }
}
