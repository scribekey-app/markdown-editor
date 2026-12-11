package app.scribekey.markdown

/**
 * The properties adapter's reader (ADR 0056 decision 8, #2094): frontmatter's flat `key: value` lines
 * as plain values, each with where it is written in the source.
 *
 * Not a YAML library (ADR 0041), and not all of YAML: the flat subset Obsidian draws as properties.
 * Text (plain or quoted), numbers, checkboxes, dates, dates with a time, and lists written as
 * `[a, b]` or as `- a` lines. Anything else (nesting, anchors, tags, multi-line strings, a repeated
 * key, a tab in an indent) leaves the whole block unread, and it is shown as its source.
 */
data class Property(val key: String, val value: PropertyValue)

/** A property's value. [range] is where it is written, quotes included; empty for no value. */
sealed interface PropertyValue {
    val range: SourceRange

    data class Text(val text: String, override val range: SourceRange) : PropertyValue

    /** [written] as it stands in the source, which is how it is shown. */
    data class Number(val written: String, override val range: SourceRange) : PropertyValue

    /** [written] is the word as it stands (`true`, `False`, `TRUE`), so a tick keeps its case. */
    data class Checkbox(val checked: Boolean, val written: String, override val range: SourceRange) : PropertyValue

    data class Date(val year: Int, val month: Int, val day: Int, override val range: SourceRange) : PropertyValue

    /** A date with a local time; [second] is null when the source gives none. */
    data class DateTime(
        val date: Date,
        val hour: Int,
        val minute: Int,
        val second: Int?,
        override val range: SourceRange,
    ) : PropertyValue

    data class TextList(val items: List<Text>, override val range: SourceRange) : PropertyValue

    /** `key:` with nothing after it, or YAML's `null` or `~`. */
    data class Empty(override val range: SourceRange) : PropertyValue
}

/** The properties in [source]'s frontmatter: null when it has none, or none this reader can read. */
fun frontmatterProperties(source: CharSequence): List<Property>? =
    frontmatterOf(source)?.let { readProperties(source, it.bodyStart, it.bodyEnd) }

/**
 * The properties written in `text[from, to)`, the body of a frontmatter block, with offsets into
 * [text]; null when any line is something this reader does not read.
 */
fun readProperties(text: CharSequence, from: Int = 0, to: Int = text.length): List<Property>? {
    // Blank and comment lines say nothing, in a list or between keys.
    val lines = linesOf(text, from, to).filterNot { it.isBlankOrComment(text) }
    val properties = mutableListOf<Property>()
    var readable = lines.none { it.indentsWithTab(text) }
    var index = 0
    while (readable && index < lines.size) {
        val read = readProperty(text, lines, index)
        readable = read != null && properties.none { it.key == read.property.key }
        if (read != null) {
            properties += read.property
            index = read.next
        }
    }
    return properties.takeIf { readable }
}

/**
 * The edit that ticks or clears [value], keeping how its word is capitalised, and nothing else.
 * [selection] is kept, moved by the change in length when it sits after the value.
 */
fun toggleCheckbox(value: PropertyValue.Checkbox, selection: SourceRange): TextEdit {
    val old = value.written
    val word = if (value.checked) "false" else "true"
    val replacement = when {
        old.all { !it.isLetter() || it.isUpperCase() } -> word.uppercase()
        old.first().isUpperCase() -> word.replaceFirstChar { it.uppercaseChar() }
        else -> word
    }
    val delta = replacement.length - old.length
    fun moved(offset: Int) = if (offset >= value.range.end) offset + delta else offset
    return TextEdit(
        start = value.range.start,
        end = value.range.end,
        replacement = replacement,
        selection = SourceRange(moved(selection.start), moved(selection.end)),
    )
}

private class YamlLine(val start: Int, val end: Int) {
    /** Where the line's content starts, after its leading spaces and tabs. */
    fun contentStart(text: CharSequence): Int = skipSpaces(text, start, end)

    fun indent(text: CharSequence): Int = contentStart(text) - start

    fun isBlankOrComment(text: CharSequence): Boolean = contentStart(text).let { it == end || text[it] == '#' }

    /** YAML indents with spaces only: a tab there is something this reader does not guess at. */
    fun indentsWithTab(text: CharSequence): Boolean = (start until contentStart(text)).any { text[it] == '\t' }

    /** A `- item` line: a dash, then a space, a tab or the line's end. */
    fun isItem(text: CharSequence): Boolean =
        contentStart(text).let { text[it] == '-' && isSeparator(text, it + 1, end) }
}

private fun linesOf(text: CharSequence, from: Int, to: Int): List<YamlLine> {
    val lines = mutableListOf<YamlLine>()
    var start = from
    while (start < to) {
        val newline = text.indexOf('\n', start)
        val end = if (newline == -1 || newline > to) to else newline
        lines += YamlLine(start, end)
        start = end + 1
    }
    return lines
}

/** A property read from [lines], and the index of the line after it. */
private class PropertyRead(val property: Property, val next: Int)

private fun readProperty(text: CharSequence, lines: List<YamlLine>, index: Int): PropertyRead? {
    val line = lines[index]
    val colon = plainKeyColon(text, line) ?: return null
    val key = text.substring(line.start, colon).trimEnd()
    val valueStart = skipSpaces(text, colon + 1, line.end)
    val read = if (valueStart == line.end || text[valueStart] == '#') {
        blockItems(text, lines, index + 1)?.let { items ->
            val value = items.list ?: PropertyValue.Empty(SourceRange(valueStart))
            PropertyRead(Property(key, value), index + 1 + items.linesUsed)
        }
    } else {
        readInlineValue(text, valueStart, line.end)?.let { PropertyRead(Property(key, it), index + 1) }
    }
    return read
}

/**
 * The colon ending [line]'s key: the first one followed by a space, a tab or the line's end. Null
 * when the line is indented, has none, or its key is not a plain word.
 */
private fun plainKeyColon(text: CharSequence, line: YamlLine): Int? {
    val colon = (line.start until line.end).firstOrNull { text[it] == ':' && isSeparator(text, it + 1, line.end) }
    return colon?.takeIf { line.indent(text) == 0 && isPlainKey(text.substring(line.start, it).trimEnd()) }
}

private fun isPlainKey(key: String): Boolean =
    key.isNotEmpty() && key[0] !in INDICATORS && " #" !in key && "\t#" !in key

/** A `- item` list under a key: [list] is null when no item follows, and [linesUsed] counts its lines. */
private class BlockItems(val list: PropertyValue.TextList?, val linesUsed: Int)

/** The `- item` lines from [from], all at the first one's indent; null for anything else indented under the key. */
private fun blockItems(text: CharSequence, lines: List<YamlLine>, from: Int): BlockItems? {
    val indent = lines.getOrNull(from)?.takeIf { it.isItem(text) }?.indent(text)
    val itemLines = lines.drop(from).takeWhile { it.isItem(text) && it.indent(text) == indent }
    val items = itemLines.mapNotNull { listItem(text, it) }
    // Indented under the key but no item of this list: nesting, or a multi-line value.
    val nested = lines.getOrNull(from + itemLines.size)?.let { it.indent(text) > 0 } == true
    if (nested || items.size < itemLines.size) return null
    val list = items.takeIf { it.isNotEmpty() }?.let {
        PropertyValue.TextList(it, SourceRange(it.first().range.start, it.last().range.end))
    }
    return BlockItems(list, itemLines.size)
}

/** A list item's text, written as it stands whatever it would read as on its own. */
private fun listItem(text: CharSequence, line: YamlLine): PropertyValue.Text? {
    val start = skipSpaces(text, line.contentStart(text) + 1, line.end)
    return when (val value = if (start == line.end) null else readInlineValue(text, start, line.end)) {
        null, is PropertyValue.TextList, is PropertyValue.Empty -> null
        is PropertyValue.Text -> value
        else -> PropertyValue.Text(text.substring(value.range.start, value.range.end), value.range)
    }
}
