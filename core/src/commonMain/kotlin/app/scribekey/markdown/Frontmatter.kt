package app.scribekey.markdown

/**
 * YAML frontmatter: a block opened by a `---` line at the very start of the text and closed by the
 * next `---` line, where Obsidian keeps a note's properties (ADR 0056 decision 8, #2094).
 *
 * The parser only reports where it is, and reads nothing inside it as Markdown. What it means is the
 * properties adapter's business: [readProperties] in Shared code, and a drawer on each platform. A
 * `---` anywhere else stays what it always was, and an opening line with no closing one is no block.
 *
 * @param bodyStart where the first line after the opening `---` starts.
 * @param bodyEnd where the closing `---` line starts, so the body is `bodyStart until bodyEnd`, its
 *   last newline included.
 * @param end past the closing line, before its newline.
 */
data class Frontmatter(val bodyStart: Int, val bodyEnd: Int, val end: Int) {
    /** Always the very start of the text: frontmatter is nowhere else. */
    val start: Int get() = 0
}

/** [source]'s frontmatter block, or null when it does not open with one. */
fun frontmatterOf(source: CharSequence): Frontmatter? {
    val openingEnd = lineEndAt(source, 0)
    var found: Frontmatter? = null
    var searching = isDelimiterLine(source, 0, openingEnd) && openingEnd < source.length
    var lineStart = openingEnd + 1
    while (searching) {
        val lineEnd = lineEndAt(source, lineStart)
        if (isDelimiterLine(source, lineStart, lineEnd)) found = Frontmatter(openingEnd + 1, lineStart, lineEnd)
        searching = found == null && lineEnd < source.length
        lineStart = lineEnd + 1
    }
    return found
}

/** A line of frontmatter, from [start] to [end]: body text, read as nothing more. */
internal fun frontmatterLine(source: CharSequence, start: Int, end: Int): MarkdownLine {
    val indent = ((start until end).firstOrNull { source[it] != ' ' && source[it] != '\t' } ?: end) - start
    return MarkdownLine(
        start = start,
        end = end,
        kind = BlockKind.Body,
        level = 0,
        markerEnd = start + indent,
        indent = indent,
    )
}

private const val DELIMITER = "---"

private fun lineEndAt(source: CharSequence, start: Int): Int =
    source.indexOf('\n', start).let { if (it == -1) source.length else it }

/** `---` and nothing after it but spaces or tabs. */
private fun isDelimiterLine(source: CharSequence, start: Int, end: Int): Boolean {
    if (end - start < DELIMITER.length || !source.startsWith(DELIMITER, start)) return false
    return (start + DELIMITER.length until end).all { source[it] == ' ' || source[it] == '\t' }
}

private fun CharSequence.startsWith(prefix: String, at: Int): Boolean =
    prefix.indices.all { at + it < length && this[at + it] == prefix[it] }
