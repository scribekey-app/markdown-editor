// Block quotes (#2090): which lines are quotes, how deep, and the edit that quotes or unquotes
// lines. Pure Kotlin; each platform draws a quote its own way.

package app.scribekey.markdown

/** What a quote's marker is written as, one per level: `>` and a space. */
const val QUOTE_MARKER = "> "

/**
 * [body] as a quote line when it opens with `>` after its indent, else null. Each `>`, with the one
 * space after it, is a level, so `> > a` and `>>a` are both two deep.
 */
internal fun quoteLine(source: CharSequence, body: MarkdownLine): MarkdownLine? {
    var at = body.start + body.indent
    var depth = 0
    while (at < body.end && source[at] == '>') {
        depth++
        at++
        if (at < body.end && source[at] == ' ') at++
    }
    return body.copy(kind = BlockKind.Quote, level = depth, markerEnd = at).takeIf { depth > 0 }
}

/** One quote level as drawn: a space exactly one em wide, which the platform draws a bar in. */
const val QUOTE_LEVEL_GLYPH = "\u2003"

/** Room as wide as a level, with no bar: what lines up a shallower quote line with a deeper one. */
const val QUOTE_PAD_GLYPH = "\u2001"

/**
 * A quote line's markers as the space its bars are drawn in: each `>` an em space, and the space
 * after it nothing at all, or, while the line is shallower than [depth], an em quad. A quote line
 * beside a deeper one then starts its text as far in, so its wrapped lines, which a paragraph
 * indents by its deepest line, line up under its first. Character for character, so no offset
 * moves: a caller that reads the rewrites without drawing quotes still lands every tap and every
 * style where the field drew it.
 */
internal fun quoteRewrite(source: CharSequence, line: MarkdownLine, depth: Int = line.level): MarkerRewrite {
    val markers = line.start + line.indent
    var pads = depth - line.level
    val drawn = buildString {
        append(source, line.start, markers)
        for (at in markers until line.markerEnd) {
            when {
                source[at] == '>' -> append(QUOTE_LEVEL_GLYPH)
                pads-- > 0 -> append(QUOTE_PAD_GLYPH)
                else -> append("\u200B")
            }
        }
    }
    return MarkerRewrite(line.start, line.markerEnd, drawn)
}

/**
 * The deepest quote level of the block each quote line is in, by line start: a block runs over lines
 * with text, up to a blank line or a heading, as a paragraph's lines do where the platform lays
 * them out.
 */
internal fun blockQuoteDepths(lines: List<MarkdownLine>): Map<Int, Int> {
    val depths = mutableMapOf<Int, Int>()
    var block = mutableListOf<MarkdownLine>()
    fun close() {
        val deepest = block.maxOfOrNull { it.level } ?: 0
        block.forEach { depths[it.start] = deepest }
        block = mutableListOf()
    }
    lines.forEach { line ->
        val blank = line.indent == line.end - line.start
        if (blank || line.kind == BlockKind.Heading) close()
        if (line.kind == BlockKind.Quote) block += line
    }
    close()
    return depths
}

/**
 * What a line's marker becomes once it is quoted: a quote line keeps the quote it has, and any other
 * line gains one level after its indent, before whatever marker it had.
 */
internal fun quotedMarker(source: CharSequence, line: MarkdownLine): String {
    val marker = source.substring(line.start, line.markerEnd)
    return if (line.kind == BlockKind.Quote) {
        marker
    } else {
        marker.substring(0, line.indent) + QUOTE_MARKER + marker.substring(line.indent)
    }
}
