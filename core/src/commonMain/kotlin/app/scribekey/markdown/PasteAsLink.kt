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

/** Why a link address entered in a dialog cannot be saved. */
enum class LinkUrlError {
    /** The address field is blank. */
    Empty,

    /** The address contains spaces or control characters. */
    Whitespace,

    /** The address uses a scheme other than `http`, `https`, or `mailto`. */
    Scheme,

    /** The address is missing a valid host or recipient. */
    Host,
}

/** Normalized link address ready for Markdown, or the [error] explaining why it was rejected. */
data class LinkUrlResult(
    val url: String?,
    val error: LinkUrlError?,
) {
    val isValid: Boolean get() = url != null
}

private const val SCHEME_SEPARATOR = "://"
private const val MIN_TLD_LENGTH = 2

/**
 * Normalizes and validates a link address entered in a dialog.
 *
 * Explicit `http`, `https`, and `mailto` schemes are accepted when they have a non-empty host or
 * recipient. Valid bare domains (e.g. `example.com/docs`) receive an `https://` prefix, and valid
 * bare email addresses (e.g. `user@example.com`) receive a `mailto:` prefix. Any normalized result
 * is guaranteed to pass [safeLinkUrl].
 */
fun normalizeLinkUrl(input: String): LinkUrlResult = LinkUrlNormalizer.normalize(input)

private object LinkUrlNormalizer {
    fun normalize(input: String): LinkUrlResult {
        val trimmed = input.trim()
        return when {
            trimmed.isEmpty() -> LinkUrlResult(url = null, error = LinkUrlError.Empty)
            trimmed.any { it <= ' ' || PhoneUnicode.isWhitespace(it) } ->
                LinkUrlResult(url = null, error = LinkUrlError.Whitespace)
            else -> normalizeNonBlank(trimmed)
        }
    }

    private fun normalizeNonBlank(trimmed: String): LinkUrlResult {
        val colon = trimmed.indexOf(':')
        val hasExplicitScheme = colon > 0 && isSchemePrefix(trimmed, colon) && !isHostWithPort(trimmed, colon)
        return if (hasExplicitScheme) {
            validateExplicitScheme(trimmed, colon)
        } else {
            normalizeSchemeless(trimmed)
        }
    }

    private fun validateExplicitScheme(trimmed: String, colon: Int): LinkUrlResult {
        val scheme = trimmed.substring(0, colon).lowercase()
        return if (scheme != "http" && scheme != "https" && scheme != "mailto") {
            LinkUrlResult(url = null, error = LinkUrlError.Scheme)
        } else {
            val safe = safeLinkUrl(trimmed)
            if (safe != null) {
                LinkUrlResult(url = safe, error = null)
            } else {
                LinkUrlResult(url = null, error = LinkUrlError.Host)
            }
        }
    }

    private fun normalizeSchemeless(trimmed: String): LinkUrlResult {
        val candidate = when {
            isBareEmail(trimmed) -> "mailto:$trimmed"
            isBareDomain(trimmed) -> "https://$trimmed"
            else -> null
        }
        val safe = candidate?.let(::safeLinkUrl)
        return if (safe != null) {
            LinkUrlResult(url = safe, error = null)
        } else {
            LinkUrlResult(url = null, error = LinkUrlError.Host)
        }
    }

    private fun isSchemePrefix(text: String, colon: Int): Boolean =
        (text[0] in 'a'..'z' || text[0] in 'A'..'Z') &&
            (1 until colon).all { c ->
                val ch = text[c]
                ch in 'a'..'z' || ch in 'A'..'Z' || ch.isAsciiDigit() || ch in "+-."
            }

    private fun isHostWithPort(text: String, colon: Int): Boolean {
        val hasValidHost = !text.startsWith(SCHEME_SEPARATOR, startIndex = colon) &&
            isValidDomainHost(text.substring(0, colon))
        val portEnd = text.indexOfAny(charArrayOf('/', '?', '#'), startIndex = colon + 1)
            .let { if (it == -1) text.length else it }
        val port = text.substring(colon + 1, portEnd)
        return hasValidHost && port.isNotEmpty() && port.all { it.isAsciiDigit() }
    }

    private fun isBareEmail(text: String): Boolean {
        val at = text.indexOf('@')
        val hasSingleAt = at > 0 && at == text.lastIndexOf('@') && at < text.lastIndex
        return hasSingleAt && text.none { it in "/?#" } && isValidDomainHost(text.substring(at + 1))
    }

    private fun isBareDomain(text: String): Boolean {
        val hostEnd = text.indexOfAny(charArrayOf('/', '?', '#', ':'))
            .let { if (it == -1) text.length else it }
        return hostEnd > 0 && isValidDomainHost(text.substring(0, hostEnd))
    }

    private fun isValidDomainHost(host: String): Boolean {
        val dot = host.lastIndexOf('.')
        val labels = if (dot > 0 && dot < host.lastIndex) host.split('.') else emptyList()
        val tld = labels.lastOrNull().orEmpty()
        return labels.isNotEmpty() &&
            labels.all(::isValidDomainLabel) &&
            tld.length >= MIN_TLD_LENGTH &&
            tld.all { it in 'a'..'z' || it in 'A'..'Z' }
    }

    private fun isValidDomainLabel(label: String): Boolean =
        label.isNotEmpty() &&
            label.first() != '-' &&
            label.last() != '-' &&
            label.all {
                it in 'a'..'z' || it in 'A'..'Z' || it.isAsciiDigit() || it == '-' || PhoneUnicode.isLetter(it.code)
            }
}

/**
 * [url] trimmed and validated for opening, or null when its scheme is missing, malformed, or not
 * one of the allowed safe schemes (`http`, `https`, `mailto`).
 */
fun safeLinkUrl(url: String): String? {
    val trimmed = url.trim()
    val colon = trimmed.indexOf(':')
    val hasControlOrSpace = trimmed.any { it <= ' ' || PhoneUnicode.isWhitespace(it) }
    return if (trimmed.isEmpty() || hasControlOrSpace || colon <= 0) {
        null
    } else {
        when (trimmed.substring(0, colon).lowercase()) {
            "http", "https" -> {
                val authorityStart = colon + SCHEME_SEPARATOR.length
                val hasHost = trimmed.startsWith(SCHEME_SEPARATOR, startIndex = colon) &&
                    trimmed.length > authorityStart &&
                    trimmed[authorityStart] !in "/?#:"
                trimmed.takeIf { hasHost }
            }
            "mailto" -> trimmed.takeIf { it.length > colon + 1 }
            else -> null
        }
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
        val open = source.indexOf('[', at).takeIf { it in at until line.end } ?: break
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
    val close = source.indexOf(']', open + 1)
        .takeIf { it in (open + 1) until lineEnd }
        ?.takeUnless { closeIndex ->
            val nestedOpen = source.indexOf('[', open + 1)
            nestedOpen in (open + 1) until closeIndex && !codeSpans.containsOffset(nestedOpen)
        }
    val paren = close?.plus(1)?.takeIf { it < lineEnd && source[it] == '(' }
    val end = paren?.let { start -> findClosingParen(source, start, lineEnd) }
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

private fun findClosingParen(source: CharSequence, openParen: Int, lineEnd: Int): Int? {
    var depth = 0
    var i = openParen + 1
    while (i < lineEnd) {
        when (source[i]) {
            '\\' -> i++
            '(' -> depth++
            ')' -> if (depth == 0) return i else depth--
        }
        i++
    }
    return null
}

private fun List<InlineSpan>.containsOffset(offset: Int): Boolean =
    any { offset in it.start until it.end }
