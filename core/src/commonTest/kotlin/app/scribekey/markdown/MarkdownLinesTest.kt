package app.scribekey.ui.home.editor

import androidx.compose.ui.text.TextRange
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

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
    )

    @Test
    fun `the cursor's lines read as the same lines of the whole document`() {
        forEverySelection { source, selection ->
            val whole = parseMarkdown(source)
            val local = parseMarkdownLines(source, selection.min, selection.max)
            assertEquals(
                "lines of '$source' at $selection",
                whole.linesIn(selection.min, selection.max),
                local.linesIn(selection.min, selection.max),
            )
            val wholeRuns = whole.inline.filter { run ->
                local.lines.any { run.start >= it.start && run.end <= it.end }
            }
            assertEquals("runs of '$source' at $selection", wholeRuns, local.inline)
        }
    }

    @Test
    fun `active formats match a whole-document parse at every selection`() {
        forEverySelection { source, selection ->
            assertEquals(
                "'$source' at $selection",
                wholeDocumentActiveFormats(source, selection),
                activeFormats(source, selection),
            )
        }
    }

    @Test
    fun `active formats read a CharSequence in place`() {
        val source = StringBuilder("intro\n```\n**code**\n```\n## Heading **bold**")
        val formats = activeFormats(source, TextRange(source.length - 3))
        assertEquals(2, formats.headingLevel)
        assertTrue(Emphasis.Bold in formats.emphasis)
        assertTrue(activeFormats(source, TextRange(12)).codeBlock)
    }

    @Test
    fun `the task toggle under the caret matches a whole-document parse`() {
        val source = "```\n- [ ] not a task\n```\n- [ ] a task\n- [x] done"
        assertEquals(null, taskToggleAtSourceOffset(source, 8, TextRange(8)))
        assertEquals(TextEdit(28, 29, "x", TextRange(30)), taskToggleAtSourceOffset(source, 30, TextRange(30)))
        assertEquals(" ", taskToggleAtSourceOffset(source, source.length, TextRange(source.length))?.replacement)
    }

    private fun forEverySelection(check: (String, TextRange) -> Unit) {
        documents.forEach { source ->
            for (start in 0..source.length) {
                for (end in start..source.length) check(source, TextRange(start, end))
            }
        }
    }

    /** What [activeFormats] computed before it parsed only the selection's lines. */
    private fun wholeDocumentActiveFormats(source: String, selection: TextRange): ActiveFormats {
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
        )
    }
}
