// The file holds the recogniser and its two helpers, not just the one data class it returns.
@file:Suppress("MatchingDeclarationName")

package app.scribekey.ui.home.editor

import app.scribekey.markdown.BlockKind
import app.scribekey.markdown.Emphasis
import app.scribekey.markdown.parseMarkdown

/**
 * One `#tag` written in the text.
 *
 * @param start index of the `#`.
 * @param end index past the tag's last character.
 * @param tag the tag without its `#`.
 */
internal data class InlineHashtag(val start: Int, val end: Int, val tag: String)

/**
 * Segments of letters, marks, digits, `_` or `-`, joined by single `/`, then any trailing `/` or `-`
 * (not part of the tag), and then a character that cannot continue a tag (or the end of the text).
 * The `#` must open the text or follow whitespace, optionally through [TAG_OPENERS]; that is
 * checked in code with [Char.isWhitespace], since ICU and the JVM can disagree on `\s`.
 */
private val HASHTAG = Regex("""#([\p{L}\p{M}\p{N}_-]+(?:/[\p{L}\p{M}\p{N}_-]+)*)[/-]*(?![\p{L}\p{M}\p{N}_/-])""")

/** An opening bracket or emphasis marker a tag may sit just inside: `(#work)`, `**#work**`, `~~#old~~`. */
private const val TAG_OPENERS = "(*~"

/**
 * Every tag written inline: never in a code fence or a code span, never all digits, and never
 * longer than [MAX_TAG_LENGTH], which disqualifies it rather than truncating it.
 * A heading's `# ` has a space after the `#`, so it never matches.
 */
internal fun inlineHashtags(source: CharSequence): List<InlineHashtag> {
    if ('#' !in source) return emptyList()
    val document = parseMarkdown(source)
    val codeLines = document.lines.filter { it.kind == BlockKind.Code }
    val codeSpans = document.inline.filter { it.emphasis == Emphasis.Code }
    return HASHTAG.findAll(source).mapNotNull { match ->
        val start = match.range.first
        val tag = match.groupValues[1].trimEnd('-', '/')
        var opening = start
        while (opening > 0 && source[opening - 1] in TAG_OPENERS) opening--
        val accepted = (opening == 0 || source[opening - 1].isWhitespace()) &&
            tag.length <= MAX_TAG_LENGTH &&
            !tag.all(Char::isDigit) &&
            codeLines.none { start >= it.start && start <= it.end } &&
            codeSpans.none { start >= it.start && start < it.end }
        if (accepted) InlineHashtag(start, start + 1 + tag.length, tag) else null
    }.toList()
}

/** Tags in [after] that [before] does not have, ignoring case, in first-seen order and spelling. */
internal fun addedInlineTags(before: CharSequence, after: CharSequence): List<String> {
    val existing = inlineHashtags(before).map { it.tag.lowercase() }.toSet()
    return inlineHashtags(after).map { it.tag }
        .filter { it.lowercase() !in existing }
        .distinctBy(String::lowercase)
}

/**
 * [applied] plus each of [added], read through [tagEntry]: a tag already on this session is not
 * repeated, and a tag used elsewhere keeps its spelling there. Null when nothing new is added.
 */
internal fun mergedInlineTags(applied: List<String>, known: Collection<String>, added: List<String>): List<String>? {
    val merged = added.fold(applied) { tags, tag ->
        when (val entry = tagEntry(tag, tags, known)) {
            is TagEntry.Add -> tags + entry.tag
            else -> tags
        }
    }
    return merged.takeIf { it.size > applied.size }
}
