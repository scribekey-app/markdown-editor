// The Document reader's one pointer detector over a Markdown part: a tap on a drawn box ticks it,
// and a long press on a bullet or a box drags its item. Everything else is left to the
// SelectionContainer around it.

package app.scribekey.markdown.editor

import app.scribekey.markdown.MarkdownDocument
import app.scribekey.markdown.MarkerRewrite
import app.scribekey.markdown.SourceRange
import app.scribekey.markdown.TextEdit
import app.scribekey.markdown.moveListItem
import app.scribekey.markdown.taskToggleAtDrawnOffset
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** While reading, a tap on an item's first letters ticks its box; while editing it places the cursor. */
fun taskBoxReach(editing: Boolean, style: EditorStyle): Dp =
    if (editing) Dp.Hairline else style.taskBoxReachDp.dp

/**
 * The tick for a box drawn at [drawnOffset] in one part of a Document, whose text is [partText] and
 * which starts at [partStart] in the whole source: the part's own edit, shifted into the source's
 * coordinates. Read-only presentation, so markers are drawn on every line. [startsNote] is false
 * when the part is not the note's start, so it has no frontmatter.
 */
fun readerTaskToggle(partText: String, partStart: Int, drawnOffset: Int, startsNote: Boolean): TextEdit? =
    taskToggleAtDrawnOffset(partText, SourceRange(0), drawnOffset, editing = false, startsNote = startsNote)
        ?.let { it.copy(start = it.start + partStart, end = it.end + partStart) }

/** [readerTaskToggle] over a pre-parsed [document] and precomputed [rewrites]. */
fun readerTaskToggle(
    partText: String,
    document: MarkdownDocument,
    rewrites: List<MarkerRewrite>,
    partStart: Int,
    drawnOffset: Int,
): TextEdit? = taskToggleAtDrawnOffset(partText, document, rewrites, SourceRange(0), drawnOffset)
    ?.let { it.copy(start = it.start + partStart, end = it.end + partStart) }

/**
 * One gesture detector for a reader part. A down on a bullet or a box is consumed: a tap on a box
 * ticks it on a release over the same box, and a long press drags the item to a sibling's place.
 * Any other down is left alone, so selection keeps working. Keyed on [partText], so a change of text
 * under the finger cancels the gesture rather than acting on an item that moved.
 */
internal fun Modifier.readerTaskGestures(
    partText: String,
    partStart: Int,
    startsNote: Boolean,
    layout: () -> TextLayoutResult?,
    onEdit: (TextEdit) -> Unit,
    drag: ListItemDrag,
    style: EditorStyle,
): Modifier = pointerInput(partText, partStart, startsNote, onEdit) {
    val reach = taskBoxReach(editing = false, style).toPx()
    val snapshot = ReaderGestureSnapshot.create(partText, partStart, startsNote)
    val toSource = snapshot::toSource
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        // The box is at the line's start, so a tap up to [reach] to its right is looked up as one on it.
        val toggleAt = { at: Offset ->
            listOf(at, at.copy(x = (at.x - reach).coerceAtLeast(0f))).firstNotNullOfOrNull { point ->
                layout()?.getOffsetForPosition(point)?.let(snapshot::taskToggleAt)
            }
        }
        val edit = toggleAt(down.position)
        val glyph = layout()?.let {
            snapshot.listGlyphLineAt(it.getOffsetForPosition(down.position))?.start
        }
        val item = glyph ?: edit?.let { it.start - partStart }
        // A down off a glyph belongs to selection.
        if (item == null) return@awaitEachGesture
        down.consume()
        // Only the glyph itself drags; a press within the reach beside it is a tap.
        val press = awaitGlyphPress(down, drag, draggable = glyph != null) { at ->
            layout()?.let { dropLineAt(partText, item, it, toSource, at.y, startsNote) }
        }
        when (press) {
            // Revalidated on release: the same box under the finger.
            is GlyphPress.Tap -> if (edit != null && toggleAt(press.up.position) == edit) {
                press.up.consume()
                onEdit(edit)
            }
            is GlyphPress.Drop -> moveListItem(partText, SourceRange(0), item, press.by, startsNote)
                ?.let { onEdit(it.copy(start = it.start + partStart, end = it.end + partStart)) }
            null -> Unit
        }
    }
}.listItemDropLine(drag)

/**
 * One Markdown part of a Document as presented. With [onEdit], a tap on a box ticks it and TalkBack
 * offers each item's Check and Move actions; without one it is plain text. [startsNote] is true only
 * for the part that starts the note, the one place frontmatter can be.
 */
@Composable
internal fun ReaderPartText(
    source: String,
    partStart: Int,
    partText: String,
    startsNote: Boolean,
    style: TextStyle,
    color: Color,
    onEdit: ((TextEdit) -> Unit)?,
    editorStyle: EditorStyle,
    modifier: Modifier = Modifier,
) {
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    val interactive = if (onEdit == null) {
        Modifier
    } else {
        val labels = editorStyle.labels
        val actions = remember(source, partStart, partText, labels) {
            listItemActions(source, partStart, partStart + partText.length, TextRange.Zero, labels)
        }
        val drag = rememberListItemDrag(editorStyle)
        Modifier.readerTaskGestures(partText, partStart, startsNote, { layout }, onEdit, drag, editorStyle)
            .listItemActions(actions, onEdit)
    }
    val quotes = remember(partText, startsNote, editorStyle.quote) { readerQuotes(partText, startsNote, editorStyle) }
    Text(
        markdownPresentationThemed(AnnotatedString(partText), startsNote, editorStyle.quoteColor),
        modifier.then(interactive).quoteBars(editorStyle, { layout }, { quotes }),
        color = color,
        style = style,
        onTextLayout = { layout = it },
    )
}
