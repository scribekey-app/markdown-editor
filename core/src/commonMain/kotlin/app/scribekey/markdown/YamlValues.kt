package app.scribekey.markdown

// The one-line values the properties reader takes (FrontmatterProperties.kt): plain words, quoted
// strings and `[a, b]` lists, each with where it is written.

/** Characters that open something other than a plain word in YAML: a quote, a list, an anchor... */
internal const val INDICATORS = "-?:,[]{}#&*!|>'\"%@`"

/** Inside a plain word, each of these ends it or starts a comment, which this reader does not take. */
private val PLAIN_BREAKS = listOf(": ", ":\t", " #", "\t#")

internal fun skipSpaces(text: CharSequence, from: Int, to: Int): Int {
    var at = from
    while (at < to && (text[at] == ' ' || text[at] == '\t')) at++
    return at
}

/** [at] is [end], a space or a tab. */
internal fun isSeparator(text: CharSequence, at: Int, end: Int): Boolean =
    at == end || text[at] == ' ' || text[at] == '\t'

/** The value written from [start] (not a space) to [end], the end of its line. */
internal fun readInlineValue(text: CharSequence, start: Int, end: Int): PropertyValue? = when (text[start]) {
    '"', '\'' -> readQuoted(text, start, end)?.takeIf { restIsComment(text, it.range.end, end) }
    '[' -> readFlowList(text, start, end)
    else -> plainScalar(text, start, valueEnd(text, start, end))?.let(::typedPlain)
}

/** Only spaces after [from], or spaces and then a comment. */
private fun restIsComment(text: CharSequence, from: Int, end: Int): Boolean {
    val at = skipSpaces(text, from, end)
    return at == end || (at > from && text[at] == '#')
}

/** Where a plain value ends: before a comment, and before the spaces in front of it or the line's end. */
private fun valueEnd(text: CharSequence, start: Int, end: Int): Int {
    val comment = (start + 1 until end).firstOrNull { text[it] == '#' && isSeparator(text, it - 1, end) } ?: end
    return trimSpacesBefore(text, start, comment)
}

private fun trimSpacesBefore(text: CharSequence, start: Int, end: Int): Int {
    var stop = end
    while (stop > start && (text[stop - 1] == ' ' || text[stop - 1] == '\t')) stop--
    return stop
}

/** A plain scalar's text; null for anything YAML would read as more than one word, or as no word. */
private fun plainScalar(text: CharSequence, start: Int, end: Int): PropertyValue.Text? {
    val written = text.substring(start, end)
    val first = written.firstOrNull()
    // `-1` and `:x` are words; `- x`, `: x` and the other indicators open something else.
    val word = first != null && first in "-?:" && !isSeparator(written, 1, written.length)
    val opensSomething = first == null || (first in INDICATORS && !word)
    val breaks = PLAIN_BREAKS.any { it in written } || written.endsWith(":")
    return if (opensSomething || breaks) null else PropertyValue.Text(written, SourceRange(start, end))
}

/** `[a, "b", 'c']` on one line; a list inside it, a map, a comment or an empty item is not read. */
private fun readFlowList(text: CharSequence, start: Int, end: Int): PropertyValue.TextList? {
    val items = mutableListOf<PropertyValue.Text>()
    var at = skipSpaces(text, start + 1, end)
    var close = at.takeIf { it < end && text[it] == ']' }
    while (close == null && at < end) {
        val item = flowItem(text, at, end)
        item?.let(items::add)
        val after = item?.let { skipSpaces(text, it.range.end, end) } ?: end
        when {
            after == end -> at = end
            text[after] == ']' -> close = after
            text[after] == ',' -> at = skipSpaces(text, after + 1, end)
            else -> at = end
        }
    }
    return close?.let { PropertyValue.TextList(items, SourceRange(start, it + 1)) }
        ?.takeIf { restIsComment(text, it.range.end, end) }
}

private fun flowItem(text: CharSequence, at: Int, end: Int): PropertyValue.Text? {
    if (text[at] == '"' || text[at] == '\'') return readQuoted(text, at, end)
    var stop = at
    while (stop < end && text[stop] != ',' && text[stop] != ']') stop++
    stop = trimSpacesBefore(text, at, stop)
    return plainScalar(text, at, stop)?.takeIf { item -> item.text.none { it in "[]{}" } }
}
