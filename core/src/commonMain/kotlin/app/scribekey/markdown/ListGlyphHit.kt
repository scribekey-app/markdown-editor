// Where a drawn bullet or box is, and where a drawn offset came from: what a drag reads off a layout.

package app.scribekey.markdown

/**
 * The list item whose drawn bullet, box or number covers [drawnOffset], as its source line. Null
 * off them. A number is drawn as written, so it is found in the source rather than among the glyphs.
 */
fun listGlyphLineAt(
    source: String,
    drawnOffset: Int,
    editing: Boolean = false,
    selection: SourceRange = SourceRange(0),
    /** What the platform draws in place of a region, as [markerRewrites] takes it. */
    diagrams: List<MarkerRewrite> = emptyList(),
    /** False for a piece of a note that does not start it: no frontmatter, as [parseMarkdown] takes it. */
    startsNote: Boolean = true,
): MarkdownLine? {
    val rewrites = markerRewrites(source, selection, editing, diagrams, startsNote)
    var shift = 0
    val hit = rewrites.firstOrNull { rewrite ->
        val drawnEnd = rewrite.start + shift + rewrite.replacement.length
        val glyph = GLYPHS.firstOrNull { rewrite.replacement.endsWith(it) }
        shift += rewrite.replacement.length - (rewrite.end - rewrite.start)
        glyph != null && drawnOffset in (drawnEnd - glyph.length) until drawnEnd
    } ?: return listNumberLineAt(source, sourceOffsetAtDrawn(rewrites, drawnOffset), startsNote)
    return parseMarkdown(source, startsNote).lineAt(hit.start)
        .takeIf { it.kind == BlockKind.Bullet || it.kind == BlockKind.Task }
}

/**
 * The source offset [drawn] was drawn from, given the [rewrites] that drew it. An offset inside a
 * replacement, such as a line's glyph, lands at the start of what it replaced: the line's start.
 */
fun sourceOffsetAtDrawn(rewrites: List<MarkerRewrite>, drawn: Int): Int {
    var shift = 0
    val landed = rewrites.firstNotNullOfOrNull { rewrite ->
        val drawnStart = rewrite.start + shift
        when {
            drawn < drawnStart -> drawn - shift
            drawn < drawnStart + rewrite.replacement.length -> rewrite.start
            else -> {
                shift += rewrite.replacement.length - (rewrite.end - rewrite.start)
                null
            }
        }
    }
    return landed ?: (drawn - shift)
}

private val GLYPHS = listOf(BULLET_GLYPH, UNCHECKED_GLYPH, CHECKED_GLYPH)
