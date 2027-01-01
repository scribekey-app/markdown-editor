package app.scribekey.markdown

import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.Test

/**
 * The toolbar parses only the cursor's lines on each keystroke. These hold that shortcut to the
 * whole-document parse it replaced, at every caret position and selection in documents built to
 * break it: fences opened and closed above the cursor, a line that reads differently inside one,
 * runs at line edges and empty pairs.
 */
class MarkdownLinesTest {

    private val documents = listOf(
        "",
        "plain",
        "## Standup\n- **bold** item\n1. one\n- [x] done",
        "intro\n```\n**not bold**\n- not a bullet\n```\n- bullet _it_",
        "````kotlin\nval a = 1\n```\nstill code\n````\n# after",
        "```\nunterminated\n## still code",
        "a **** b\n__\n==mark== ~~gone~~ `code`",
        "_edge_\n**x**\n\n  - nested\n\t1. tab",
        "text ``` inline ticks\n```\nfenced\n```\n==h==",
        "- a\n- ```\n  **not bold**\n  ```\n- c **b `x` y**\n* * *",
        "see [label](https://a.b) and `[code](https://a.b)`",
    )

    @Test
    fun `the cursor's lines read as the same lines of the whole document`() {
        forEverySelection { source, selection ->
            val whole = parseMarkdown(source)
            val local = parseMarkdownLines(source, selection.min, selection.max)
            assertEquals(
                whole.linesIn(selection.min, selection.max),
                local.linesIn(selection.min, selection.max),
                "lines of '$source' at $selection",
            )
            val wholeRuns = whole.inline.filter { run ->
                local.lines.any { run.start >= it.start && run.end <= it.end }
            }
            assertEquals(wholeRuns, local.inline, "runs of '$source' at $selection")
        }
    }

    @Test
    fun `active formats match a whole-document parse at every selection`() {
        forEverySelection { source, selection ->
            assertEquals(
                wholeDocumentActiveFormats(source, selection),
                activeFormats(source, selection),
                "'$source' at $selection",
            )
        }
    }

    @Test
    fun `active formats read a CharSequence in place`() {
        val source = StringBuilder("intro\n```\n**code**\n```\n## Heading **bold**")
        val formats = activeFormats(source, SourceRange(source.length - 3))
        assertEquals(2, formats.headingLevel)
        assertTrue(Emphasis.Bold in formats.emphasis)
        assertTrue(activeFormats(source, SourceRange(12)).codeBlock)
    }

    @Test
    fun `the task toggle under the caret matches a whole-document parse`() {
        val source = "```\n- [ ] not a task\n```\n- [ ] a task\n- [x] done"
        assertEquals(null, taskToggleAtSourceOffset(source, 8, SourceRange(8)))
        assertEquals(TextEdit(28, 29, "x", SourceRange(30)), taskToggleAtSourceOffset(source, 30, SourceRange(30)))
        assertEquals(" ", taskToggleAtSourceOffset(source, source.length, SourceRange(source.length))?.replacement)
    }

    @Test
    fun `parseMarkdownLines never reads beyond windowEnd on a 10000-line note`() {
        val note = List(10_000) { i -> "Line $i ordinary body text without fences" }.joinToString("\n")
        val line1Start = note.indexOf('\n') + 1
        val line1End = note.indexOf('\n', line1Start)
        var maxReadIndex = -1
        var readsPastWindowEnd = 0
        val counting = CountingCharSequence(note) { index ->
            if (index > maxReadIndex) maxReadIndex = index
            if (index > line1End) readsPastWindowEnd++
        }

        val doc = parseMarkdownLines(counting, line1Start, line1Start + 5)

        assertEquals(1, doc.lines.size)
        assertEquals(0, readsPastWindowEnd, "Read past windowEnd=$line1End (maxReadIndex=$maxReadIndex)")
        assertTrue(maxReadIndex <= line1End, "Expected maxReadIndex <= $line1End but was $maxReadIndex")
    }

    @Test
    fun `bounded search helpers respect range edges and invalid bounds`() {
        assertEquals(-1, "abc".indexOfChar('a', startIndex = 2, endExclusive = 2))
        assertEquals(-1, "abc".indexOfChar('a', startIndex = -1, endExclusive = 3))
        assertEquals(-1, "abc".indexOfChar('a', startIndex = 0, endExclusive = 4))
        assertEquals(-1, "abc".indexOfChar('c', startIndex = 0, endExclusive = 2))
        assertEquals(2, "abc".indexOfChar('c', startIndex = 0, endExclusive = 3))

        assertEquals(-1, "```".indexOfBounded("```", startIndex = 0, endExclusive = 2))
        assertEquals(0, "```".indexOfBounded("```", startIndex = 0, endExclusive = 3))
        assertEquals(-1, "```".indexOfBounded("```", startIndex = -1, endExclusive = 3))
        assertEquals(-1, "```".indexOfBounded("```", startIndex = 0, endExclusive = 4))

        // 3-character fence ending right before lineStart still opens the fence.
        val source = "```\ncode line\nplain tail"
        val line1Start = source.indexOf('\n') + 1
        val doc = parseMarkdownLines(source, line1Start, line1Start + 4)
        assertEquals(BlockKind.Code, doc.lines.single().kind)
    }

    private class CountingCharSequence(
        private val delegate: CharSequence,
        private val offset: Int = 0,
        override val length: Int = delegate.length,
        private val onRead: (Int) -> Unit,
    ) : CharSequence {
        override fun get(index: Int): Char {
            onRead(offset + index)
            return delegate[offset + index]
        }

        override fun subSequence(startIndex: Int, endIndex: Int): CharSequence =
            CountingCharSequence(delegate, offset + startIndex, endIndex - startIndex, onRead)

        override fun toString(): String {
            for (i in 0 until length) onRead(offset + i)
            return delegate.subSequence(offset, offset + length).toString()
        }
    }

    private fun forEverySelection(check: (String, SourceRange) -> Unit) {
        documents.forEach { source ->
            for (start in 0..source.length) {
                for (end in start..source.length) check(source, SourceRange(start, end))
            }
        }
    }

    /** What [activeFormats] computed before it parsed only the selection's lines. */
    private fun wholeDocumentActiveFormats(source: String, selection: SourceRange): ActiveFormats {
        val document = parseMarkdown(source)
        val lines = document.linesIn(selection.min, selection.max)
        val inside = document.inline.filter { selection.min >= it.start && selection.max <= it.end }
        val heading = lines.all { it.kind == BlockKind.Heading }
        return ActiveFormats(
            headingLevel = lines.map { it.level }.distinct().singleOrNull()?.takeIf { heading },
            emphasis = Emphasis.entries.filterTo(mutableSetOf()) { emphasis ->
                inside.any { it.emphasis == emphasis } ||
                    emptyEmphasisAt(source, selection, emphasis.marker) != null
            },
            bullet = lines.all { it.kind == BlockKind.Bullet },
            numbered = lines.all { it.kind == BlockKind.Numbered },
            task = lines.all { it.kind == BlockKind.Task },
            codeBlock = lines.all { it.kind == BlockKind.Code },
            link = linkAt(source, selection, document) != null,
        )
    }
}
