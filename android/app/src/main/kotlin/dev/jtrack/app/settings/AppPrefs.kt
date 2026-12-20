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
    /** The charts the history shows; may be empty. */
    val historyCharts: Set<HistoryChartId> = DEFAULT_HISTORY_CHARTS,
)

/** The countdown lengths on offer, in seconds. */
val COUNTDOWN_CHOICES_S: List<Int> = listOf(3, 5, 10)
const val DEFAULT_COUNTDOWN_S = 5
