package dev.jtrack.app.ui

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.jtrack.app.pipeline.LiveGame
import dev.jtrack.core.game.MIN_MARKS_FOR_SUGGESTION
import kotlin.math.roundToInt

/** The tutorial's purple, which no control has, so what it points at stands out. */
private val ACCENT = Color(0xFFD0BCFF)
private val ON_ACCENT = Color(0xFF381E72)

/** 60% black: the picture shows through, and white text stays readable (over 4.5 to 1) even on a white wall. */
private val CARD_COLOR = Color(0x99000000)
private val CARD_SHAPE = RoundedCornerShape(20.dp)

/** The look of the cards over the picture (the tutorial, the round summary). */
internal fun Modifier.translucentCard(): Modifier =
    clip(CARD_SHAPE).background(CARD_COLOR).border(1.dp, Color.White.copy(alpha = 0.25f), CARD_SHAPE)

/**
 * The setup, one step at a time for a propped phone: big text, spoken when spoken cues are on. Only the first step has
 * a button here; the others wait for the throws or for the rail's own buttons, which [ButtonPointer] points at.
 */
@Composable
internal fun Tutorial(
    game: LiveGame,
    step: WizardStep,
    throws: Int,
    textScale: Float,
    onPropped: () -> Unit,
    skip: () -> Unit,
    modifier: Modifier,
) {
    LaunchedEffect(step) { game.speak(if (step == WizardStep.PROP) "Tutorial. ${step.say}" else step.say) }
    BoxWithConstraints(modifier.widthIn(max = 620.dp)) {
        TutorialCard(step, throws, textScale, narrow = maxWidth < NARROW_CARD * textScale, onPropped, skip)
    }
}

/** [narrow] (split screen, or large text) leaves out the dots, which the text repeats, and puts the button below. */
@Composable
internal fun TutorialCard(
    step: WizardStep,
    throws: Int,
    textScale: Float,
    narrow: Boolean,
    onPropped: () -> Unit,
    skip: () -> Unit,
) {
    Column(
        Modifier
            .translucentCard()
            .verticalScroll(rememberScrollState())
            .padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 16.dp),
    ) {
        Header(step, textScale, narrow, skip)
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (!narrow) {
                Box(Modifier.size(56.dp).background(ACCENT, CircleShape), contentAlignment = Alignment.Center) {
                    Icon(iconOf(step), contentDescription = null, tint = ON_ACCENT, modifier = Modifier.size(32.dp))
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(step.say, color = Color.White, fontSize = 24.sp * textScale, fontWeight = FontWeight.Bold)
                Text(step.detail, color = Color.White, fontSize = 15.sp * textScale)
                if (step == WizardStep.THROW) ThrowCount(throws, textScale)
            }
            if (step == WizardStep.PROP && !narrow) StepButton("Ready", onPropped)
        }
        if (step == WizardStep.PROP && narrow) StepButton("Ready", onPropped)
    }
}

/** Says that this is the tutorial, and how far along it is. */
@Composable
private fun Header(
    step: WizardStep,
    textScale: Float,
    narrow: Boolean,
    skip: () -> Unit,
) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        if (!narrow) {
            Text(
                "TUTORIAL",
                color = ON_ACCENT,
                fontSize = 13.sp * textScale,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.background(ACCENT, CircleShape).padding(horizontal = 10.dp, vertical = 2.dp),
            )
        }
        if (!narrow) Dots(WizardStep.entries.size, step.ordinal + 1)
        Text(
            "Step ${step.ordinal + 1} of ${WizardStep.entries.size}",
            color = Color.White,
            fontSize = 14.sp * textScale,
            modifier = Modifier.weight(1f),
        )
        TextButton(onClick = skip, modifier = Modifier.heightIn(min = TOUCH_MIN)) { Text("Skip tutorial", color = Color.White) }
    }
}

@Composable
private fun ThrowCount(
    throws: Int,
    textScale: Float,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(GAP), verticalAlignment = Alignment.CenterVertically) {
        Dots(MIN_MARKS_FOR_SUGGESTION, throws)
        Text("$throws of $MIN_MARKS_FOR_SUGGESTION throws", color = ACCENT, fontSize = 15.sp * textScale, fontWeight = FontWeight.Bold)
    }
}

/** [done] of [count] dots filled. The text beside them says the same, so TalkBack needs nothing here. */
@Composable
private fun Dots(
    count: Int,
    done: Int,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        repeat(count) { i ->
            val dot = Modifier.size(10.dp)
            Box(if (i < done) dot.background(ACCENT, CircleShape) else dot.border(1.5.dp, Color.White, CircleShape))
        }
    }
}

@Composable
private fun StepButton(
    text: String,
    onClick: () -> Unit,
) {
    Button(
        onClick = onClick,
        colors = ButtonDefaults.buttonColors(containerColor = ACCENT, contentColor = ON_ACCENT),
        modifier = Modifier.heightIn(min = ROW_MIN),
    ) { Text(text, fontSize = 20.sp, fontWeight = FontWeight.Bold) }
}

private fun iconOf(step: WizardStep) =
    when (step) {
        WizardStep.PROP -> Icons.Default.Person
        WizardStep.THROW -> Icons.Default.Place
        WizardStep.SUGGEST -> ControlIcons.Suggest
        WizardStep.ADJUST -> ControlIcons.Edit
        WizardStep.START -> Icons.Default.PlayArrow
    }

/**
 * Shows where one of the controls is: a pulsing ring around [button] (root pixels) and a label with the button's
 * [icon], to its left, or [below] it when the controls are under the picture. Only drawn, so touches reach the button.
 */
@Composable
internal fun ButtonPointer(
    button: Rect,
    icon: ImageVector,
    text: String,
    below: Boolean,
) {
    val pulse by rememberInfiniteTransition(label = "pointer").animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(PULSE_MS), RepeatMode.Reverse),
        label = "ring",
    )
    var origin by remember { mutableStateOf(Offset.Zero) }
    Box(Modifier.fillMaxSize().onGloballyPositioned { origin = it.positionInRoot() }) {
        Canvas(Modifier.fillMaxSize()) {
            val ring = button.translate(-origin.x, -origin.y).inflate((3.dp + 5.dp * pulse).toPx())
            drawRoundRect(ACCENT, ring.topLeft, ring.size, CornerRadius(24.dp.toPx()), style = Stroke(width = 4.dp.toPx()))
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier =
                Modifier
                    .layout { measurable, constraints ->
                        val label = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0))
                        val at = button.translate(-origin.x, -origin.y)
                        val gapPx = 14.dp.toPx()
                        val x = if (below) at.center.x - label.width / 2 else at.left - gapPx - label.width
                        val y = if (below) at.bottom + gapPx else at.center.y - label.height / 2
                        // On the screen, for a button near its edge.
                        val maxX = (constraints.maxWidth - label.width).coerceAtLeast(0).toFloat()
                        val maxY = (constraints.maxHeight - label.height).coerceAtLeast(0).toFloat()
                        layout(
                            constraints.maxWidth,
                            constraints.maxHeight,
                        ) { label.place(x.coerceIn(0f, maxX).roundToInt(), y.coerceIn(0f, maxY).roundToInt()) }
                    }.background(ACCENT, CircleShape)
                    .padding(horizontal = 12.dp, vertical = 6.dp),
        ) {
            Icon(icon, contentDescription = null, tint = ON_ACCENT, modifier = Modifier.size(20.dp))
            Text(text, color = ON_ACCENT, fontSize = 15.sp, fontWeight = FontWeight.Bold)
        }
    }
}

private const val PULSE_MS = 700

/** The narrowest card, at normal text size, with room for the dots and a button beside the text. */
private val NARROW_CARD = 440.dp
