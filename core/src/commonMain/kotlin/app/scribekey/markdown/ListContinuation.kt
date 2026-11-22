// TextFieldBuffer.changes is still experimental: it is the only way to ask what the keystroke that
// just landed actually was, which is the whole question this file answers.
@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package app.scribekey.ui.home.editor

import app.scribekey.markdown.SourceRange
import app.scribekey.markdown.BlockKind
import app.scribekey.markdown.MarkdownLine
import app.scribekey.markdown.parseMarkdown
import app.scribekey.markdown.parseMarkdownLines
import app.scribekey.markdown.blockMarker
import app.scribekey.markdown.TextEdit
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldBuffer
import androidx.compose.ui.text.TextRange

/**
 * What pressing enter does inside a list.
 *
 * Given the text as it stood *before* the newline was typed and where the cursor was, this returns
 * the follow-up splice in coordinates of the text as it stands *after* it — offsets before the
 * cursor are untouched by inserting one character, so the two coordinate spaces only differ past
 * the caret.
 *
 * Two rules, and the second is why the first is bearable:
 *  - Enter on a list line with content carries the marker onto the new line.
 *  - Enter on a list line that is *only* a marker takes the marker away instead. That is the way
 *    out of a list, and it is the same key that got you into the next item — so ending a list needs
 *    no toolbar trip and no marker to delete by hand.
 *
 * A numbered continuation counts one past the line it came from and does not renumber what follows.
 * Inserting in the middle of a list therefore leaves the numbers below it stale until the numbered
 * control is pressed over them, which renumbers from one. Rewriting lines the user did not touch is
 * the worse of the two, and markdown renderers number by position anyway.
 */
internal fun listContinuation(before: CharSequence, caret: Int): TextEdit? {
    val line = parseMarkdown(before).lineAt(caret)
    val inList = line.kind == BlockKind.Bullet ||
        line.kind == BlockKind.Numbered ||
        line.kind == BlockKind.Task
    // A cursor inside the marker itself is not in the item's text; enter there just breaks the line.
    if (!inList || caret < line.markerEnd) return null
    val prefix = before.subSequence(line.start, line.markerEnd).toString()
    val newLineStart = caret + 1
    return if (line.markerEnd == line.end) {
        // The empty item, marker and all, plus the newline that would have started another one. The
        // cursor lands where the marker was, on a body line, with the list closed above it.
        TextEdit(start = line.start, end = newLineStart, replacement = "", selection = SourceRange(line.start))
    } else {
        val marker = continuationMarker(line, prefix)
        TextEdit(
            start = newLineStart,
            end = newLineStart,
            replacement = marker,
            selection = SourceRange(newLineStart + marker.length),
        )
    }
}

/**
 * Numbers are rewritten so the next item counts on, and a checklist item always starts the next box
 * empty — a ticked item does not mean the one after it is done. Bullets keep the line's own
 * character and spacing, so a document written with `*` does not gain a stray `-` halfway down.
 * Either way the new item is indented like the one it came from.
 */
private fun continuationMarker(line: MarkdownLine, prefix: String): String {
    val indent = prefix.takeWhile { it == ' ' || it == '\t' }
    return when (line.kind) {
        BlockKind.Numbered -> indent + blockMarker(BlockKind.Numbered, line.level + 1)
        BlockKind.Task -> indent + blockMarker(BlockKind.Task, 0)
        else -> prefix
    }
}

/**
 * What backspace does at the start of a list item's text: the marker goes, whole, and the line is
 * body text. The marker is drawn as one symbol there, so deleting one of its characters would leave
 * the rest spelled out (`- [ ]todo`).
 *
 * [deleted] is the one character the keystroke removed, in [before]'s coordinates; the splice is in
 * the coordinates of the text after it. Indentation stays.
 */
internal fun listMarkerBackspace(before: CharSequence, deleted: TextRange): TextEdit? {
    val line = parseMarkdownLines(before, deleted.max, deleted.max).lineAt(deleted.max)
    val inList = line.kind == BlockKind.Bullet ||
        line.kind == BlockKind.Numbered ||
        line.kind == BlockKind.Task
    if (!inList || deleted.length != 1 || deleted.max != line.markerEnd) return null
    val start = line.start + line.indent
    return TextEdit(start = start, end = deleted.min, replacement = "", selection = SourceRange(start))
}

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
            ?: deletedCharacter()?.let { listMarkerBackspace(originalText, it) }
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
