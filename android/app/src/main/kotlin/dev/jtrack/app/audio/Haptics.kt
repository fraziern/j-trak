package dev.jtrack.app.audio

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import dev.jtrack.app.pipeline.GameHaptics

/** A short buzz for a hit and a longer, double one for a miss. Needs the normal VIBRATE permission. */
class Haptics(
    context: Context,
) : GameHaptics {
    private val vibrator: Vibrator? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            context.getSystemService(VibratorManager::class.java)?.defaultVibrator
        } else {
            context.getSystemService(Vibrator::class.java)
        }?.takeIf { it.hasVibrator() }

    override fun hit() = vibrate(VibrationEffect.createOneShot(HIT_MS, VibrationEffect.DEFAULT_AMPLITUDE))

    override fun miss() = vibrate(VibrationEffect.createWaveform(MISS_PATTERN_MS, NO_REPEAT))

    private fun vibrate(effect: VibrationEffect) {
        vibrator?.vibrate(effect)
    }

    private companion object {
        const val HIT_MS = 25L
        val MISS_PATTERN_MS = longArrayOf(0, 40, 60, 40)
        const val NO_REPEAT = -1
    }
}
