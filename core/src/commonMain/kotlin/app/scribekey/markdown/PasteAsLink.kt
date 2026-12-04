package app.scribekey.markdown

import app.scribekey.enhancement.PhoneUnicode

/**
 * A web address pasted over a selection, written as the Link control writes it: `[selection](address)`.
 *
 * Null whenever the paste stays plain: nothing selected, a selection holding a line break or only
 * blanks, a selection touching an existing link, a code span or a code block, or pasted text that is
 * not one web address. Only `http://` and `https://` text counts, as in the protected-span scanner:
 * a bare domain (`example.com`) pastes as text, because it is also how people write a file name or a
 * sentence that ends without a space (#2123, #2122).
 */
fun pasteAsLink(source: String, selection: SourceRange, pasted: String): TextEdit? {
    if (selection.collapsed || selection.max > source.length) return null
    val address = pasted.trim()
    val selected = source.substring(selection.min, selection.max)
    val linkable = isWebAddress(address) &&
        selected.isNotBlank() &&
        selected.none { it == '\n' || it == '\r' } &&
        !touchesLinkOrCode(source, selection)
    return if (linkable) insertLink(selection, selected, address) else null
}

private fun isWebAddress(text: String): Boolean {
    val scheme = listOf("https://", "http://").firstOrNull { text.startsWith(it) } ?: return false
    return text.length > scheme.length && text.none { PhoneUnicode.isWhitespace(it) }
}

private fun touchesLinkOrCode(source: String, selection: SourceRange): Boolean {
    val document = parseMarkdown(source)
    val line = document.lineAt(selection.min)
    fun overlaps(start: Int, end: Int) = selection.min < end && selection.max > start
    return line.kind == BlockKind.Code ||
        document.inline.any { it.emphasis == Emphasis.Code && overlaps(it.start, it.end) } ||
        linksOn(source, line).any { overlaps(it.first, it.last + 1) }
}

/** Every `[text](address)` on [line], read as `\[[^\]]*]\([^)]*\)` without a regex. */
private fun linksOn(source: String, line: MarkdownLine): List<IntRange> {
    val links = mutableListOf<IntRange>()
    var at = line.start
    while (at < line.end) {
        val open = source.indexOf('[', at).takeIf { it in at until line.end } ?: break
        val close = source.indexOf(']', open).takeIf { it in open until line.end }
        val paren = close?.plus(1)?.takeIf { it < line.end && source[it] == '(' }
        val end = paren?.let { start -> source.indexOf(')', start).takeIf { it in start until line.end } }
        if (end != null) links += open..end
        at = (end ?: open) + 1
    }
    return links
}
