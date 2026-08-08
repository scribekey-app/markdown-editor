package app.scribekey.ui.home.editor

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextLayoutResult

/** Observes checkbox taps without taking ordinary caret movement away from the text field. */
internal fun Modifier.taskCheckboxTaps(
    textState: TextFieldState,
    layoutResult: () -> TextLayoutResult?,
    onFormat: (TextEdit) -> Unit,
): Modifier = pointerInput(textState, onFormat) {
    awaitEachGesture {
        val down = awaitFirstDown(
            requireUnconsumed = false,
            pass = PointerEventPass.Initial,
        )
        val source = textState.text.toString()
        val selection = textState.selection
        val drawnOffset = layoutResult()?.getOffsetForPosition(down.position)
        val edit = drawnOffset?.let { taskToggleAtDrawnOffset(source, selection, it) }
        if (edit != null) down.consume()
        val up = waitForUpOrCancellation(pass = PointerEventPass.Initial)
        val currentSource = textState.text.toString()
        val releaseOffset = up?.let { layoutResult()?.getOffsetForPosition(it.position) }
        val releaseEdit = if (edit == null || releaseOffset == null) {
            null
        } else {
            taskToggleOnRelease(source, edit, currentSource, textState.selection, releaseOffset)
        }
        if (releaseEdit != null && up != null) {
            up.consume()
            onFormat(releaseEdit)
        }
    }
}
