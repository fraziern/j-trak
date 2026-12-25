package dev.jtrack.app

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.AdaptiveIconDrawable
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

private const val SIZE = 288

/** The icon the system gets for the app, as `tools/makeIcons.ts` wrote it. Drawn to `build/about/icon.png`. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class)
class LauncherIconTest {
    @Test
    fun theAppsIconIsTheGreenRing() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val icon = context.getDrawable(context.applicationInfo.icon)
        assertTrue("not an adaptive icon: $icon", icon is AdaptiveIconDrawable)
        assertNotNull((icon as AdaptiveIconDrawable).monochrome)
        val picture = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888)
        icon.setBounds(0, 0, SIZE, SIZE)
        icon.draw(Canvas(picture))
        File("build/about/icon.png").apply { parentFile?.mkdirs() }.outputStream().use {
            picture.compress(Bitmap.CompressFormat.PNG, 100, it)
        }
        val middle = SIZE / 2
        assertEquals(Color.WHITE, picture.getPixel(middle, middle))
        assertEquals(Color.rgb(0, 224, 160), picture.getPixel(middle, middle - (SIZE * 0.275).toInt()))
        assertEquals(Color.rgb(7, 9, 12), picture.getPixel(middle, middle - (SIZE * 0.4).toInt()))
    }
}
