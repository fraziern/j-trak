package dev.jtrack.app.settings

import dev.jtrack.app.detect.OnnxDetector
import dev.jtrack.core.game.DEFAULT_HISTORY_CHARTS
import dev.jtrack.core.game.HistoryChartId

/** The text sizes of the round clock, score and countdown: readable at 2 m. */
enum class TextSize(
    val label: String,
    val scale: Float,
) {
    NORMAL("Normal", 1f),
    LARGE("Large", 1.3f),
    HUGE("Huge", 1.7f),
}

/** Settings of the Android app that the web's settings JSON does not have. */
data class AppPrefs(
    val textSize: TextSize = TextSize.NORMAL,
    /** A short buzz for each scored hit and miss. */
    val haptics: Boolean = true,
    /** The seconds counted down before a round starts. */
    val countdownSec: Int = DEFAULT_COUNTDOWN_S,
    /** The countdown, start, end and the setup steps are spoken (TextToSpeech). */
    val spoken: Boolean = true,
    /** A deliberate double tap on the picture starts a round (a single tap never does). */
    val doubleTapStart: Boolean = false,
    /**
     * Advanced: the hit and miss sounds and buzzes come this long after the ball's apex, so they keep a steady time
     * whether the peak was found at once or late; 0 plays each as soon as its peak is found.
     */
    val beepDelayMs: Int = DEFAULT_BEEP_DELAY_MS,
    /**
     * Advanced, for development: each round's camera frames are saved as a video next to its track log (on the phone
     * only), to label and to replay. Large files: about 120 MB a minute.
     */
    val recordCamera: Boolean = false,
    /**
     * Advanced: a fixed exposure time, as the denominator (100 is 1/100 s), or 0 for auto exposure. A fixed shutter
     * blurs fast balls less; its ISO keeps the brightness auto exposure had as it was set.
     */
    val shutter: Int = 0,
    /** Hidden, for heat tests: the most preview pictures drawn per second (fewer while the detector rests); 0 is no cap. */
    val previewPerSec: Int = DEFAULT_PREVIEW_PER_SEC,
    /** Hidden, for heat tests: the most detections per second; 0 is no cap. */
    val detectPerSec: Int = 0,
    /** Hidden, for heat tests: the processor threads the detector uses, from the next start of the camera. */
    val detectThreads: Int = OnnxDetector.DEFAULT_THREADS,
    /** The charts the history shows; may be empty. */
    val historyCharts: Set<HistoryChartId> = DEFAULT_HISTORY_CHARTS,
    /** Each round's card in the history has a small plot of its peaks. */
    val historyThumbnails: Boolean = true,
) {
    /** A heat-test setting is not at its default, so the settings show them all. */
    val heatTest: Boolean
        get() = AppPrefs().let { previewPerSec != it.previewPerSec || detectPerSec != it.detectPerSec || detectThreads != it.detectThreads }
}

/** What the hidden heat-test settings offer: rates that are whole numbers of frames at 60 fps, 0 for no cap. */
val PREVIEW_CHOICES_PER_SEC: List<Int> = listOf(15, 20, 30, 0)
val DETECT_CHOICES_PER_SEC: List<Int> = listOf(12, 15, 20, 0)
val THREAD_CHOICES: List<Int> = listOf(1, 2, 3, 4)
const val DEFAULT_PREVIEW_PER_SEC = 30

/** The preview's cap while the detector rests. */
const val REST_PREVIEW_PER_SEC = 20

/** The most preview pictures per second now, 0 for no cap. */
fun previewCap(
    prefs: AppPrefs,
    resting: Boolean,
): Int = if (resting && prefs.previewPerSec > 0) minOf(prefs.previewPerSec, REST_PREVIEW_PER_SEC) else prefs.previewPerSec

/** The beep delay slider's range and step, in milliseconds. */
const val MAX_BEEP_DELAY_MS = 250
const val BEEP_DELAY_STEP_MS = 10

/** Covers most peaks found late, from the boxes. */
const val DEFAULT_BEEP_DELAY_MS = 150

/** The countdown lengths on offer, in seconds. */
val COUNTDOWN_CHOICES_S: List<Int> = listOf(3, 5, 10)
const val DEFAULT_COUNTDOWN_S = 5
