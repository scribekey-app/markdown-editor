package app.scribekey.markdown

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * One example from a published spec. [source] names the file and version, [number] is the example's
 * number in that file, as the spec numbers them.
 */
internal class SpecExample(
    val source: String,
    val section: String,
    val number: Int,
    val markdown: String,
    val html: String,
) {
    val id: String get() = "$source #$number"
}

/** Examples that share one reason. [ids] are `SpecExample.id`s. */
internal class Cause(val heading: String, val reason: String, val ids: List<String>)

private const val COMMONMARK_COUNT = 652
private const val GFM_SPEC_COUNT = 24
private const val GFM_EXTENSIONS_COUNT = 30
private const val MIN_AGREEING_WITH_COUNTS = 100

private val ALL_EXAMPLES: List<SpecExample> = COMMONMARK_EXAMPLES + GFM_SPEC_EXAMPLES + GFM_EXTENSIONS_EXAMPLES

private val ITEM_KINDS = setOf(BlockKind.Bullet, BlockKind.Numbered, BlockKind.Task)

private val HEADING_TAGS = (1..MAX_HEADING_LEVEL).map { "<h$it>" }

private fun count(text: String, needle: String): Int {
    var found = 0
    var from = text.indexOf(needle)
    while (from != -1) {
        found++
        from = text.indexOf(needle, from + needle.length)
    }
    return found
}

/** The expected HTML without its `<pre>` blocks, so `<code>` counts inline code only. */
private fun withoutPre(html: String): String {
    val kept = StringBuilder()
    var from = 0
    while (true) {
        val open = html.indexOf("<pre", from)
        if (open == -1) break
        kept.append(html, from, open)
        val close = html.indexOf("</pre>", open)
        if (close == -1) return kept.toString()
        from = close + "</pre>".length
    }
    return kept.append(html, from, html.length).toString()
}

/** Every `<input ...>` tag in [html] that is a checkbox. */
private fun checkboxTags(html: String): List<String> {
    val tags = mutableListOf<String>()
    var from = html.indexOf("<input")
    while (from != -1) {
        val end = html.indexOf('>', from).let { if (it == -1) html.length else it }
        val tag = html.substring(from, end)
        if (tag.contains("type=\"checkbox\"")) tags += tag
        from = html.indexOf("<input", end)
    }
    return tags
}

/** What the expected HTML says the parser must report: the tag-count table in #2087. */
internal fun expectedCounts(html: String): Map<String, Int> {
    val inline = withoutPre(html)
    val boxes = checkboxTags(html)
    return HEADING_TAGS.mapIndexed { index, tag -> "h${index + 1}" to count(html, tag) }.toMap() + mapOf(
        "items" to count(html, "<li>"),
        "tasks" to boxes.size,
        "ticked" to boxes.count { it.contains("checked") },
        "code lines" to count(html, "<pre><code"),
        "quotes" to count(html, "<blockquote>"),
        "bold" to count(inline, "<strong>"),
        "italic" to count(inline, "<em>"),
        "strikethrough" to count(inline, "<del>"),
        "code" to count(inline, "<code>"),
    )
}

internal fun reportedCounts(document: MarkdownDocument): Map<String, Int> {
    val lines = document.lines
    fun spans(emphasis: Emphasis) = document.inline.count { it.emphasis == emphasis }
    return (1..MAX_HEADING_LEVEL).associate { level ->
        "h$level" to lines.count { it.kind == BlockKind.Heading && it.level == level }
    } + mapOf(
        "items" to lines.count { it.kind in ITEM_KINDS },
        "tasks" to lines.count { it.kind == BlockKind.Task },
        "ticked" to lines.count { it.kind == BlockKind.Task && it.checked },
        "code lines" to lines.count { it.kind == BlockKind.Code },
        "quotes" to quoteCount(lines),
        "bold" to spans(Emphasis.Bold),
        "italic" to spans(Emphasis.Italic),
        "strikethrough" to spans(Emphasis.Strikethrough),
        "code" to spans(Emphasis.Code),
    )
}

/**
 * How many `<blockquote>`s the parser's quote lines stand for: each run of quote lines opens as many
 * as its first line is deep, and one more each time a line goes deeper than the line above it.
 */
private fun quoteCount(lines: List<MarkdownLine>): Int {
    var count = 0
    var depth = 0
    lines.forEach { line ->
        val level = if (line.kind == BlockKind.Quote) line.level else 0
        if (level > depth) count += level - depth
        depth = level
    }
    return count
}

/**
 * Where the parser's report and the expected HTML part, one entry per count, or empty when they
 * agree. Each count must match exactly, except code: a fenced block's fences count as lines too, so
 * the parser agrees when it reports at least one code line for each `<pre><code`.
 */
internal fun differences(markdown: String, html: String): List<String> {
    val expected = expectedCounts(html)
    val reported = reportedCounts(parseMarkdown(markdown))
    return expected.mapNotNull { (name, wanted) ->
        val got = reported.getValue(name)
        val agrees = if (name == "code lines") got >= wanted else got == wanted
        if (agrees) null else "$name: expected $wanted, parser $got"
    }
}

/** Check 1: the parser answers any input, its lines tile the source, and every offset is inside it. */
internal fun unsafeParse(markdown: String): List<String> {
    val document = try {
        parseMarkdown(markdown)
    } catch (thrown: Exception) {
        return listOf("threw $thrown")
    }
    val length = markdown.length
    val lines = document.lines
    val gaps = lines.zipWithNext().filter { (line, next) -> next.start != line.end + 1 }
        .map { (line, next) -> "line ${line.start}..${line.end} is followed by ${next.start}" }
    val badLines = lines.filter { it.markerEnd !in it.start..it.end || it.end > length }
        .map { "line ${it.start}..${it.end} has marker end ${it.markerEnd}" }
    val badRuns = document.inline.filter { it.start < 0 || it.start >= it.end || it.end > length }
        .map { "${it.emphasis} run ${it.start}..${it.end} is outside the source" }
    val ends = buildList {
        if (lines.firstOrNull()?.start != 0) add("the first line does not start at 0")
        if (lines.lastOrNull()?.end != length) add("the last line does not end at $length")
    }
    return ends + gaps + badLines + badRuns
}

class MarkdownSpecConformanceTest {
    @Test
    fun `the spec files hold every example the issue counted`() {
        assertEquals(COMMONMARK_COUNT, COMMONMARK_EXAMPLES.size, "CommonMark")
        assertEquals(GFM_SPEC_COUNT, GFM_SPEC_EXAMPLES.size, "GFM spec.txt tagged with an extension")
        assertEquals(GFM_EXTENSIONS_COUNT, GFM_EXTENSIONS_EXAMPLES.size, "GFM extensions.txt")
        assertEquals(ALL_EXAMPLES.size, ALL_EXAMPLES.map { it.id }.toSet().size, "example ids repeat")
    }

    @Test
    fun `the parser is safe on every example`() {
        val unsafe = ALL_EXAMPLES.flatMap { example -> unsafeParse(example.markdown).map { "${example.id}: $it" } }
        assertTrue(unsafe.isEmpty(), "Unsafe parses:\n" + unsafe.joinToString("\n"))
    }

    @Test
    fun `every example agrees or is listed with its reason`() {
        val listed = MARKDOWN_KNOWN_DIFFERENCES.flatMap { cause -> cause.ids.map { it to cause.reason } }
        val ids = ALL_EXAMPLES.map { it.id }.toSet()
        val problems = mutableListOf<String>()

        listed.groupBy({ it.first }, { it.second }).filterValues { it.size > 1 }.forEach { (id, reasons) ->
            problems += "Listed more than once: $id ($reasons)"
        }
        listed.filter { it.first !in ids }.forEach { (id, _) -> problems += "Listed but not a spec example: $id" }

        val reasons = listed.toMap()
        ALL_EXAMPLES.forEach { example ->
            val found = differences(example.markdown, example.html)
            val listedReason = reasons[example.id]
            when {
                found.isNotEmpty() && listedReason == null ->
                    problems += "Unlisted difference: ${example.id} [${example.section}] ${found.joinToString("; ")}"
                found.isEmpty() && listedReason != null ->
                    problems += "Stale row, it now agrees: ${example.id} ($listedReason)"
            }
        }
        assertTrue(problems.isEmpty(), "Known differences are out of date:\n" + problems.joinToString("\n"))
    }

    @Test
    fun `the parser agrees on examples that count something`() {
        // A parser that reported nothing would still match every example whose HTML counts no tag.
        val agreeing = ALL_EXAMPLES.count { example ->
            expectedCounts(example.html).values.any { it > 0 } && differences(example.markdown, example.html).isEmpty()
        }
        assertTrue(agreeing >= MIN_AGREEING_WITH_COUNTS, "Only $agreeing examples with a counted tag agree")
    }

    @Test
    fun `the judge reads the expected HTML tags`() {
        val task = "<li><input checked=\"\" disabled=\"\" type=\"checkbox\"> b</li>"
        val all = "# a\n\n- [x] b\n\n**c** _d_ ~~e~~ `f`"
        val allHtml = "<h1>a</h1>\n<ul>\n$task\n</ul>\n" +
            "<p><strong>c</strong> <em>d</em> <del>e</del> <code>f</code></p>\n"
        assertEquals(emptyList(), differences(all, allHtml))
        assertEquals(listOf("h1: expected 1, parser 0"), differences("a", "<h1>a</h1>\n"))
        assertEquals(listOf("h2: expected 0, parser 1"), differences("## a", "<p>## a</p>\n"))
        val code = "<pre><code>a\n</code></pre>\n"
        assertEquals(listOf("code lines: expected 1, parser 0"), differences("    a", code))
        assertEquals(emptyList(), differences("```\na\n```", code))
        assertEquals(emptyList(), differences("```\n`a`\n```", "<pre><code>`a`\n</code></pre>\n"))
        val unticked = "<ul>\n<li><input checked=\"\" type=\"checkbox\"> a</li>\n</ul>\n"
        assertEquals(listOf("ticked: expected 1, parser 0"), differences("- [ ] a", unticked))
        val nested = "<blockquote>\n<p>a</p>\n<blockquote>\n<p>b</p>\n</blockquote>\n</blockquote>\n"
        assertEquals(emptyList(), differences("> a\n>\n> > b", nested))
        assertEquals(listOf("quotes: expected 2, parser 1"), differences("> a\n>\n> b", nested))
    }
}
