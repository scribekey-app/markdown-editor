package app.scribekey.markdown.editor

import app.scribekey.markdown.sourceOffsetAtDrawn
import app.scribekey.markdown.listGlyphLineAt
import app.scribekey.markdown.moveListItem
import app.scribekey.markdown.BlockKind
import app.scribekey.markdown.MarkdownLine
import app.scribekey.markdown.MarkerRewrite
import app.scribekey.markdown.parseMarkdown
import app.scribekey.markdown.TextEdit
import app.scribekey.markdown.collapsedLinkUrlAtDrawnOffset
import app.scribekey.markdown.markerRewrites
import app.scribekey.markdown.taskToggleAtDrawnOffset
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange

/**
 * Observes checkbox taps and list drags without taking ordinary caret movement away from the text
 * field. [editing] and [slots] say what the field drew: which markers it showed, and where it
 * inserted card slots, which the drawn offset is taken back out of before it is matched to an item.
 *
 * A down on a bullet or a box is consumed, so the field's own long press cannot select the glyph: a
 * tap on a box ticks it, a tap on a bullet places the caret as the field would have, and a long
 * press drags the item. [drag] also says how far past a box a tap still ticks it.
 */
fun Modifier.taskCheckboxTaps(
    textState: TextFieldState,
    layoutResult: () -> TextLayoutResult?,
    onFormat: (TextEdit) -> Unit,
    editing: () -> Boolean = { true },
    slots: () -> List<Pair<Int, InlineMark>> = { emptyList() },
    drag: ListItemDrag,
    onLinkClick: ((String) -> Unit)? = null,
): Modifier = pointerInput(textState, onFormat, onLinkClick) {
    awaitEachGesture {
        val down = awaitFirstDown(
            requireUnconsumed = false,
            pass = PointerEventPass.Initial,
        )
        val source = textState.text.toString()
        val selection = textState.selection
        val diagrams = drag.diagrams(source)
        val drawnAt = { at: Offset -> layoutResult()?.getOffsetForPosition(at)?.let { withoutSlots(it, slots()) } }
        // The box is at the line's start, so a tap up to the reach to its right is looked up as one on it.
        val toggleAt = { at: Offset ->
            listOf(at, at.copy(x = (at.x - drag.reach.toPx()).coerceAtLeast(0f))).firstNotNullOfOrNull { point ->
                drawnAt(point)?.let {
                    taskToggleAtDrawnOffset(source, selection.toSourceRange(), it, editing(), diagrams.asRewrites())
                }
            }
        }
        val edit = toggleAt(down.position)
        val glyph = drawnAt(down.position)?.let {
            listGlyphLineAt(source, it, editing(), selection.toSourceRange(), diagrams.asRewrites())
        }
        val item = glyph ?: edit?.let { parseMarkdown(source).lineAt(it.start) }
        if (item == null) {
            val lookup = CollapsedLinkLookup(source, selection, editing = false, slots(), diagrams.asRewrites())
            awaitCollapsedLinkTap(
                down = down,
                source = source,
                textState = textState,
                linkAt = { lookup.urlAt(layoutResult(), it) },
                onLinkClick = onLinkClick,
                readOnly = shouldInterceptCollapsedLinkTap(drag.editable, editing()),
            )
            return@awaitEachGesture
        }
        down.consume()
        val rewrites = markerRewrites(source, selection.toSourceRange(), editing(), diagrams.asRewrites())
        val toSource = { drawn: Int -> sourceOffsetAtDrawn(rewrites, withoutSlots(drawn, slots())) }
        // Only the glyph itself drags; a press within the reach beside it is a tap, as it always was.
        val press = awaitGlyphPress(down, drag, draggable = glyph != null) { at ->
            layoutResult()?.takeIf { textState.text.toString() == source }
                ?.let { dropLineAt(source, item.start, it, toSource, at.y) }
        }
        // Revalidated on release: the same item, in text nothing has changed under the finger.
        if (press == null || textState.text.toString() != source) return@awaitEachGesture
        when (press) {
            is GlyphPress.Drop ->
                moveListItem(source, textState.selection.toSourceRange(), item.start, press.by)?.let(onFormat)
            is GlyphPress.Tap -> {
                press.up.consume()
                val releaseEdit = edit?.takeIf { toggleAt(press.up.position) == it }
                when {
                    releaseEdit != null -> onFormat(releaseEdit)
                    edit == null -> drag.placeCaret(textState, tapCaret(item, drawnAt(press.up.position), toSource))
                }
            }
        }
    }
}.listItemDropLine(drag)

/**
 * Where the caret goes for a tap on [item]'s glyph, which the consumed down took from the field. A
 * bullet's goes after the marker, as a typing caret does, so the line's syntax stays hidden; a number
 * is drawn as written, so its tap lands where it was drawn, [tapped], to edit the number itself.
 */
private fun tapCaret(item: MarkdownLine, tapped: Int?, toSource: (Int) -> Int): Int =
    if (item.kind == BlockKind.Bullet || tapped == null) item.markerEnd else toSource(tapped)

/** A drawn offset with the card slots before it taken out: its place in the rewritten text. */
fun withoutSlots(drawn: Int, slots: List<Pair<Int, InlineMark>>): Int =
    drawn - slots.sumOf { (at, mark) -> if (at < drawn) minOf(mark.glyph.length, drawn - at) else 0 }

/** Collapsed links open on a single tap only while the field is in read-only mode. */
internal fun shouldInterceptCollapsedLinkTap(editable: Boolean, editing: Boolean): Boolean =
    !editable && !editing

private data class CollapsedLinkLookup(
    val source: String,
    val selection: TextRange,
    val editing: Boolean,
    val slots: List<Pair<Int, InlineMark>>,
    val diagrams: List<MarkerRewrite>,
) {
    fun urlAt(layout: TextLayoutResult?, at: Offset): String? =
        drawnOffsetInBounds(layout, at, slots)?.let { drawn ->
            collapsedLinkUrlAtDrawnOffset(
                source = source,
                selection = selection.toSourceRange(),
                drawnOffset = drawn,
                editing = editing,
                diagrams = diagrams,
            )
        }
}

private fun drawnOffsetInBounds(
    layout: TextLayoutResult?,
    at: Offset,
    slots: List<Pair<Int, InlineMark>>,
): Int? = layout?.let { resolved ->
    val line = resolved.getLineForVerticalPosition(at.y)
    val withinY = at.y in resolved.getLineTop(line)..resolved.getLineBottom(line)
    val withinX = at.x in resolved.getLineLeft(line)..resolved.getLineRight(line)
    if (withinY && withinX) withoutSlots(resolved.getOffsetForPosition(at), slots) else null
}

private suspend fun AwaitPointerEventScope.awaitCollapsedLinkTap(
    down: PointerInputChange,
    source: String,
    textState: TextFieldState,
    linkAt: (Offset) -> String?,
    onLinkClick: ((String) -> Unit)?,
    readOnly: Boolean,
) {
    val handler = onLinkClick?.takeIf { readOnly } ?: return
    val linkUrl = linkAt(down.position) ?: return
    val slop = viewConfiguration.touchSlop
    var tracking = true
    while (tracking) {
        val event = awaitPointerEvent(PointerEventPass.Initial)
        val change = event.changes.firstOrNull { it.id == down.id }
        if (change == null || !change.pressed) {
            val up = change?.takeIf { isWithinTapSlop(it, down.position, slop) }
            if (up != null && textState.text.toString() == source && linkAt(up.position) == linkUrl) {
                up.consume()
                handler(linkUrl)
            }
            tracking = false
        } else if (event.changes.size > 1 || (change.position - down.position).getDistance() > slop) {
            tracking = false
        }
    }
}

private fun isWithinTapSlop(
    change: PointerInputChange,
    downPosition: Offset,
    slop: Float,
): Boolean = change.changedToUpIgnoreConsumed() && (change.position - downPosition).getDistance() <= slop
