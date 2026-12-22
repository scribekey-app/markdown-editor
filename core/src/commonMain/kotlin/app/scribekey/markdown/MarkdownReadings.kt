// Two readings [parseMarkdown] makes that the spec examples found it getting wrong (#2105).

package app.scribekey.markdown

private const val THEMATIC_BREAK_MARKS = 3

/**
 * A rule spaced out, `- - -` or `* * *`: three or more of one of `-`, `*` and `_`, and only spaces
 * or tabs between them. It is not a bullet; with no rule block to be, it stays body text, as `---` does.
 */
internal fun isThematicBreak(line: CharSequence): Boolean {
    val marks = line.filterNot { it == ' ' || it == '\t' }
    return marks.length >= THEMATIC_BREAK_MARKS && marks[0] in "-*_" && marks.all { it == marks[0] }
}

/** [source] with the characters between each code span's backticks made spaces, offsets unchanged. */
internal fun withCodeBlanked(source: CharSequence, codeSpans: List<InlineSpan>): CharSequence {
    val blanked = StringBuilder(source)
    codeSpans.forEach { span ->
        for (index in span.start + span.markerLength until span.end - span.markerLength) blanked[index] = ' '
    }
    return blanked
}

internal fun parseLinks(
    source: CharSequence,
    lines: List<MarkdownLine>,
    codeSpans: List<InlineSpan>,
    frontmatterEnd: Int,
): List<LinkSpan> {
    if (source.indexOf('[') == -1) return emptyList()
    val links = mutableListOf<LinkSpan>()
    var codeIndex = 0
    for (line in lines) {
        if (line.kind == BlockKind.Code || line.start < frontmatterEnd) continue
        while (codeIndex < codeSpans.size && codeSpans[codeIndex].end <= line.start) codeIndex++
        var lineCodeEnd = codeIndex
        while (lineCodeEnd < codeSpans.size && codeSpans[lineCodeEnd].start < line.end) lineCodeEnd++
        val lineCodeSpans = if (lineCodeEnd > codeIndex) codeSpans.subList(codeIndex, lineCodeEnd) else emptyList()
        links += linksOn(source, line, lineCodeSpans)
    }
    return links
}

internal fun blankCodeAndLinkDestinations(
    source: CharSequence,
    codeSpans: List<InlineSpan>,
    links: List<LinkSpan>,
): CharSequence {
    val base = if (codeSpans.isNotEmpty()) withCodeBlanked(source, codeSpans) else source
    if (links.isEmpty()) return base
    val chars = CharArray(base.length) { base[it] }
    for (link in links) {
        for (i in link.labelEnd until link.end) {
            if (chars[i] != '\n') chars[i] = ' '
        }
    }
    return chars.concatToString()
}
