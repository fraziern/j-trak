package dev.jtrack.app.ui

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import dev.jtrack.app.settings.TextSize
import dev.jtrack.app.ui.about.AboutScreen
import dev.jtrack.app.ui.about.NOTICES
import dev.jtrack.app.ui.about.licenseLines
import dev.jtrack.app.ui.about.sourceUrl
import dev.jtrack.app.ui.about.versionText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

private const val COMMIT = "1c89052edce42477a70e2eb0162415c1b96797eb"

/** The About screen: the source link and the license texts the AGPL and the libraries ask for. Drawn to `build/about/`. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = "w960dp-h411dp-420dpi")
class AboutScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private lateinit var root: View
    private lateinit var goBack: () -> Unit
    private val opened = mutableListOf<String>()
    private var closed = 0

    private fun show(
        textScale: Float = 1f,
        browser: (String) -> Unit = { opened += it },
    ) {
        val uris =
            object : UriHandler {
                override fun openUri(uri: String) = browser(uri)
            }
        compose.setContent {
            root = LocalView.current
            val dispatcher = LocalOnBackPressedDispatcherOwner.current!!.onBackPressedDispatcher
            goBack = { dispatcher.onBackPressed() }
            CompositionLocalProvider(LocalUriHandler provides uris) {
                JTrakTheme { AboutScreen(textScale, { closed++ }, Modifier.fillMaxSize(), COMMIT, changed = false) }
            }
        }
    }

    private fun draw(name: String) {
        compose.waitForIdle()
        val file = File("build/about/$name.png").apply { parentFile?.mkdirs() }
        val picture = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        compose.runOnUiThread { root.draw(Canvas(picture)) }
        file.outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    fun theSourceIsLinkedAtTheCommitOfTheBuild() {
        show()
        draw("about")
        compose.onNodeWithText("Source code").assertHeightIsAtLeast(48.dp).performClick()
        assertEquals(listOf("https://github.com/fraziern/j-trak/tree/$COMMIT"), opened)
        assertEquals("https://github.com/fraziern/j-trak", sourceUrl("")) // built without git
    }

    @Test
    fun withoutABrowserTheAddressIsStillThere() {
        show { throw IllegalArgumentException("no app opens it") }
        compose.onNodeWithText("Source code").performClick()
        compose.onNodeWithText("No browser found", substring = true).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText(sourceUrl(COMMIT)).assertExists()
    }

    @Test
    fun theVersionNamesTheCommit() {
        assertEquals("Version 0.1.0 (1c89052)", versionText("0.1.0", COMMIT, false))
        assertEquals("Version 0.1.0 (1c89052, with local changes)", versionText("0.1.0", COMMIT, true))
        assertEquals("Version 0.1.0", versionText("0.1.0", "", false))
    }

    @Test
    fun everyLicenseTextShipsInTheApp() {
        val assets = ApplicationProvider.getApplicationContext<Application>().assets
        val starts =
            mapOf(
                "AGPL-3.0" to "GNU AFFERO GENERAL PUBLIC LICENSE",
                "MIT" to "MIT License",
                "Third-party notices" to "THIRD PARTY SOFTWARE NOTICES",
                "Apache-2.0" to "Apache License",
                "BSD-3-Clause" to "Copyright 2008 Google Inc.",
            )
        for (n in NOTICES) {
            val start = assets.licenseLines(n.file).first { it.isNotBlank() }
            assertTrue("${n.file} starts with: $start", starts.getValue(n.license) in start)
        }
    }

    @Test
    fun backClosesTheLicenseAndThenTheScreen() {
        show(TextSize.HUGE.scale)
        compose.onNodeWithText("Apache-2.0").performScrollTo()
        draw("licenses-huge")
        compose.onNodeWithText("Apache-2.0").performClick()
        compose.waitUntil { compose.onAllNodesWithText("Apache License", substring = true).fetchSemanticsNodes().isNotEmpty() }
        draw("apache-huge")
        compose.runOnUiThread { goBack() }
        compose.onNodeWithText("About J-Trak").assertIsDisplayed()
        assertEquals(0, closed)
        compose.runOnUiThread { goBack() }
        compose.waitForIdle()
        assertEquals(1, closed)
    }
}
