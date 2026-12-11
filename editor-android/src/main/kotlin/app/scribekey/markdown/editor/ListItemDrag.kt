// A long press on a bullet or a box drags its item; release moves it there as one edit.
// Shared by the reader's and the fields' one gesture detector, which decide what a down is first.

package app.scribekey.markdown.editor

import app.scribekey.markdown.listItemDrop
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.SoftwareKeyboardController
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * One surface's drag: where its insertion line is drawn, and what its gestures need from the
 * composition. A field passes its [focus] and whether it is [editable], so a short tap on a bullet
 * places the caret as the field's own tap would have; [reach] is how far past a box a tap ticks it.
 */
@Stable
internal class ListItemDrag {
    /** The insertion line's y in the surface's text layout, or null when there is nothing to show. */
    var lineY by mutableStateOf<Float?>(null)
    internal var color: Color = Color.Unspecified
    internal var haptic: HapticFeedback? = null
    internal var keyboard: SoftwareKeyboardController? = null
    internal var focus: FocusRequester? = null
    internal var editable: Boolean = false
    internal var reach: Dp = Dp.Hairline
    internal var lineWidth: Dp = Dp.Hairline

    /** The blocks the field draws for a source, so a lookup below one lands on the drawn line. */
    internal var diagrams: (String) -> List<BlockSlot> = { emptyList() }

    /** The field's tap, done here because a down on a glyph is consumed: focus, keyboard, caret. */
    fun placeCaret(state: TextFieldState, at: Int) {
        focus?.requestFocus()
        if (editable) keyboard?.show()
        state.edit { selection = TextRange(at.coerceIn(0, length)) }
    }
}

@Composable
internal fun rememberListItemDrag(
    style: EditorStyle,
    focus: FocusRequester? = null,
    editable: Boolean = false,
    reach: Dp = Dp.Hairline,
    diagrams: (String) -> List<BlockSlot> = { emptyList() },
): ListItemDrag {
    val color = MaterialTheme.colorScheme.primary
    val haptic = LocalHapticFeedback.current
    val keyboard = LocalSoftwareKeyboardController.current
    // Read by a gesture that outlives this composition, so held on the remembered object.
    return remember { ListItemDrag() }.apply {
        this.color = color
        this.haptic = haptic
        this.keyboard = keyboard
        this.focus = focus
        this.editable = editable
        this.reach = reach
        this.lineWidth = style.dropLineDp.dp
        this.diagrams = diagrams
    }
}

/** Draws [drag]'s insertion line over the content, across its width. */
internal fun Modifier.listItemDropLine(drag: ListItemDrag): Modifier = drawWithContent {
    drawContent()
    val y = drag.lineY ?: return@drawWithContent
    drawLine(drag.color, Offset(0f, y), Offset(size.width, y), drag.lineWidth.toPx())
}

/** What a consumed down on a glyph became. */
internal sealed interface GlyphPress {
    /** Released before the long-press timeout. */
    class Tap(val up: PointerInputChange) : GlyphPress

    /** Held, dragged, and released over a sibling [by] positions away. */
    class Drop(val by: Int) : GlyphPress
}

/**
 * After a down on a glyph has been consumed: a tap, or once the long-press timeout passes, a drag
 * whose moves are consumed so the page does not scroll. Null when cancelled, when a scroll took the
 * press first, or when released with no drop. Not [draggable] (a press within a box's reach, beside
 * the glyph rather than on it), it is only ever a tap, as it was before drag existed.
 */
internal suspend fun AwaitPointerEventScope.awaitGlyphPress(
    down: PointerInputChange,
    drag: ListItemDrag,
    draggable: Boolean,
    dropAt: (Offset) -> DropLine?,
): GlyphPress? = if (draggable) {
    awaitTapOrDrag(down, drag, dropAt)
} else {
    waitForUpOrCancellation(PointerEventPass.Initial)?.let(GlyphPress::Tap)
}

private suspend fun AwaitPointerEventScope.awaitTapOrDrag(
    down: PointerInputChange,
    drag: ListItemDrag,
    dropAt: (Offset) -> DropLine?,
): GlyphPress? {
    var up: PointerInputChange? = null
    val held = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
        up = waitForUpOrCancellation(PointerEventPass.Initial)
        false
    } ?: true
    if (!held) return up?.let(GlyphPress::Tap)
    drag.haptic?.performHapticFeedback(HapticFeedbackType.LongPress)
    var target: DropLine? = null
    var result: GlyphPress? = null
    try {
        var change: PointerInputChange? = down
        while (change != null && change.pressed) {
            change = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id }
            // Only a release drops: a cancel arrives as an up already consumed, and applies nothing.
            if (change?.changedToUp() == true) result = target?.let { GlyphPress.Drop(it.by) }
            if (change?.pressed == true) {
                change.consume()
                target = dropAt(change.position)
                drag.lineY = target?.y
            }
        }
    } finally {
        drag.lineY = null
    }
    return result
}

/** A drop [by] positions, drawn as a line at [y]. */
internal data class DropLine(val by: Int, val y: Float)

/**
 * The drop of the item at source offset [item] under [y] in [layout], whose drawn offsets
 * [toSource] maps back into [source]: the line goes at the top of the sibling's block when moving
 * up and at its bottom when moving down.
 */
internal fun dropLineAt(
    source: String,
    item: Int,
    layout: TextLayoutResult,
    toSource: (Int) -> Int,
    y: Float,
    /** False for a piece of a note that does not start it, as `parseMarkdown` takes it. */
    startsNote: Boolean = true,
): DropLine? {
    val line = layout.getLineForVerticalPosition(y)
    val drop = listItemDrop(source, item, toSource(layout.getLineStart(line)), startsNote) ?: return null
    var edge = line
    val up = drop.by < 0
    if (up) {
        while (edge > 0 && toSource(layout.getLineStart(edge)) > drop.start) edge--
    } else {
        while (edge < layout.lineCount - 1 && toSource(layout.getLineStart(edge + 1)) <= drop.end) edge++
    }
    return DropLine(drop.by, if (up) layout.getLineTop(edge) else layout.getLineBottom(edge))
}
