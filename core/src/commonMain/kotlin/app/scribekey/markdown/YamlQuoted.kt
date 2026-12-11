package app.scribekey.markdown

// Quoted strings in frontmatter (FrontmatterProperties.kt): single-quoted with `''`, and
// double-quoted with YAML 1.2's escapes, which is how the export writes a title.

/** A double- or single-quoted string starting at [start] and closed before [end]; null if unclosed. */
internal fun readQuoted(text: CharSequence, start: Int, end: Int): PropertyValue.Text? =
    if (text[start] == '\'') readSingleQuoted(text, start, end) else readDoubleQuoted(text, start, end)

private fun readSingleQuoted(text: CharSequence, start: Int, end: Int): PropertyValue.Text? {
    val value = StringBuilder()
    var at = start + 1
    var close: Int? = null
    while (close == null && at < end) {
        val char = text[at]
        when {
            char == '\'' && at + 1 < end && text[at + 1] == '\'' -> {
                value.append('\'')
                at += 2
            }
            char == '\'' -> close = at
            else -> {
                value.append(char)
                at++
            }
        }
    }
    return close?.let { PropertyValue.Text(value.toString(), SourceRange(start, it + 1)) }
}

private fun readDoubleQuoted(text: CharSequence, start: Int, end: Int): PropertyValue.Text? {
    val value = StringBuilder()
    var at = start + 1
    var close: Int? = null
    while (close == null && at < end) {
        when (val char = text[at]) {
            '"' -> close = at
            '\\' -> {
                val escape = escapeAt(text, at, end)
                escape?.let { value.append(it.text) }
                // An escape this reader cannot read ends the string unclosed.
                at = if (escape == null) end else at + escape.length
            }
            else -> {
                value.append(char)
                at++
            }
        }
    }
    return close?.let { PropertyValue.Text(value.toString(), SourceRange(start, it + 1)) }
}

/** An escape's text and how many characters it is written in, backslash included. */
private class Escape(val text: String, val length: Int)

private fun escapeAt(text: CharSequence, at: Int, end: Int): Escape? {
    val kind = if (at + 1 < end) text[at + 1] else null
    val simple = kind?.let { SIMPLE_ESCAPES[it] }
    val digits = kind?.let { HEX_ESCAPE_DIGITS[it] }
    return when {
        simple != null -> Escape(simple.toString(), 2)
        digits != null -> hexAt(text, at + 2, digits, end)?.let(::codePointText)?.let { Escape(it, 2 + digits) }
        else -> null
    }
}

/** YAML's one-character escapes, as the export writes them and as YAML 1.2 lists them. */
private val SIMPLE_ESCAPES = mapOf(
    '0' to '\u0000', 'a' to '\u0007', 'b' to '\b', 't' to '\t', '\t' to '\t', 'n' to '\n', 'v' to '\u000B',
    'f' to '\u000C', 'r' to '\r', 'e' to '\u001B', ' ' to ' ', '"' to '"', '/' to '/', '\\' to '\\',
    'N' to '\u0085', '_' to '\u00A0', 'L' to '\u2028', 'P' to '\u2029',
)

private const val BYTE_DIGITS = 2
private const val SHORT_CODE_DIGITS = 4
private const val LONG_CODE_DIGITS = 8
private val HEX_ESCAPE_DIGITS = mapOf('x' to BYTE_DIGITS, 'u' to SHORT_CODE_DIGITS, 'U' to LONG_CODE_DIGITS)

private const val HEX_RADIX = 16
private const val MAX_CODE_POINT = 0x10FFFFL

/** The code point written as exactly [digits] hex digits from [from]; null for anything else. */
private fun hexAt(text: CharSequence, from: Int, digits: Int, end: Int): Int? =
    text.substring(from, minOf(from + digits, end))
        .takeIf { written -> written.length == digits && written.all { it.isAsciiHexDigit() } }
        ?.toLong(HEX_RADIX)
        ?.takeIf { it <= MAX_CODE_POINT }
        ?.toInt()

private fun Char.isAsciiHexDigit(): Boolean = isAsciiDigit() || this in 'a'..'f' || this in 'A'..'F'

private const val SUPPLEMENTARY_START = 0x10000
private const val SURROGATE_BITS = 10
private const val LOW_BITS = 0x3FF

/** [code] as UTF-16; null for a lone surrogate, which no text holds on its own. */
private fun codePointText(code: Int): String? = when {
    code in Char.MIN_SURROGATE.code..Char.MAX_SURROGATE.code -> null
    code < SUPPLEMENTARY_START -> code.toChar().toString()
    else -> {
        val offset = code - SUPPLEMENTARY_START
        charArrayOf(
            (Char.MIN_HIGH_SURROGATE.code + (offset shr SURROGATE_BITS)).toChar(),
            (Char.MIN_LOW_SURROGATE.code + (offset and LOW_BITS)).toChar(),
        ).concatToString()
    }
}
