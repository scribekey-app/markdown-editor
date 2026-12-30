package app.scribekey.markdown.editor

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.SpanStyle
import app.scribekey.markdown.MarkerOffsets
import app.scribekey.markdown.SourceRange

/**
 * Find-in-document highlights overlaid on rendered Markdown without mutating stored text.
 *
 * [matches] holds source-coordinate ranges in ascending order; [activeIndex] names the current
 * match (or -1 when none is active). [matchBackground] and [onMatch] (ARGB) style regular matches;
 * [activeBackground] and [onActive] (ARGB) style the active match.
 */
data class FindHighlightLayer(
    val matches: List<SourceRange>,
    val activeIndex: Int,
    val matchBackground: Int,
    val onMatch: Int,
    val activeBackground: Int,
    val onActive: Int,
) {
    val isEmpty: Boolean get() = matches.isEmpty()

    /**
     * Slices this layer to a segment covering `[partStart, partEnd)` in source coordinates,
     * shifting each overlapping match into `[0, partEnd - partStart)` and preserving [activeIndex]
     * when the active match falls inside this segment.
     */
    fun slice(partStart: Int, partEnd: Int): FindHighlightLayer? {
        if (matches.isEmpty() || partEnd <= partStart) return null
        val sliced = mutableListOf<SourceRange>()
        var slicedActive = -1
        matches.forEachIndexed { index, range ->
            val start = maxOf(range.min, partStart)
            val end = minOf(range.max, partEnd)
            if (end > start) {
                if (index == activeIndex) slicedActive = sliced.size
                sliced += SourceRange(start - partStart, end - partStart)
            }
        }
        return if (sliced.isEmpty()) null else copy(matches = sliced, activeIndex = slicedActive)
    }
}

/**
 * Maps [layer]'s source-coordinate matches through [offsets] and optional [insertOffsets] into
 * drawn-coordinate [MarkdownStyle.Span] entries, clamping safely so stale ranges during live edits
 * never produce out-of-bounds spans.
 */
internal fun findHighlightSpans(
    sourceLength: Int,
    layer: FindHighlightLayer?,
    offsets: MarkerOffsets,
    insertOffsets: MarkInsertOffsets? = null,
    drawnLength: Int? = null,
): List<MarkdownStyle.Span> {
    if (layer == null || layer.isEmpty || sourceLength <= 0) return emptyList()
    val matchStyle = SpanStyle(color = Color(layer.onMatch), background = Color(layer.matchBackground))
    val activeStyle = SpanStyle(color = Color(layer.onActive), background = Color(layer.activeBackground))
    val maxDrawn = drawnLength ?: Int.MAX_VALUE
    val spans = ArrayList<MarkdownStyle.Span>(layer.matches.size)
    layer.matches.forEachIndexed { index, range ->
        val clampedStart = range.min.coerceIn(0, sourceLength)
        val clampedEnd = range.max.coerceIn(0, sourceLength)
        if (clampedEnd > clampedStart) {
            val mappedStart = offsets.map(clampedStart)
            val mappedEnd = offsets.map(clampedEnd)
            val start = (mappedStart + (insertOffsets?.insertedBefore(mappedStart, atOffset = true) ?: 0))
                .coerceIn(0, maxDrawn)
            val end = (mappedEnd + (insertOffsets?.insertedBefore(mappedEnd, atOffset = false) ?: 0))
                .coerceIn(0, maxDrawn)
            if (end > start) {
                val style = if (index == layer.activeIndex) activeStyle else matchStyle
                spans += MarkdownStyle.Span(style, start, end)
            }
        }
    }
    return spans
}
