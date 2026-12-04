package app.scribekey.markdown

import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.Test

/**
 * The parser is shared by the renderer and the toolbar, so every offset it returns is used both to
 * style text and to splice it. An offset outside the source is a crash in `addStyle`, not a
 * cosmetic bug — `requireValidStyleRange` throws.
 */
class MarkdownModelTest {

    @Test
    fun `classifies every heading level`() {
        (1..6).forEach { level ->
            val source = "#".repeat(level) + " Heading"
            val line = parseMarkdown(source).lines.single()
            assertEquals(BlockKind.Heading, line.kind)
            assertEquals(level, line.level)
            assertEquals(level + 1, line.markerEnd)
        }
    }

    @Test
    fun `a hash with no space is not a heading`() {
        assertEquals(BlockKind.Body, parseMarkdown("#nospace").lines.single().kind)
    }

    @Test
    fun `seven hashes is not a heading`() {
        assertEquals(BlockKind.Body, parseMarkdown("####### too deep").lines.single().kind)
    }

    @Test
    fun `recognises bullets the toolbar never writes`() {
        listOf("- a", "* a", "+ a").forEach { source ->
            assertEquals(BlockKind.Bullet, parseMarkdown(source).lines.single().kind)
        }
    }

    @Test
    fun `numbered lines carry their written number`() {
        val line = parseMarkdown("3. third").lines.single()
        assertEquals(BlockKind.Numbered, line.kind)
        assertEquals(3, line.level)
        assertEquals(3, line.markerEnd)
    }

    @Test
    fun `body lines put markerEnd at the line start so a splice has nothing to remove`() {
        val line = parseMarkdown("plain text").lines.single()
        assertEquals(line.start, line.markerEnd)
    }

    @Test
    fun `an empty line between blocks is its own body line`() {
        val lines = parseMarkdown("## One\n\n- two").lines
        assertEquals(3, lines.size)
        assertEquals(BlockKind.Body, lines[1].kind)
        assertEquals(lines[1].start, lines[1].end)
    }

    @Test
    fun `a marker cannot reach past the end of its own line`() {
        // "- " with nothing after it is a bullet; "-" alone followed by a newline is not, because
        // the required space would have to come from the next line.
        assertEquals(BlockKind.Body, parseMarkdown("-\nnext").lines.first().kind)
    }

    @Test
    fun `bold is recognised and italic uses underscores`() {
        val document = parseMarkdown("**bold** and _italic_")
        assertEquals(listOf(Emphasis.Bold, Emphasis.Italic), document.inline.map { it.emphasis })
    }

    @Test
    fun `snake case is not italic`() {
        assertTrue(parseMarkdown("call snake_case_name here").inline.isEmpty())
    }

    @Test
    fun `an unbalanced delimiter produces no span`() {
        assertTrue(parseMarkdown("**unclosed and _also").inline.isEmpty())
    }

    @Test
    fun `emphasis does not run across a line break`() {
        assertTrue(parseMarkdown("**start\nend**").inline.isEmpty())
    }

    @Test
    fun `italic inside bold is dropped so the same characters are not styled twice`() {
        val document = parseMarkdown("**outer _inner_ tail**")
        assertEquals(listOf(Emphasis.Bold), document.inline.map { it.emphasis })
    }

    @Test
    fun `every offset lies inside the source`() {
        val source = "## Heading\n\n- **one**\n2. _two_\nplain -- text\n"
        val document = parseMarkdown(source)
        document.lines.forEach {
            assertTrue(it.start in 0..source.length)
            assertTrue(it.end in it.start..source.length)
            assertTrue(it.markerEnd in it.start..it.end)
        }
        document.inline.forEach {
            assertTrue(it.start in 0..source.length)
            assertTrue(it.end in it.start..source.length)
        }
    }

    @Test
    fun `lineAt finds the line holding an offset`() {
        val source = "first\nsecond"
        assertEquals(0, parseMarkdown(source).lineAt(2).start)
        assertEquals(6, parseMarkdown(source).lineAt(8).start)
    }


    @Test
    fun `a checkbox is a task ticked or not`() {
        listOf("- [ ] todo" to false, "- [x] done" to true, "- [X] done" to true).forEach { (source, ticked) ->
            val line = parseMarkdown(source).lines.single()
            assertEquals(BlockKind.Task, line.kind)
            assertEquals(ticked, line.checked)
            assertEquals(6, line.markerEnd)
        }
    }

    @Test
    fun `indentation is counted and the marker starts after it`() {
        val line = parseMarkdown("    - alpha").lines.single()
        assertEquals(BlockKind.Bullet, line.kind)
        assertEquals(4, line.indent)
        assertEquals(6, line.markerEnd)
    }

    @Test
    fun `an indented body line puts markerEnd past its indentation`() {
        val line = parseMarkdown("  plain").lines.single()
        assertEquals(BlockKind.Body, line.kind)
        assertEquals(2, line.markerEnd - line.start)
    }

    @Test
    fun `a fence and everything between one pair is code`() {
        val lines = parseMarkdown("before\n```\nval x = 1\n```\nafter").lines
        assertEquals(
            listOf(BlockKind.Body, BlockKind.Code, BlockKind.Code, BlockKind.Code, BlockKind.Body),
            lines.map { it.kind },
        )
    }

    @Test
    fun `nothing inside a fenced block is parsed as emphasis`() {
        assertTrue(parseMarkdown("```\n**not bold**\n```").inline.isEmpty())
    }

    @Test
    fun `nothing inside inline code is parsed as emphasis either`() {
        val document = parseMarkdown("run `a **b** c` now")
        assertEquals(listOf(Emphasis.Code), document.inline.map { it.emphasis })
    }

    @Test
    fun `bold or italic around inline code keeps both runs`() {
        val source = "**a `b` c**"
        assertEquals(
            listOf(Emphasis.Bold to source, Emphasis.Code to "`b`"),
            parseMarkdown(source).inline.map { it.emphasis to source.substring(it.start, it.end) },
        )
        assertEquals(listOf(Emphasis.Italic, Emphasis.Code), parseMarkdown("_a `_`_").inline.map { it.emphasis })
    }

    @Test
    fun `a run that crosses a code span is still dropped`() {
        assertEquals(listOf(Emphasis.Code), parseMarkdown("**a `b** c`").inline.map { it.emphasis })
    }

    @Test
    fun `a spaced thematic break is body text and not a bullet`() {
        listOf("- - -", "* * *", " - - -", "*\t*\t*", "- - - -  ").forEach { source ->
            assertEquals(BlockKind.Body, parseMarkdown(source).lines.single().kind, source)
        }
        listOf("- text", "* text", "- -", "- - x", "- * -").forEach { source ->
            assertEquals(BlockKind.Bullet, parseMarkdown(source).lines.single().kind, source)
        }
    }

    @Test
    fun `a fence opened on a list item's line closes on its indented closing line`() {
        val lines = parseMarkdown("- a\n- ```\n  b\n\n  ```\n- c\nafter").lines
        assertEquals(
            listOf(
                BlockKind.Bullet, BlockKind.Bullet, BlockKind.Code, BlockKind.Code, BlockKind.Code,
                BlockKind.Bullet, BlockKind.Body,
            ),
            lines.map { it.kind },
        )
    }

    @Test
    fun `highlight and strikethrough are recognised`() {
        val document = parseMarkdown("==marked== and ~~gone~~")
        assertEquals(listOf(Emphasis.Highlight, Emphasis.Strikethrough), document.inline.map { it.emphasis })
    }
}
