package dev.jtrack.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow

/**
 * The flow's value as screen state, always received on the main thread. In the app that is so anyway; but Compose's test
 * rule receives values on the thread that sends them, here the preview's and the HUD's, and then handles screen changes
 * there while the main thread draws ("performMeasureAndLayout called during measure layout").
 */
@Composable
internal fun <T> StateFlow<T>.collectOnMain(): State<T> = collectAsStateWithLifecycle(context = Dispatchers.Main.immediate)
