// The input observers seam (#2091): each state of the field's text, as the host sees it change.
// Observing never writes; a host that wants to change the text does it through the field.

package app.scribekey.markdown.editor

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import app.scribekey.markdown.SourceRange

/** The field's text, its selection, whether the IME is still composing, and whether it has focus. */
internal data class EditorInput(
    val text: String,
    val selection: SourceRange,
    val composing: Boolean,
    val focused: Boolean,
)

internal fun interface EditorInputObserver {
    suspend fun onInput(input: EditorInput)
}

/**
 * Hands [observer] every distinct [EditorInput] of [state] while [key] stays the same. [focused] is
 * read with the text, so focus leaving is a change of its own.
 */
@Composable
internal fun ObserveEditorInput(
    key: Any,
    state: TextFieldState,
    focused: () -> Boolean,
    observer: EditorInputObserver,
) {
    LaunchedEffect(key) {
        snapshotFlow {
            EditorInput(
                text = state.text.toString(),
                selection = state.selection.toSourceRange(),
                composing = state.composition != null,
                focused = focused(),
            )
        }.collect { observer.onInput(it) }
    }
}
