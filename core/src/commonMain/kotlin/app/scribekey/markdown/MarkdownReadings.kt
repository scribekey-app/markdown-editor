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
