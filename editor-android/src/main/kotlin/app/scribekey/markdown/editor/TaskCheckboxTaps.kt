package app.scribekey.ui.home.editor

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Observes checkbox taps without taking ordinary caret movement away from the text field. [editing]
 * and [slots] say what the field drew: which markers it showed, and where it inserted card slots,
 * which the drawn offset is taken back out of before it is matched to a task.
 */
internal fun Modifier.taskCheckboxTaps(
    textState: TextFieldState,
    layoutResult: () -> TextLayoutResult?,
    onFormat: (TextEdit) -> Unit,
    editing: () -> Boolean = { true },
    slots: () -> List<Pair<Int, MomentMark>> = { emptyList() },
    /** How far past the box a tap still ticks it. Only where a tap on the text does nothing else. */
    reach: () -> Dp = { 0.dp },
): Modifier = pointerInput(textState, onFormat) {
    awaitEachGesture {
        val down = awaitFirstDown(
            requireUnconsumed = false,
            pass = PointerEventPass.Initial,
        )
        val source = textState.text.toString()
        // The box is at the line's start, so a tap up to [reach] to its right is looked up as one on it.
        val toggleAt = { at: Offset ->
            listOf(at, at.copy(x = (at.x - reach().toPx()).coerceAtLeast(0f))).firstNotNullOfOrNull { point ->
                layoutResult()?.getOffsetForPosition(point)
                    ?.let { taskToggleAtDrawnOffset(source, textState.selection, withoutSlots(it, slots()), editing()) }
            }
        }
        val edit = toggleAt(down.position)
        if (edit != null) down.consume()
        val up = waitForUpOrCancellation(pass = PointerEventPass.Initial)
        // Revalidated on release: the same box, in text nothing has changed under the finger.
        val releaseEdit = up?.takeIf { edit != null && textState.text.toString() == source }
            ?.let { toggleAt(it.position) }
            ?.takeIf { it == edit }
        if (releaseEdit != null && up != null) {
            up.consume()
            onFormat(releaseEdit)
        }
    }
}

/** A drawn offset with the card slots before it taken out: its place in the rewritten text. */
internal fun withoutSlots(drawn: Int, slots: List<Pair<Int, MomentMark>>): Int =
    drawn - slots.sumOf { (at, mark) -> if (at < drawn) minOf(mark.glyph.length, drawn - at) else 0 }

/** The glyph tap is a pointer gesture, so TalkBack ticks the caret's task through this action instead. */
internal fun Modifier.cursorTaskAction(edit: TextEdit?, label: String, onFormat: (TextEdit) -> Unit): Modifier =
    if (edit == null) {
        this
    } else {
        semantics {
            customActions = listOf(
                CustomAccessibilityAction(label) {
                    onFormat(edit)
                    true
                },
            )
        }
    }
