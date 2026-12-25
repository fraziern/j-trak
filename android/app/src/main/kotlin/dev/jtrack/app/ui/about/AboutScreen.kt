package dev.jtrack.app.ui.about

import android.content.res.AssetManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.jtrack.app.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val TOUCH_MIN = 48.dp
private val PANEL = Color(0xFF101014) // solid: the license texts are long, and must read well
private val CARD = Color(0xFF1C1C24)
private val MUTED = Color(0xFFB8B8C4)

private const val REPOSITORY = "https://github.com/fraziern/j-trak"
private const val SHORT_COMMIT = 7
private val COMMIT = Regex("[0-9a-f]{40}")

/** The source this build was made from, which the AGPL asks for: the repository at its [commit], if that is known. */
internal fun sourceUrl(commit: String): String = if (COMMIT.matches(commit)) "$REPOSITORY/tree/$commit" else REPOSITORY

/** Such as "Version 0.1.0 (1c89052)"; [changed]: built with changes that are not in the commit. */
internal fun versionText(
    version: String,
    commit: String,
    changed: Boolean,
): String {
    if (!COMMIT.matches(commit)) return "Version $version"
    return "Version $version (${commit.take(SHORT_COMMIT)}${if (changed) ", with local changes" else ""})"
}

/** A part of the app, its license, and the file with the license's text in the assets' `licenses` folder. */
internal data class Notice(
    val what: String,
    val license: String,
    val file: String,
)

/** Everything in the APK. A new dependency needs a line here (DEPLOYMENT.md section 8). */
internal val NOTICES =
    listOf(
        Notice("J-Trak and its ball detection models (trained with Ultralytics YOLO)", "AGPL-3.0", "agpl-3.0.txt"),
        Notice("ONNX Runtime, by Microsoft", "MIT", "onnxruntime-mit.txt"),
        Notice("Software inside ONNX Runtime", "Third-party notices", "onnxruntime-third-party.txt"),
        Notice(
            "Android Jetpack (Compose, Room, DataStore and others), Kotlin and its coroutines and serialization libraries, " +
                "Okio, Guava's ListenableFuture, JSpecify and the JetBrains annotations",
            "Apache-2.0",
            "apache-2.0.txt",
        ),
        Notice("Protocol Buffers, by Google (inside DataStore)", "BSD-3-Clause", "protobuf-bsd-3.txt"),
    )

internal fun AssetManager.licenseLines(file: String): List<String> = open("licenses/$file").bufferedReader().use { it.readLines() }

/** The version, where the source is, and the licenses of all that ships in the app, whose texts are readable offline. */
@Composable
fun AboutScreen(
    textScale: Float,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    commit: String = BuildConfig.GIT_COMMIT,
    changed: Boolean = BuildConfig.GIT_CHANGED,
) {
    var reading by remember { mutableStateOf<Notice?>(null) }
    // Back closes a license first, then the screen.
    val back = { if (reading != null) reading = null else onClose() }
    BackHandler(onBack = back)
    // It takes every touch, so none reaches the controls under it.
    Column(modifier.background(PANEL).pointerInput(Unit) { detectTapGestures {} }.padding(horizontal = 16.dp, vertical = 8.dp)) {
        val notice = reading
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                notice?.license ?: "About J-Trak",
                Modifier.weight(1f).semantics { heading() },
                color = Color.White,
                fontSize = 22.sp * textScale,
                fontWeight = FontWeight.Bold,
            )
            Button(onClick = back, modifier = Modifier.heightIn(min = TOUCH_MIN)) { Text(if (notice == null) "Done" else "Back") }
        }
        if (notice != null) {
            LicenseText(notice, textScale)
        } else {
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) { AboutText(textScale, commit, changed) { reading = it } }
        }
    }
}

@Composable
private fun ColumnScope.AboutText(
    textScale: Float,
    commit: String,
    changed: Boolean,
    read: (Notice) -> Unit,
) {
    val browser = LocalUriHandler.current
    var noBrowser by remember { mutableStateOf(false) }
    val url = sourceUrl(commit)

    @Composable
    fun line(
        text: String,
        color: Color = Color.White,
    ) = Text(text, color = color, fontSize = 15.sp * textScale)

    line(versionText(BuildConfig.VERSION_NAME, commit, changed))
    line(
        "Copyright \u00a9 2026 the J-Trak authors. J-Trak is free software: you may use, share and change it under the GNU " +
            "Affero General Public License, version 3. It comes with no warranty.",
    )
    line("Nothing leaves the phone: the app has no network access. The button below opens your browser.")
    Button(
        onClick = {
            // Thrown when no app opens web addresses.
            noBrowser = runCatching { browser.openUri(url) }.isFailure
        },
        modifier = Modifier.heightIn(min = TOUCH_MIN),
    ) { Text("Source code") }
    SelectionContainer { line(url, MUTED) }
    if (noBrowser) line("No browser found on this phone. Open the address above on another device.", Color.Yellow)
    Text(
        "Licenses",
        Modifier.padding(top = 8.dp).semantics { heading() },
        color = Color.White,
        fontSize = 18.sp * textScale,
        fontWeight = FontWeight.Bold,
    )
    for (n in NOTICES) {
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(CARD)
                .clickable(role = Role.Button, onClickLabel = "Read the license") { read(n) }
                .heightIn(min = TOUCH_MIN)
                .padding(12.dp),
            verticalArrangement = Arrangement.Center,
        ) {
            line(n.what)
            line(n.license, MUTED)
        }
    }
}

/** The text of a license, line by line: the longest has thousands, so only those on the screen are laid out. */
@Composable
private fun LicenseText(
    notice: Notice,
    textScale: Float,
) {
    val assets = LocalContext.current.assets
    val lines by produceState(emptyList<String>(), notice) { value = withContext(Dispatchers.IO) { assets.licenseLines(notice.file) } }
    LazyColumn(Modifier.fillMaxSize().padding(top = 8.dp)) {
        items(lines) { Text(it, color = Color.White, fontSize = 14.sp * textScale) }
    }
}
