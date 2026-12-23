package dev.jtrack.app.settings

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
    val beepDelayMs: Int = 0,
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
    /** The charts the history shows; may be empty. */
    val historyCharts: Set<HistoryChartId> = DEFAULT_HISTORY_CHARTS,
    /** Each round's card in the history has a small plot of its peaks. */
    val historyThumbnails: Boolean = true,
)

/** The beep delay slider's range and step, in milliseconds. */
const val MAX_BEEP_DELAY_MS = 250
const val BEEP_DELAY_STEP_MS = 10

/** The countdown lengths on offer, in seconds. */
val COUNTDOWN_CHOICES_S: List<Int> = listOf(3, 5, 10)
const val DEFAULT_COUNTDOWN_S = 5
