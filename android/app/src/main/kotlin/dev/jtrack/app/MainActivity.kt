package dev.jtrack.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.display.DisplayManager
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalConfiguration
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.window.layout.WindowInfoTracker
import dev.jtrack.app.pipeline.LivePipeline
import dev.jtrack.app.settings.SettingsStore
import dev.jtrack.app.ui.CameraRequest
import dev.jtrack.app.ui.LiveScreen
import dev.jtrack.app.ui.postureOf
import dev.jtrack.core.detect.YuvColorSpace
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Owns the live pipeline so rotation and folding (handled with configChanges) do not restart the camera. */
class LiveViewModel(
    val pipeline: LivePipeline,
    private val store: SettingsStore,
) : ViewModel() {
    private val changes = Channel<Unit>(Channel.CONFLATED)

    init {
        // The saved setup comes back first; only then are changes saved, so the defaults never overwrite it.
        viewModelScope.launch {
            pipeline.game.applySettings(store.load(), store.loadPrefs())
            pipeline.game.onSetupChanged = { changes.trySend(Unit) }
            for (change in changes) {
                delay(SAVE_DELAY_MS)
                store.save(pipeline.game.settings())
                store.savePrefs(pipeline.game.options().prefs)
            }
        }
    }

    override fun onCleared() {
        pipeline.release()
    }

    private companion object {
        const val SAVE_DELAY_MS = 300L
    }
}

class MainActivity : ComponentActivity() {
    private lateinit var model: LiveViewModel
    private var cameraAccess by mutableStateOf(CameraAccess.GRANTED) // until onStart has looked

    /** A half turn (landscape to the other landscape) changes no configuration, so only the display reports it. */
    private val displayListener =
        object : DisplayManager.DisplayListener {
            override fun onDisplayAdded(displayId: Int) = Unit

            override fun onDisplayRemoved(displayId: Int) = Unit

            override fun onDisplayChanged(displayId: Int) = updateDisplayRotation()
        }

    private val askCamera =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            cameraAccess = accessAfterAnswer(granted, canAskForCamera(), cameraAccess)
            if (granted) model.pipeline.start()
        }

    private fun canAskForCamera() = shouldShowRequestPermissionRationale(Manifest.permission.CAMERA)

    private fun openAppSettings() {
        startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))
        // Those settings may let the system ask again, which it does not say; asking finds out.
        cameraAccess = CameraAccess.ASK
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val factory =
            viewModelFactory { initializer { LiveViewModel(LivePipeline(applicationContext), SettingsStore(applicationContext)) } }
        model = ViewModelProvider(this, factory)[LiveViewModel::class.java]
        updateDisplayRotation()
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val ask = { askCamera.launch(Manifest.permission.CAMERA) }
        setContent {
            val cameraRequest = CameraRequest(cameraAccess, ask, ::openAppSettings)
            val layoutInfo by
                WindowInfoTracker
                    .getOrCreate(this)
                    .windowLayoutInfo(this)
                    .collectAsStateWithLifecycle(initialValue = null, context = Dispatchers.Main.immediate)
            val config = LocalConfiguration.current
            val posture = postureOf(config.screenWidthDp, config.screenHeightDp, layoutInfo)
            MaterialTheme {
                LiveScreen(model.pipeline, cameraRequest, posture)
            }
        }
    }

    /** Immersive: the system bars are hidden (a swipe from the edge shows them briefly). */
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus) return
        WindowCompat.getInsetsController(window, window.decorView).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.systemBars())
        }
    }

    override fun onStart() {
        super.onStart()
        getSystemService(DisplayManager::class.java).registerDisplayListener(displayListener, Handler(Looper.getMainLooper()))
        updateDisplayRotation() // it may have turned while the app was away
        // Dev: `am start ... --es clip <file name in the app's external files dir> [--es cs BT709_LIMITED]` runs a clip
        val clip = intent.getStringExtra("clip")
        if (clip != null) {
            val space =
                intent.getStringExtra("cs")?.let { name -> YuvColorSpace.entries.firstOrNull { it.name.equals(name, true) } }
            model.pipeline.startClip(java.io.File(getExternalFilesDir(null), clip), space ?: YuvColorSpace.BT601_FULL)
            return
        }
        val granted = checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        cameraAccess = accessOnStart(granted, canAskForCamera(), cameraAccess)
        if (granted) model.pipeline.start()
    }

    /** In split screen the app in use changes without either one stopping (Android 10 and up). */
    override fun onTopResumedActivityChanged(isTopResumedActivity: Boolean) {
        super.onTopResumedActivityChanged(isTopResumedActivity)
        model.pipeline.inUse = isTopResumedActivity
    }

    override fun onStop() {
        super.onStop()
        getSystemService(DisplayManager::class.java).unregisterDisplayListener(displayListener)
        model.pipeline.stop()
    }

    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        updateDisplayRotation()
    }

    private fun updateDisplayRotation() {
        @Suppress("DEPRECATION")
        val rotation = windowManager.defaultDisplay.rotation
        model.pipeline.displayRotationDeg = rotation * QUARTER_TURN
    }

    private companion object {
        const val QUARTER_TURN = 90
    }
}
