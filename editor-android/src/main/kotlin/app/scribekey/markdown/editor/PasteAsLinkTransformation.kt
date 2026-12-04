// TextFieldBuffer.changes is still experimental; see ListContinuationTransformation.
@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package app.scribekey.markdown.editor

import app.scribekey.markdown.pasteAsLink
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldBuffer

/**
 * Runs [pasteAsLink] on the change that replaces the whole selection in one go, as a paste does, so
 * the link is part of that change: one undo takes it back to the selected words (#2123).
 *
 * A keystroke over a selection replaces it with one character, which is never a web address, so
 * typing an address by hand stays plain text.
 */
internal object PasteAsLinkTransformation : InputTransformation {
    override fun TextFieldBuffer.transformInput() {
        val selection = originalSelection
        val replacesSelection = changes.changeCount == 1 &&
            changes.getOriginalRange(0).let { it.min == selection.min && it.max == selection.max }
        if (!replacesSelection) return
        val inserted = changes.getRange(0)
        val pasted = asCharSequence().subSequence(inserted.min, inserted.max).toString()
        val edit = pasteAsLink(originalText.toString(), selection.toSourceRange(), pasted) ?: return
        // The link replaces the same selection the paste did, so it goes where the paste landed.
        replace(inserted.min, inserted.max, edit.replacement)
        this.selection = edit.selection.toTextRange()
    }
}
