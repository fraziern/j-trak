package dev.jtrack.app

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import dev.jtrack.app.pipeline.LivePipeline
import dev.jtrack.app.ui.LiveScreen
import dev.jtrack.core.detect.YuvColorSpace

/** Owns the live pipeline so rotation and folding (handled with configChanges) do not restart the camera. */
class LiveViewModel(
    val pipeline: LivePipeline,
) : ViewModel() {
    override fun onCleared() {
        pipeline.stop()
    }
}

class MainActivity : ComponentActivity() {
    private lateinit var model: LiveViewModel
    private var permissionDenied by mutableStateOf(false)

    private val askCamera =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            permissionDenied = !granted
            if (granted) model.pipeline.start()
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val factory = viewModelFactory { initializer { LiveViewModel(LivePipeline(applicationContext)) } }
        model = ViewModelProvider(this, factory)[LiveViewModel::class.java]
        updateDisplayRotation()
        setContent {
            MaterialTheme {
                LiveScreen(model.pipeline, permissionDenied)
            }
        }
    }

    override fun onStart() {
        super.onStart()
        // Dev: `am start ... --es clip <file name in the app's external files dir> [--es cs BT709_LIMITED]` runs a clip
        val clip = intent.getStringExtra("clip")
        if (clip != null) {
            val space =
                intent.getStringExtra("cs")?.let { name -> YuvColorSpace.entries.firstOrNull { it.name.equals(name, true) } }
            if (intent.getBooleanExtra("practice", false)) model.pipeline.game.setPractice(true)
            model.pipeline.startClip(java.io.File(getExternalFilesDir(null), clip), space ?: YuvColorSpace.BT601_FULL)
            return
        }
        if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            model.pipeline.start()
        } else {
            askCamera.launch(Manifest.permission.CAMERA)
        }
    }

    override fun onStop() {
        super.onStop()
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
