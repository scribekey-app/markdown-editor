// TextFieldBuffer.changes is still experimental: it is the only way to ask what the keystroke that
// just landed actually was, which is the whole question this file answers.
@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package app.scribekey.markdown.editor

import app.scribekey.markdown.listContinuation
import app.scribekey.markdown.listMarkerBackspace
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldBuffer
import androidx.compose.ui.text.TextRange

/**
 * Runs [listContinuation] on the keystroke that inserts a newline, and [listMarkerBackspace] on the
 * one that deletes a character.
 *
 * It is an [InputTransformation] rather than a key handler because the marker has to be part of the
 * same change as the newline: one undo entry, one autosave snapshot, and no frame in which the new
 * line exists without its bullet. A hardware enter key, the IME's own return key and a pasted
 * newline all arrive here the same way.
 *
 * Anything that is not exactly one collapsed insertion of one newline is left alone — a paste of
 * several lines, a replaced selection, an IME composition — because outside that case there is no
 * single "the line the user pressed enter on" to read.
 */
internal object ListContinuationTransformation : InputTransformation {
    override fun TextFieldBuffer.transformInput() {
        val edit = newlineCaret()?.let { listContinuation(originalText, it) }
            ?: deletedCharacter()?.let { listMarkerBackspace(originalText, it.toSourceRange()) }
            ?: return
        replace(edit.start, edit.end, edit.replacement)
        selection = edit.selection.toTextRange()
    }
}

/** The one character this change deleted and nothing else, or null. */
private fun TextFieldBuffer.deletedCharacter(): TextRange? {
    if (changes.changeCount != 1) return null
    return changes.getOriginalRange(0).takeIf { it.length == 1 && changes.getRange(0).collapsed }
}

/** Where the cursor was when this change inserted one newline and nothing else, or null. */
private fun TextFieldBuffer.newlineCaret(): Int? {
    if (changes.changeCount != 1) return null
    val inserted = changes.getRange(0)
    val replaced = changes.getOriginalRange(0)
    val typedNewline = replaced.collapsed &&
        inserted.length == 1 &&
        asCharSequence()[inserted.min] == '\n'
    return replaced.min.takeIf { typedNewline }
}
