package app.scribekey.ui.home.editor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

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
}
