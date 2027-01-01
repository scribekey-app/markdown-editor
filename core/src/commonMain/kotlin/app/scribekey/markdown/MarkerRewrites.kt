// What the transcript shows instead of its own markdown characters, and where every offset lands
// once it does. Pure Kotlin; each platform's presentation applies its own styles over these same
// drawn coordinates.

package app.scribekey.markdown

/** One region of the source drawn as something else, or as nothing at all. */
data class MarkerRewrite(val start: Int, val end: Int, val replacement: String)

/** A bullet is drawn, not spelled. `- `, `* ` and `+ ` all come out as the same dot. */
const val BULLET_GLYPH = "• "

const val UNCHECKED_GLYPH = "☐ "

const val CHECKED_GLYPH = "☑ "

/**
 * Which markers the transcript draws as symbols, given where the cursor is.
 *
 * **The line the cursor is on keeps its raw characters**, except a bullet or a box, which keep
 * their symbol until the cursor moves into the marker itself ([staysDrawn]). Markdown source is
 * what is stored (ADR-0007) and what every export ships, so the characters have to stay reachable —
 * and they are reachable at exactly the moment anyone wants them. Everywhere else a checklist looks
 * like a checklist and a bullet looks like a bullet.
 *
 * Numbers are left alone: `3.` is already the symbol it stands for, and replacing it with anything
 * loses the number. Read-only fences hide their whole line; editing keeps them reachable. A quote's
 * `>` markers become the space its bars are drawn in, character for character ([quoteRewrite]), and
 * only when the platform draws them.
 */
fun markerRewrites(
    source: CharSequence,
    selection: SourceRange,
    editing: Boolean = true,
    /** What the platform draws in place of a region (a drawn ```mermaid fence); markers inside it go. */
    diagrams: List<MarkerRewrite> = emptyList(),
    /** False for a piece of a note that does not start it: no frontmatter, as [parseMarkdown] takes it. */
    startsNote: Boolean = true,
    /** Whether the platform draws a quote's bars, so its `>` markers are drawn as space for them. */
    quotes: Boolean = false,
): List<MarkerRewrite> = markerRewrites(
    source = source,
    document = parseMarkdown(source, startsNote),
    selection = selection,
    editing = editing,
    diagrams = diagrams,
    quotes = quotes,
)

/** [markerRewrites] over a [document] already parsed from [source], avoiding a second parse. */
fun markerRewrites(
    source: CharSequence,
    document: MarkdownDocument,
    selection: SourceRange,
    editing: Boolean = true,
    /** What the platform draws in place of a region (a drawn ```mermaid fence); markers inside it go. */
    diagrams: List<MarkerRewrite> = emptyList(),
    /** Whether the platform draws a quote's bars, so its `>` markers are drawn as space for them. */
    quotes: Boolean = false,
): List<MarkerRewrite> {
    val markers = markdownMarkerRewrites(source, document, selection, editing, quotes)
    if (diagrams.isEmpty()) return markers
    val outside = RewriteIntervalFilter.outsideDiagrams(markers, diagrams)
    return (outside + diagrams).sortedBy { it.start }
}

private fun markdownMarkerRewrites(
    source: CharSequence,
    document: MarkdownDocument,
    selection: SourceRange,
    editing: Boolean,
    quotes: Boolean,
): List<MarkerRewrite> {
    val editingLines = if (editing) document.linesIn(selection.min, selection.max) else emptyList()
    val hasEditingRange = editingLines.isNotEmpty()
    val editingStart = if (hasEditingRange) editingLines.first().start else 0
    val editingEnd = if (hasEditingRange) editingLines.last().end else -1
    val quoteDepths = if (quotes) blockQuoteDepths(document.lines) else emptyMap()
    val blocks = document.lines.filterNot { line ->
        hasEditingRange && line.start >= editingStart && line.end <= editingEnd && !staysDrawn(line, selection)
    }.mapNotNull { line ->
        if (line.kind == BlockKind.Quote) {
            quoteDepths[line.start]?.let { quoteRewrite(source, line, it) }
        } else {
            blockRewrite(source, line, editing)
        }
    }
    val linkDelimiters = document.links
        .filterNot { link -> hasEditingRange && link.start in editingStart..editingEnd }
        .flatMap {
            listOf(
                MarkerRewrite(it.start, it.labelStart, ""),
                MarkerRewrite(it.labelEnd, it.end, ""),
            )
        }
    val rawDelimiters = document.inline
        .filterNot { span -> hasEditingRange && span.start in editingStart..editingEnd }
        .flatMap {
            listOf(
                MarkerRewrite(it.start, it.start + it.markerLength, ""),
                MarkerRewrite(it.end - it.markerLength, it.end, ""),
            )
        }
    val delimiters = RewriteIntervalFilter.outsideSortedIntervals(rawDelimiters, linkDelimiters)
    return (blocks + delimiters + linkDelimiters).sortedBy { it.start }
}

private object RewriteIntervalFilter {
    fun outsideDiagrams(
        markers: List<MarkerRewrite>,
        diagrams: List<MarkerRewrite>,
    ): List<MarkerRewrite> {
        if (markers.isEmpty()) return emptyList()
        val sorted = if (diagrams.size <= 1) diagrams else diagrams.sortedBy { it.start }
        val mergedStarts = IntArray(sorted.size)
        val mergedEnds = IntArray(sorted.size)
        var mergedCount = 0
        for (diagram in sorted) {
            if (mergedCount > 0 && diagram.start <= mergedEnds[mergedCount - 1]) {
                if (diagram.end > mergedEnds[mergedCount - 1]) {
                    mergedEnds[mergedCount - 1] = diagram.end
                }
            } else {
                mergedStarts[mergedCount] = diagram.start
                mergedEnds[mergedCount] = diagram.end
                mergedCount++
            }
        }
        val outside = ArrayList<MarkerRewrite>(markers.size)
        var diagramIndex = 0
        for (marker in markers) {
            while (diagramIndex < mergedCount && mergedEnds[diagramIndex] <= marker.start) {
                diagramIndex++
            }
            if (diagramIndex == mergedCount || mergedStarts[diagramIndex] >= marker.end) {
                outside += marker
            }
        }
        return outside
    }

    fun outsideSortedIntervals(
        delimiters: List<MarkerRewrite>,
        intervals: List<MarkerRewrite>,
    ): List<MarkerRewrite> {
        if (delimiters.isEmpty() || intervals.isEmpty()) return delimiters
        val sorted = delimiters.sortedBy { it.start }
        val kept = ArrayList<MarkerRewrite>(sorted.size)
        var intervalIndex = 0
        for (delimiter in sorted) {
            while (intervalIndex < intervals.size && intervals[intervalIndex].end <= delimiter.start) {
                intervalIndex++
            }
            if (intervalIndex == intervals.size || intervals[intervalIndex].start >= delimiter.end) {
                kept += delimiter
            }
        }
        return kept
    }
}

/** What a block's marker is drawn as off the cursor's line, or null where it is drawn as typed. */
private fun blockRewrite(source: CharSequence, line: MarkdownLine, editing: Boolean): MarkerRewrite? {
    val indent = source.subSequence(line.start, line.start + line.indent).toString()
    return when (line.kind) {
        BlockKind.Heading -> MarkerRewrite(line.start, line.markerEnd, indent)
        BlockKind.Bullet -> MarkerRewrite(line.start, line.markerEnd, indent + BULLET_GLYPH)
        BlockKind.Task ->
            MarkerRewrite(line.start, line.markerEnd, indent + if (line.checked) CHECKED_GLYPH else UNCHECKED_GLYPH)
        // A read-only fence hides its whole line.
        BlockKind.Code -> MarkerRewrite(line.start, minOf(line.end + 1, source.length), "").takeIf {
            !editing && line.level > 0
        }
        BlockKind.Body, BlockKind.Numbered, BlockKind.Quote -> null
    }
}

/**
 * A bullet or a box stays a symbol on the cursor's own line, so writing a list never shows its
 * syntax. The characters come back once either end of the selection is inside the marker.
 */
private fun staysDrawn(line: MarkdownLine, selection: SourceRange): Boolean {
    val marker = line.start until line.markerEnd
    return (line.kind == BlockKind.Bullet || line.kind == BlockKind.Task) &&
        selection.min !in marker && selection.max !in marker
}

/** A tap on a drawn task glyph mapped back to the one source character that stores its state. */
fun taskToggleAtDrawnOffset(
    source: String,
    selection: SourceRange,
    drawnOffset: Int,
    editing: Boolean = true,
    /** The diagrams the field drew, so offsets below one land where they were drawn. */
    diagrams: List<MarkerRewrite> = emptyList(),
    /** False for a piece of a note that does not start it: no frontmatter, as [parseMarkdown] takes it. */
    startsNote: Boolean = true,
): TextEdit? {
    val document = parseMarkdown(source, startsNote)
    val rewrites = markerRewrites(source, document, selection, editing, diagrams)
    return taskToggleAtDrawnOffset(source, document, rewrites, selection, drawnOffset)
}

/** [taskToggleAtDrawnOffset] over a pre-parsed [document] and precomputed [rewrites]. */
fun taskToggleAtDrawnOffset(
    source: CharSequence,
    document: MarkdownDocument,
    rewrites: List<MarkerRewrite>,
    selection: SourceRange,
    drawnOffset: Int,
): TextEdit? {
    var shift = 0
    val taskRewrite = rewrites.firstOrNull { rewrite ->
        val drawnStart = rewrite.start + shift
        val drawnEnd = drawnStart + rewrite.replacement.length
        val glyph = when {
            rewrite.replacement.endsWith(UNCHECKED_GLYPH) -> UNCHECKED_GLYPH
            rewrite.replacement.endsWith(CHECKED_GLYPH) -> CHECKED_GLYPH
            else -> ""
        }
        val hit = glyph.isNotEmpty() && drawnOffset in (drawnEnd - glyph.length) until drawnEnd
        shift += rewrite.replacement.length - (rewrite.end - rewrite.start)
        hit
    }
    val line = taskRewrite?.let { document.lineAt(it.start) }
    val box = line?.takeIf { it.kind == BlockKind.Task }
        ?.let { source.indexOf('[', startIndex = it.start).takeIf { i -> i in it.start until it.markerEnd } }
    return if (line == null || box == null) {
        null
    } else {
        TextEdit(
            start = box + 1,
            end = box + 2,
            replacement = if (line.checked) " " else "x",
            selection = selection,
        )
    }
}

/**
 * The validated URL of a collapsed Markdown link at [drawnOffset], or null when [drawnOffset] is
 * not on a link, the link sits on an editing (cursor) line so its raw syntax is visible, or its
 * URL scheme is not allowed by [safeLinkUrl].
 */
fun collapsedLinkUrlAtDrawnOffset(
    source: CharSequence,
    selection: SourceRange,
    drawnOffset: Int,
    editing: Boolean = true,
    diagrams: List<MarkerRewrite> = emptyList(),
    startsNote: Boolean = true,
    quotes: Boolean = false,
): String? {
    val document = parseMarkdown(source, startsNote)
    if (document.links.isEmpty()) return null
    val rewrites = markerRewrites(source, document, selection, editing, diagrams, quotes)
    return collapsedLinkUrlAtDrawnOffset(document, rewrites, selection, drawnOffset, editing)
}

/**
 * [collapsedLinkUrlAtDrawnOffset] over a pre-parsed [document] and precomputed [rewrites],
 * optionally reusing prebuilt [offsets].
 */
fun collapsedLinkUrlAtDrawnOffset(
    document: MarkdownDocument,
    rewrites: List<MarkerRewrite>,
    selection: SourceRange,
    drawnOffset: Int,
    editing: Boolean = true,
    offsets: MarkerOffsets? = null,
): String? {
    if (document.links.isEmpty()) return null
    val editingLines = if (editing) document.linesIn(selection.min, selection.max) else emptyList()
    val hasEditingRange = editingLines.isNotEmpty()
    val editingStart = if (hasEditingRange) editingLines.first().start else 0
    val editingEnd = if (hasEditingRange) editingLines.last().end else -1
    val resolvedOffsets = offsets ?: MarkerOffsets(rewrites)
    val hit = document.links.firstOrNull { link ->
        if (hasEditingRange && link.start in editingStart..editingEnd) {
            false
        } else {
            val drawnStart = resolvedOffsets.map(link.labelStart)
            val drawnEnd = resolvedOffsets.map(link.labelEnd)
            drawnEnd > drawnStart && drawnOffset in drawnStart until drawnEnd
        }
    }
    return hit?.let { safeLinkUrl(it.url) }
}

/** Read on every caret move, so only the cursor's line is parsed, in place. */
fun taskToggleAtSourceOffset(source: CharSequence, offset: Int, selection: SourceRange): TextEdit? {
    val line = parseMarkdownLines(source, offset, offset).lineAt(offset)
    val box = source.indexOf('[', startIndex = line.start)
        .takeIf { line.kind == BlockKind.Task && it in line.start until line.markerEnd }
        ?: return null
    return TextEdit(box + 1, box + 2, if (line.checked) " " else "x", selection)
}

/**
 * Source offsets to drawn offsets, once every rewrite has been applied.
 *
 * [rewrites] must be sorted and must not overlap, which is what [markerRewrites] produces: a block
 * marker ends where the line's text begins, and inline delimiters live inside that text.
 *
 * An offset *inside* a region being replaced has nowhere of its own to go and lands at the end of
 * whatever replaced it. That is what collapses a hidden delimiter's own dim style to zero length so
 * it can be dropped, rather than leaving a style claiming characters that are no longer drawn.
 */
class MarkerOffsets(private val rewrites: List<MarkerRewrite>) {
    private val prefixShifts: IntArray = IntArray(rewrites.size + 1).also { shifts ->
        for (i in rewrites.indices) {
            val rewrite = rewrites[i]
            shifts[i + 1] = shifts[i] + rewrite.replacement.length - (rewrite.end - rewrite.start)
        }
    }

    /** How much longer or shorter the drawn text is than the source. */
    val delta: Int = prefixShifts[rewrites.size]

    fun map(offset: Int): Int {
        var lo = 0
        var hi = rewrites.size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (rewrites[mid].end <= offset) {
                lo = mid + 1
            } else {
                hi = mid
            }
        }
        val shift = prefixShifts[lo]
        if (lo == rewrites.size) return offset + shift
        val rewrite = rewrites[lo]
        return if (offset > rewrite.start) {
            rewrite.start + shift + rewrite.replacement.length
        } else {
            offset + shift
        }
    }
}
