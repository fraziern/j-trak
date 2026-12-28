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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.jtrack.app.pipeline.LiveGame
import dev.jtrack.core.game.MIN_MARKS_FOR_SUGGESTION

/** 60% black: the picture shows through, and white text stays readable (over 4.5 to 1) even on a white wall. */
private val CARD_COLOR = Color(0x99000000)
private val CARD_SHAPE = RoundedCornerShape(20.dp)

/** The look of the cards over the picture (the round summary, the camera access card). */
internal fun Modifier.translucentCard(): Modifier =
    clip(CARD_SHAPE).background(CARD_COLOR).border(1.dp, Color.White.copy(alpha = 0.25f), CARD_SHAPE)

private val PILL_COLOR = Color(0xB8000000)
private val PILL_SHAPE = RoundedCornerShape(30.dp)
private val SOFT_WHITE = Color(0xFFC4C4C4)

/**
 * The setup, one step at a time, as a camera app gives its hints: a single line low on the picture, spoken in more words
 * when spoken cues are on. Only the first step has a button here; the others wait for the throws or for the controls'
 * own buttons, which [ButtonPointer] marks. What the targets do is shown on the picture itself (`TutorialMarks.kt`).
 */
@Composable
internal fun Tutorial(
    game: LiveGame,
    step: WizardStep,
    editing: Boolean,
    throws: Int,
    textScale: Float,
    onPropped: () -> Unit,
    skip: () -> Unit,
    modifier: Modifier,
) {
    LaunchedEffect(step) { game.speak(if (step == WizardStep.PROP) "Tutorial. ${step.say}" else step.say) }
    BoxWithConstraints(modifier) {
        TutorialHint(step, editing, throws, textScale, narrow = maxWidth < NARROW_HINT * textScale, onPropped, skip)
    }
}

/** [narrow] (split screen, or large text) puts the buttons under the line. */
@Composable
internal fun TutorialHint(
    step: WizardStep,
    editing: Boolean,
    throws: Int,
    textScale: Float,
    narrow: Boolean,
    onPropped: () -> Unit,
    skip: () -> Unit,
) {
    val shape = Modifier.clip(PILL_SHAPE).background(PILL_COLOR)
    if (narrow) {
        Column(
            shape.verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 4.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            HintLine(step, editing, throws, textScale, Modifier)
            Row(horizontalArrangement = Arrangement.spacedBy(GAP), verticalAlignment = Alignment.CenterVertically) {
                HintButtons(step, textScale, onPropped, skip)
            }
        }
    } else {
        Row(
            shape.padding(start = 22.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            HintLine(step, editing, throws, textScale, Modifier.weight(1f, fill = false).padding(end = GAP))
            HintButtons(step, textScale, onPropped, skip)
        }
    }
}

@Composable
private fun HintLine(
    step: WizardStep,
    editing: Boolean,
    throws: Int,
    textScale: Float,
    modifier: Modifier,
) {
    val count = WizardStep.entries.size
    val thrown = if (step == WizardStep.THROW) " $throws of $MIN_MARKS_FOR_SUGGESTION throws." else ""
    // For TalkBack one text, with what the marks on the picture say.
    val description = "Tutorial, step ${step.ordinal + 1} of $count. ${sayOf(step, editing)}$thrown"
    Row(
        modifier.clearAndSetSemantics { contentDescription = description },
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        when (step) {
            WizardStep.THROW -> Dots(MIN_MARKS_FOR_SUGGESTION, throws)
            WizardStep.SUGGEST -> Icon(ControlIcons.Suggest, null, Modifier.size(22.dp), Color.White)
            WizardStep.ADJUST -> Icon(ControlIcons.Edit, null, Modifier.size(22.dp), Color.White)
            WizardStep.PROP, WizardStep.START -> Unit
        }
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                hintOf(step, editing),
                color = Color.White,
                fontSize = 18.sp * textScale,
                lineHeight = 22.sp * textScale,
                fontWeight = FontWeight.Medium,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                repeat(count) { i ->
                    val color = if (i <= step.ordinal) Color.White else Color.White.copy(alpha = 0.35f)
                    Box(Modifier.size(22.dp, 3.dp).background(color, CircleShape))
                }
            }
        }
    }
}

@Composable
private fun HintButtons(
    step: WizardStep,
    textScale: Float,
    onPropped: () -> Unit,
    skip: () -> Unit,
) {
    if (step == WizardStep.PROP) {
        Button(
            onClick = onPropped,
            colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color.Black),
            modifier = Modifier.heightIn(min = TOUCH_MIN),
        ) { Text("Ready", fontSize = 16.sp * textScale, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false) }
    }
    TextButton(
        onClick = skip,
        modifier = Modifier.heightIn(min = TOUCH_MIN).semantics { contentDescription = "Skip tutorial" },
    ) {
        Text(
            "Skip",
            color = SOFT_WHITE,
            fontSize = 15.sp * textScale,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.clearAndSetSemantics {}, // the description says it
        )
    }
}

/** [done] of [count] dots filled. */
@Composable
private fun Dots(
    count: Int,
    done: Int,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        repeat(count) { i ->
            val dot = Modifier.size(10.dp)
            Box(if (i < done) dot.background(Color.White, CircleShape) else dot.border(1.5.dp, SOFT_WHITE, CircleShape))
        }
    }
}

/**
 * Marks one of the controls: a thin white line around [button] (root pixels) that fades in and out. [corner] and
 * [outset]: to fit the button's own shape. Only drawn, so touches reach the button.
 */
@Composable
internal fun ButtonPointer(
    button: Rect,
    corner: Dp,
    outset: Dp,
) {
    val alpha =
        rememberInfiniteTransition(label = "pointer").animateFloat(
            initialValue = 1f,
            targetValue = 0.4f,
            animationSpec = infiniteRepeatable(tween(PULSE_MS), RepeatMode.Reverse),
            label = "line",
        )
    var origin by remember { mutableStateOf(Offset.Zero) }
    Canvas(Modifier.fillMaxSize().onGloballyPositioned { origin = it.positionInRoot() }) {
        val line = 2.dp.toPx()
        // Whole also around a button at the screen's edge.
        val screen = Rect(Offset.Zero, size).deflate(line / 2)
        val ring = button.translate(-origin.x, -origin.y).inflate(outset.toPx()).intersect(screen)
        drawRoundRect(
            Color.White,
            ring.topLeft,
            ring.size,
            CornerRadius((corner + outset).toPx()),
            Stroke(width = line),
            alpha = alpha.value,
        )
    }
}

private const val PULSE_MS = 900

/** The narrowest hint, at normal text size, with room for the buttons beside the line. */
private val NARROW_HINT = 520.dp
