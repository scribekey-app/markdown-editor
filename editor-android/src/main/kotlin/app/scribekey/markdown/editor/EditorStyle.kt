// The styling seam (#2091): what the editor draws with, decided by the host. Plain values only, so
// a TextKit editor can fill the same shape: colours as ARGB, sizes as numbers, strings as text.

package app.scribekey.markdown.editor

import app.scribekey.markdown.ListItemLabels
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp

/** The body text the editor sizes headings and slots against, unless a host says otherwise. */
internal const val DEFAULT_BODY_SP = 16f
internal const val DEFAULT_LINE_HEIGHT_SP = 24f

internal val DefaultBodySize: TextUnit get() = DEFAULT_BODY_SP.sp
internal val DefaultLineHeight: TextUnit get() = DEFAULT_LINE_HEIGHT_SP.sp

/**
 * The field's colours (ARGB), the reader's touch sizes (dp), the body size (sp), and what TalkBack
 * reads for a list item's actions.
 */
data class EditorStyle(
    /** A marker still drawn, on the line being edited. */
    val syntax: Int,
    val heading: Int,
    val highlight: Int,
    val onHighlight: Int,
    val code: Int,
    /** An inline `#tag`, `#` included. */
    val tag: Int,
    /** How far right of a drawn box a reader's tap still ticks it. */
    val taskBoxReachDp: Float,
    /** The width of the line a dragged list item would drop on. */
    val dropLineDp: Float,
    val labels: ListItemLabels,
    val bodySp: Float = DEFAULT_BODY_SP,
    val lineHeightSp: Float = DEFAULT_LINE_HEIGHT_SP,
    /** A quote's bars; null draws none, and a `>` line stays as typed. */
    val quote: Int? = null,
    /** How wide a quote's bar is drawn. */
    val quoteBarDp: Float = 0f,
    /** A Markdown link's label; defaults to [heading]. */
    val link: Int = heading,
)

/** The colour quote bars are drawn in, unspecified when this style draws none. */
internal val EditorStyle.quoteColor: Color get() = quote?.let(::Color) ?: Color.Unspecified

internal fun EditorStyle.markdownColors(): MarkdownColors = MarkdownColors(
    syntax = Color(syntax),
    heading = Color(heading),
    highlight = Color(highlight),
    onHighlight = Color(onHighlight),
    code = Color(code),
    tag = Color(tag),
    quote = quoteColor,
    link = Color(link),
)
