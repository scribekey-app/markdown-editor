// Where the parser reads a character as the phone does (#2082). The phone's `\w` and `\d` are
// Unicode, the JDK's and Kotlin/Native's ASCII, and the phone's `(?m)^` starts a line after more
// characters than the JDK's, so the three patterns that relied on them are read in code. The engine
// probe holds each beside the pattern it replaced.

package app.scribekey.markdown

import app.scribekey.enhancement.PhoneUnicode

/**
 * Italic is `_`, not `*`.
 *
 * `*` shares its character with `**`, so unwrapping italic inside a bold run can strip one asterisk
 * per side and silently demote bold to italic. The neighbour check ([isItalicNeighbour]) is
 * load-bearing for a different reason: without it `snake_case` and `file_name_here` — both ordinary
 * dictated content — render as italic.
 */
private val ITALIC = Regex("""_([^_\n]+)_""")

/**
 * What `(?<![\w_])_([^_\n]+)_(?![\w_])` finds on the phone, on every engine: a candidate with a
 * word character beside it is passed over and the search goes on from the next character, as the
 * lookarounds did. The phone's `\w` is Unicode; the JDK's and Kotlin/Native's are ASCII (#2082).
 */
fun findItalic(source: CharSequence): List<IntRange> {
    val found = mutableListOf<IntRange>()
    var from = 0
    while (from < source.length) {
        val range = ITALIC.find(source, from)?.range ?: break
        val besideWord = isItalicNeighbour(source, range.first, before = true) ||
            isItalicNeighbour(source, range.last + 1, before = false)
        if (besideWord) {
            from = range.first + 1
        } else {
            found += range
            from = range.last + 1
        }
    }
    return found
}

/** Whether the code point before (or at) [index] is the phone's `\w`, or `_`. */
fun isItalicNeighbour(source: CharSequence, index: Int, before: Boolean): Boolean {
    if (if (before) index <= 0 else index >= source.length) return false
    val from = maxOf(0, index - 2)
    val around = source.subSequence(from, minOf(source.length, index + 2)).toString()
    val at = index - from
    val cp = if (before) PhoneUnicode.codePointBefore(around, at) else PhoneUnicode.codePointAt(around, at)
    return cp == '_'.code || PhoneUnicode.isWordChar(cp)
}

/**
 * The end of a `N. ` marker that starts at [from] in [line], or -1: one to nine of the phone's `\d`
 * (any decimal digit, a surrogate pair read whole), a dot, then at least one space or tab.
 */
fun numberedMarkerEnd(line: String, from: Int): Int {
    var at = from
    var digits = 0
    while (at < line.length && digits <= MAX_NUMBER_DIGITS) {
        val cp = PhoneUnicode.codePointAt(line, at)
        if (!PhoneUnicode.isDecimalDigit(cp)) break
        at += PhoneUnicode.charCount(cp)
        digits++
    }
    if (digits !in 1..MAX_NUMBER_DIGITS || line.getOrNull(at) != '.') return -1
    var end = at + 1
    while (end < line.length && (line[end] == ' ' || line[end] == '\t')) end++
    return if (end > at + 1) end else -1
}

private const val MAX_NUMBER_DIGITS = 9

/** [body] as a numbered line when a `N. ` marker follows its indentation, else [body] as it is. */
internal fun numberedLine(source: CharSequence, body: MarkdownLine): MarkdownLine {
    val line = source.subSequence(body.start, body.end).toString()
    val markerEnd = numberedMarkerEnd(line, body.indent)
    if (markerEnd == -1) return body
    return body.copy(
        kind = BlockKind.Numbered,
        level = line.substring(body.indent, line.indexOf('.', body.indent)).toIntOrNull() ?: 1,
        markerEnd = body.start + markerEnd,
    )
}

/**
 * The longest run of three or more backticks after a line's indentation in [text], or 0: what
 * `(?m)^[ \t]*(`{3,})` finds on the phone, whose lines also start after a vertical tab, a form feed,
 * U+0085, U+2028 and U+2029. The JDK's `^` does not start one after a vertical tab or a form feed.
 */
fun longestFenceRun(text: String): Int {
    var longest = 0
    for (lineStart in text.indices) {
        if (lineStart > 0 && text[lineStart - 1] !in PHONE_LINE_BREAKS) continue
        var at = lineStart
        while (at < text.length && (text[at] == ' ' || text[at] == '\t')) at++
        var ticks = 0
        while (at + ticks < text.length && text[at + ticks] == '`') ticks++
        if (ticks >= MIN_FENCE_TICKS) longest = maxOf(longest, ticks)
    }
    return longest
}

private const val PHONE_LINE_BREAKS = "\n\u000B\u000C\r\u0085\u2028\u2029"
private const val MIN_FENCE_TICKS = 3

/**
 * First index of [target] in `startIndex until endExclusive`, or -1 when absent or the range is
 * invalid. Reads [this] directly without allocating a subsequence.
 */
internal fun CharSequence.indexOfChar(target: Char, startIndex: Int, endExclusive: Int): Int {
    var found = -1
    if (startIndex >= 0 && endExclusive <= length) {
        var i = startIndex
        while (i < endExclusive && found == -1) {
            if (this[i] == target) found = i
            i++
        }
    }
    return found
}

/**
 * First index of [target] whose characters all lie in `startIndex until endExclusive`, or -1 when
 * absent or the range is invalid. Reads [this] directly without allocating a subsequence.
 */
internal fun CharSequence.indexOfBounded(target: String, startIndex: Int, endExclusive: Int): Int {
    var found = -1
    val lastStart = endExclusive - target.length
    if (target.isNotEmpty() && startIndex >= 0 && endExclusive <= length) {
        var i = startIndex
        while (i <= lastStart && found == -1) {
            if (matchesAt(target, i)) found = i
            i++
        }
    }
    return found
}

private fun CharSequence.matchesAt(target: String, offset: Int): Boolean {
    var j = 0
    while (j < target.length && this[offset + j] == target[j]) j++
    return j == target.length
}
