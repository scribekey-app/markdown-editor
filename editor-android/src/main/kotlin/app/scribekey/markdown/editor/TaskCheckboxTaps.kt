package app.scribekey.markdown.editor

import app.scribekey.markdown.sourceOffsetAtDrawn
import app.scribekey.markdown.listGlyphLineAt
import app.scribekey.markdown.moveListItem
import app.scribekey.markdown.BlockKind
import app.scribekey.markdown.MarkdownLine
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
import app.scribekey.markdown.MarkerRewrite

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
        val diagrams = drag.diagrams(source).asRewrites()
        val drawnAt = { at: Offset -> layoutResult()?.getOffsetForPosition(at)?.let { withoutSlots(it, slots()) } }
        // The box is at the line's start, so a tap up to the reach to its right is looked up as one on it.
        val toggleAt = { at: Offset ->
            listOf(at, at.copy(x = (at.x - drag.reach.toPx()).coerceAtLeast(0f))).firstNotNullOfOrNull { point ->
                drawnAt(point)?.let {
                    taskToggleAtDrawnOffset(source, selection.toSourceRange(), it, editing(), diagrams)
                }
            }
        }
        val context = TapContext(
            textState = textState,
            source = source,
            selection = selection,
            layoutResult = layoutResult,
            editing = editing,
            slots = slots,
            diagrams = diagrams,
            drag = drag,
            drawnAt = drawnAt,
            toggleAt = toggleAt,
            onFormat = onFormat,
        )
        val edit = toggleAt(down.position)
        val glyph = drawnAt(down.position)?.let {
            listGlyphLineAt(source, it, editing(), selection.toSourceRange(), diagrams)
        }
        val item = glyph ?: edit?.let { parseMarkdown(source).lineAt(it.start) }
        if (item == null) {
            if (onLinkClick != null) {
                handleLinkTap(down, context, onLinkClick)
            }
            return@awaitEachGesture
        }
        handleListItemGesture(down, item, glyph, edit, context)
    }
}.listItemDropLine(drag)

private class TapContext(
    val textState: TextFieldState,
    val source: String,
    val selection: TextRange,
    val layoutResult: () -> TextLayoutResult?,
    val editing: () -> Boolean,
    val slots: () -> List<Pair<Int, InlineMark>>,
    val diagrams: List<MarkerRewrite>,
    val drag: ListItemDrag,
    val drawnAt: (Offset) -> Int?,
    val toggleAt: (Offset) -> TextEdit?,
    val onFormat: (TextEdit) -> Unit,
)

private suspend fun AwaitPointerEventScope.handleLinkTap(
    down: PointerInputChange,
    context: TapContext,
    onLinkClick: (String) -> Unit,
) {
    val linkAt = { at: Offset ->
        context.layoutResult()?.let { layout -> linkUrlAtPosition(at, layout, context) }
    }
    val linkUrl = linkAt(down.position) ?: return
    val slop = viewConfiguration.touchSlop
    val release = awaitLinkTapRelease(down, slop) ?: return
    val isSameLink = context.textState.text.toString() == context.source && linkAt(release.position) == linkUrl
    if (release.changedToUpIgnoreConsumed() && isSameLink) {
        release.consume()
        onLinkClick(linkUrl)
    }
}

private fun linkUrlAtPosition(
    at: Offset,
    layout: TextLayoutResult,
    context: TapContext,
): String? {
    val line = layout.getLineForVerticalPosition(at.y)
    val withinY = at.y in layout.getLineTop(line)..layout.getLineBottom(line)
    val withinX = at.x in layout.getLineLeft(line)..layout.getLineRight(line)
    if (!withinY || !withinX) return null
    val drawn = withoutSlots(layout.getOffsetForPosition(at), context.slots())
    return collapsedLinkUrlAtDrawnOffset(
        source = context.source,
        selection = context.selection.toSourceRange(),
        drawnOffset = drawn,
        editing = context.editing(),
        diagrams = context.diagrams,
    )
}

private suspend fun AwaitPointerEventScope.awaitLinkTapRelease(
    down: PointerInputChange,
    slop: Float,
): PointerInputChange? {
    var result: PointerInputChange? = null
    var tracking = true
    while (tracking) {
        val event = awaitPointerEvent(PointerEventPass.Initial)
        val change = event.changes.firstOrNull { it.id == down.id }
        val withinSlop = change != null && (change.position - down.position).getDistance() <= slop
        when {
            change == null -> tracking = false
            !change.pressed -> {
                if (withinSlop) result = change
                tracking = false
            }
            event.changes.size > 1 || !withinSlop -> tracking = false
        }
    }
    return result
}

private suspend fun AwaitPointerEventScope.handleListItemGesture(
    down: PointerInputChange,
    item: MarkdownLine,
    glyph: MarkdownLine?,
    edit: TextEdit?,
    context: TapContext,
) {
    down.consume()
    val rewrites = markerRewrites(
        context.source,
        context.selection.toSourceRange(),
        context.editing(),
        context.diagrams,
    )
    val toSource = { drawn: Int -> sourceOffsetAtDrawn(rewrites, withoutSlots(drawn, context.slots())) }
    // Only the glyph itself drags; a press within the reach beside it is a tap, as it always was.
    val press = awaitGlyphPress(down, context.drag, draggable = glyph != null) { at ->
        context.layoutResult()?.takeIf { context.textState.text.toString() == context.source }
            ?.let { dropLineAt(context.source, item.start, it, toSource, at.y) }
    }
    // Revalidated on release: the same item, in text nothing has changed under the finger.
    if (press == null || context.textState.text.toString() != context.source) return
    when (press) {
        is GlyphPress.Drop ->
            moveListItem(
                context.source,
                context.textState.selection.toSourceRange(),
                item.start,
                press.by,
            )?.let(context.onFormat)
        is GlyphPress.Tap -> {
            press.up.consume()
            val releaseEdit = edit?.takeIf { context.toggleAt(press.up.position) == it }
            when {
                releaseEdit != null -> context.onFormat(releaseEdit)
                edit == null -> context.drag.placeCaret(
                    context.textState,
                    tapCaret(item, context.drawnAt(press.up.position), toSource),
                )
            }
        }
    }
}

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
