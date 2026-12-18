// The file holds the recogniser and its two helpers, not just the one data class it returns.
@file:Suppress("MatchingDeclarationName")

package app.scribekey.markdown

import app.scribekey.enhancement.PhoneUnicode

/**
 * One `#tag` written in the text.
 *
 * @param start index of the `#`.
 * @param end index past the tag's last character.
 * @param tag the tag without its `#`.
 */
data class InlineHashtag(val start: Int, val end: Int, val tag: String)

/**
 * Segments of letters, marks, digits, `_` or `-`, joined by single `/`, then any trailing `/` or `-`
 * (not part of the tag), and then a character that cannot continue a tag (or the end of the text).
 * The `#` must open the text or follow whitespace, optionally through [TAG_OPENERS]; that is
 * checked in code with the phone's [PhoneUnicode.isWhitespace], since ICU and the JVM can disagree on `\s`.
 */
private val HASHTAG = Regex("""#([\p{L}\p{M}\p{N}_-]+(?:/[\p{L}\p{M}\p{N}_-]+)*)[/-]*(?![\p{L}\p{M}\p{N}_/-])""")

/** The longest tag, in characters: a longer one is not a tag, inline or typed as a chip. */
const val MAX_TAG_LENGTH = 40

/** An opening bracket or emphasis marker a tag may sit just inside: `(#work)`, `**#work**`, `~~#old~~`. */
private const val TAG_OPENERS = "(*~"

/**
 * Every tag written inline: never in frontmatter, a code fence or a code span, never all digits, and never
 * longer than [MAX_TAG_LENGTH], which disqualifies it rather than truncating it.
 * A heading's `# ` has a space after the `#`, so it never matches.
 */
fun inlineHashtags(source: CharSequence, startsNote: Boolean = true): List<InlineHashtag> {
    if ('#' !in source) return emptyList()
    val document = parseMarkdown(source, startsNote)
    val frontmatterEnd = document.frontmatter?.end ?: 0
    val codeExclusion = CodeExclusionCursor(
        codeLines = document.lines.filter { it.kind == BlockKind.Code },
        codeSpans = document.inline.filter { it.emphasis == Emphasis.Code },
    )
    return HASHTAG.findAll(source).mapNotNull { match ->
        val start = match.range.first
        val tag = match.groupValues[1].trimEnd('-', '/')
        var opening = start
        while (opening > 0 && source[opening - 1] in TAG_OPENERS) opening--
        val accepted = (opening == 0 || PhoneUnicode.isWhitespace(source[opening - 1])) &&
            tag.length <= MAX_TAG_LENGTH &&
            !tag.all { PhoneUnicode.isDecimalDigit(it.code) } &&
            start >= frontmatterEnd &&
            !codeExclusion.contains(start)
        if (accepted) InlineHashtag(start, start + 1 + tag.length, tag) else null
    }.toList()
}

private class CodeExclusionCursor(
    private val codeLines: List<MarkdownLine>,
    private val codeSpans: List<InlineSpan>,
) {
    private var lineIndex = 0
    private var spanIndex = 0

    fun contains(offset: Int): Boolean {
        while (lineIndex < codeLines.size && codeLines[lineIndex].end < offset) lineIndex++
        while (spanIndex < codeSpans.size && codeSpans[spanIndex].end <= offset) spanIndex++
        val inCodeLine = lineIndex < codeLines.size && offset >= codeLines[lineIndex].start
        val inCodeSpan = spanIndex < codeSpans.size && offset >= codeSpans[spanIndex].start
        return inCodeLine || inCodeSpan
    }
}

/** Tags in [after] that [before] does not have, ignoring case, in first-seen order and spelling. */
fun addedInlineTags(before: CharSequence, after: CharSequence): List<String> {
    val existing = inlineHashtags(before).map { it.tag.lowercase() }.toSet()
    return inlineHashtags(after).map { it.tag }
        .filter { it.lowercase() !in existing }
        .distinctBy(String::lowercase)
}
