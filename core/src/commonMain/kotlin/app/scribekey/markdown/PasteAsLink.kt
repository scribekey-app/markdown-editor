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

/**
 * One inline markdown link `[text](url)` on a single line, in source coordinates.
 *
 * @param start index of the opening `[`.
 * @param end index past the closing `)`.
 * @param text the visible label between `[` and `]`.
 * @param url the destination between `(` and `)`.
 */
data class LinkSpan(
    val start: Int,
    val end: Int,
    val text: String,
    val url: String,
) {
    /** Index of the first character of the visible label, immediately after `[`. */
    val labelStart: Int get() = start + 1

    /** Index past the last character of the visible label (the index of `]`). */
    val labelEnd: Int get() = start + 1 + text.length
}

/**
 * [url] trimmed and validated for opening, or null when its scheme is missing, malformed, or not
 * one of the allowed safe schemes (`http`, `https`, `mailto`).
 */
fun safeLinkUrl(url: String): String? {
    val trimmed = url.trim()
    val colon = trimmed.indexOf(':')
    if (colon <= 0 || trimmed.any { it <= ' ' || PhoneUnicode.isWhitespace(it) }) return null
    return when (trimmed.substring(0, colon).lowercase()) {
        "http", "https" -> {
            val authorityStart = colon + 3
            val hasSlashes = trimmed.length > authorityStart &&
                trimmed[colon + 1] == '/' &&
                trimmed[colon + 2] == '/'
            if (hasSlashes && trimmed[authorityStart] != '/') trimmed else null
        }
        "mailto" -> if (trimmed.length > colon + 1) trimmed else null
        else -> null
    }
}

/**
 * The markdown link enclosing [selection], or null when the selection is outside any link, spans
 * multiple lines, or sits inside a code block, YAML frontmatter, or inline code run.
 *
 * Only the lines [selection] touches are parsed ([parseMarkdownLines]), so per-keystroke checks
 * stay fast on long transcripts.
 */
fun linkAt(source: CharSequence, selection: SourceRange): LinkSpan? {
    val document = parseMarkdownLines(source, selection.min, selection.max)
    return linkAt(source, selection, document)
}

internal fun linkAt(source: CharSequence, selection: SourceRange, document: MarkdownDocument): LinkSpan? {
    val line = document.linesIn(selection.min, selection.max)
        .singleOrNull()
        ?.takeIf { selection.min >= 0 && selection.max <= source.length }
        ?.takeUnless { it.kind == BlockKind.Code || it.start < (document.frontmatter?.end ?: 0) }
        ?: return null
    return document.links.firstOrNull { span ->
        span.start >= line.start && span.end <= line.end &&
            selection.min >= span.start && selection.max <= span.end
    }
}

private fun touchesLinkOrCode(source: String, selection: SourceRange): Boolean {
    val document = parseMarkdown(source)
    val line = document.lineAt(selection.min)
    val codeSpans = document.inline.filter { it.emphasis == Emphasis.Code }
    fun overlaps(start: Int, end: Int) = selection.min < end && selection.max > start
    return line.kind == BlockKind.Code ||
        codeSpans.any { overlaps(it.start, it.end) } ||
        linksOn(source, line, codeSpans).any { overlaps(it.start, it.end) }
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

/**
 * Every `[text](address)` on [line], read without a regex, skipping any candidate whose delimiter
 * falls inside one of [codeSpans].
 */
internal fun linksOn(
    source: CharSequence,
    line: MarkdownLine,
    codeSpans: List<InlineSpan> = emptyList(),
): List<LinkSpan> {
    val links = mutableListOf<LinkSpan>()
    var at = line.markerEnd
    while (at < line.end) {
        val open = source.indexOfChar('[', at, line.end)
        if (open == -1) break
        val span = if (codeSpans.containsOffset(open)) null else scanLinkFrom(source, open, line.end, codeSpans)
        if (span != null) {
            links += span
            at = span.end
        } else {
            at = open + 1
        }
    }
    return links
}

private fun scanLinkFrom(
    source: CharSequence,
    open: Int,
    lineEnd: Int,
    codeSpans: List<InlineSpan>,
): LinkSpan? {
    val close = source.indexOfChar(']', open + 1, lineEnd)
        .takeIf { it != -1 }
        ?.takeUnless { closeIndex ->
            val nestedOpen = source.indexOfChar('[', open + 1, closeIndex)
            nestedOpen != -1 && !codeSpans.containsOffset(nestedOpen)
        }
    val paren = close?.plus(1)?.takeIf { it < lineEnd && source[it] == '(' }
    val end = paren?.let { start -> source.indexOfChar(')', start + 1, lineEnd).takeIf { it != -1 } }
    val delimitersClear = close != null &&
        paren != null &&
        end != null &&
        !codeSpans.containsOffset(close) &&
        !codeSpans.containsOffset(paren) &&
        !codeSpans.containsOffset(end)
    return if (delimitersClear) {
        LinkSpan(
            start = open,
            end = end + 1,
            text = source.subSequence(open + 1, close).toString(),
            url = source.subSequence(paren + 1, end).toString(),
        )
    } else {
        null
    }
}

private fun List<InlineSpan>.containsOffset(offset: Int): Boolean =
    any { offset in it.start until it.end }
