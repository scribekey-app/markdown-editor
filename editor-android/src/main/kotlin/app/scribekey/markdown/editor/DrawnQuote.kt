// A quote's bars (#2090): where the drawn text put each quote line, and a bar per level beside it,
// from the text's own layout so the bar runs the height of every line the quote wraps onto.

package app.scribekey.markdown.editor

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.isUnspecified
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.style.ResolvedTextDirection
import androidx.compose.ui.unit.dp
import app.scribekey.markdown.MarkerOffsets
import app.scribekey.markdown.MarkerRewrite
import app.scribekey.markdown.QUOTE_LEVEL_GLYPH
import app.scribekey.markdown.SourceRange
import app.scribekey.markdown.markerRewrites

/** One quote line as drawn: from [start] to [end], with a bar in the space at each of [levels]. */
data class DrawnQuote(val start: Int, val end: Int, val levels: List<Int>)

/**
 * The quote lines [source] draws, in the drawn text's offsets: [drawn] maps a source offset there.
 *
 * Read with the same [selection] and [editing] the text was drawn with, so the cursor's own line,
 * whose `>` markers show as typed, gets no bar. A drawn quote moves no offset, so [drawn] may be a
 * mapping made without quotes.
 */
fun drawnQuotes(
    source: CharSequence,
    selection: SourceRange,
    editing: Boolean,
    drawn: (Int) -> Int,
    startsNote: Boolean = true,
): List<DrawnQuote> = drawnQuotes(
    source = source,
    rewrites = markerRewrites(source, selection, editing, startsNote = startsNote, quotes = true),
    drawn = drawn,
)

/** [drawnQuotes] over precomputed [rewrites] (with `quotes = true`). */
fun drawnQuotes(
    source: CharSequence,
    rewrites: List<MarkerRewrite>,
    drawn: (Int) -> Int,
): List<DrawnQuote> = rewrites
    .filter { QUOTE_LEVEL_GLYPH in it.replacement }
    .map { rewrite ->
        val start = drawn(rewrite.start)
        val lineEnd = source.indexOf('\n', rewrite.end).takeIf { it >= 0 } ?: source.length
        val levels = rewrite.replacement.indices.filter { rewrite.replacement[it] == QUOTE_LEVEL_GLYPH[0] }
        DrawnQuote(start, drawn(lineEnd), levels.map { start + it })
    }

/** A read-only piece's quote lines, where nothing is being edited: none when [style] draws no quotes. */
fun readerQuotes(partText: String, startsNote: Boolean, style: EditorStyle): List<DrawnQuote> =
    readerQuotes(partText, startsNote, style) { text, starts ->
        markerRewrites(text, SourceRange(0), editing = false, startsNote = starts, quotes = true)
    }

internal fun readerQuotes(
    partText: String,
    startsNote: Boolean,
    style: EditorStyle,
    computeRewrites: (String, Boolean) -> List<MarkerRewrite>,
): List<DrawnQuote> {
    if (style.quote == null) return emptyList()
    val rewrites = computeRewrites(partText, startsNote)
    val offsets = MarkerOffsets(rewrites)
    return drawnQuotes(partText, rewrites, offsets::map)
}

/**
 * A bar in each level's space, from the top of the quote line's first row to the bottom of its last.
 * Behind the text, at the space's leading edge, so the text starts the rest of the space after it.
 * Consecutive quote lines' bars meet, so a quote reads as one rule down its side.
 */
fun Modifier.quoteBars(
    style: EditorStyle,
    layout: () -> TextLayoutResult?,
    quotes: () -> List<DrawnQuote>,
): Modifier {
    val color = style.quoteColor
    if (color.isUnspecified) return this
    return drawBehind {
        val text = layout() ?: return@drawBehind
        val length = text.layoutInput.text.length
        val width = style.quoteBarDp.dp.toPx()
        quotes().forEach { quote ->
            val top = text.getLineTop(text.getLineForOffset(quote.start.coerceIn(0, length)))
            val bottom = text.getLineBottom(text.getLineForOffset(quote.end.coerceIn(0, length)))
            quote.levels.filter { it < length }.forEach { level ->
                val edge = text.getHorizontalPosition(level, usePrimaryDirection = true)
                val rtl = text.getParagraphDirection(level) == ResolvedTextDirection.Rtl
                drawRect(color, Offset(if (rtl) edge - width else edge, top), Size(width, bottom - top))
            }
        }
    }
}
