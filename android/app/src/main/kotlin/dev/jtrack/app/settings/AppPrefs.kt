package dev.jtrack.app.settings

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
)
