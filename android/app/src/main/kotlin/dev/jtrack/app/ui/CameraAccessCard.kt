package dev.jtrack.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.jtrack.app.CameraAccess

/**
 * In place of the picture while the app may not use the camera: why it needs it, and one button that asks for it or,
 * when the system no longer asks, opens the app's settings page. The history works without the camera.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CameraAccessCard(
    access: CameraAccess,
    ask: () -> Unit,
    openAppSettings: () -> Unit,
    openHistory: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val blocked = access == CameraAccess.BLOCKED
    Column(
        modifier
            .widthIn(max = 560.dp)
            .translucentCard()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        val title = if (access == CameraAccess.ASK) "J-Trak needs the camera" else "The camera is off for J-Trak"
        Text(title, color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
        Text("J-Trak watches the balls through the camera. Nothing leaves the phone.", color = Color.White, fontSize = 17.sp)
        if (blocked) {
            Text("To turn it on: open settings, then Permissions, then Camera.", color = Color.White, fontSize = 17.sp)
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(GAP)) {
            Button(onClick = if (blocked) openAppSettings else ask, modifier = Modifier.heightIn(min = ROW_MIN)) {
                val label =
                    when (access) {
                        CameraAccess.BLOCKED -> "Open settings"
                        CameraAccess.DENIED -> "Allow the camera"
                        CameraAccess.ASK, CameraAccess.GRANTED -> "Continue"
                    }
                Text(label, fontSize = 18.sp)
            }
            TextButton(onClick = openHistory, modifier = Modifier.heightIn(min = ROW_MIN)) {
                Text("Round history", color = Color.White, fontSize = 16.sp)
            }
        }
    }
}
