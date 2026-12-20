package app.scribekey.markdown

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The stored row outlives the version that wrote it, so the two cases that matter are a control
 * this build no longer has and one it has gained. Getting either wrong loses the user's arrangement
 * on an update, which is the one thing a customisable toolbar must not do.
 */
class ToolbarLayoutTest {

    @Test
    fun `an arrangement survives a round trip`() {
        val arranged = toggledVisibility(moved(DefaultToolbar, index = 3, up = true), index = 0)
        assertEquals(arranged, decodeToolbar(encodeToolbar(arranged)))
    }

    @Test
    fun `nothing stored means the default row`() {
        assertEquals(DefaultToolbar, decodeToolbar(null))
        assertEquals(DefaultToolbar, decodeToolbar(""))
    }

    @Test
    fun `every control hidden is a real arrangement and not an absent one`() {
        val allHidden = DefaultToolbar.map { it.copy(visible = false) }
        assertEquals(allHidden, decodeToolbar(encodeToolbar(allHidden)))
    }

    @Test
    fun `a control this build does not have is dropped`() {
        val decoded = decodeToolbar("Bold,Semaphore,Italic")
        assertEquals(FormatAction.Bold, decoded.first().action)
        assertEquals(FormatAction.Italic, decoded[1].action)
    }

    @Test
    fun `a control the stored row predates is appended visible`() {
        val decoded = decodeToolbar("Bold,-Italic")
        assertEquals(FormatAction.entries.size, decoded.size)
        assertEquals(FormatAction.Bold, decoded.first().action)
        assertTrue(decoded.drop(2).all { it.visible })
    }

    @Test
    fun `moving past either end changes nothing`() {
        assertEquals(DefaultToolbar, moved(DefaultToolbar, index = 0, up = true))
        assertEquals(DefaultToolbar, moved(DefaultToolbar, index = DefaultToolbar.lastIndex, up = false))
    }

    @Test
    fun `moving up swaps with the neighbour and leaves the rest alone`() {
        val moved = moved(DefaultToolbar, index = 1, up = true)
        assertEquals(DefaultToolbar[1], moved[0])
        assertEquals(DefaultToolbar[0], moved[1])
        assertEquals(DefaultToolbar.drop(2), moved.drop(2))
    }

    @Test
    fun `indent and outdent never read as on while link follows active link state`() {
        val everything = ActiveFormats(
            headingLevel = 2,
            emphasis = Emphasis.entries.toSet(),
            bullet = true,
            numbered = true,
            task = true,
            codeBlock = true,
            link = true,
        )
        listOf(FormatAction.Indent, FormatAction.Outdent).forEach {
            assertTrue(!it.isActive(everything))
        }
        assertTrue(FormatAction.Link.isActive(everything))
        assertTrue(!FormatAction.Link.isActive(everything.copy(link = false)))
    }

    @Test
    fun `each direct control writes the same splice as the edit it names`() {
        val source = "plan the week"
        val word = SourceRange(9, 13)
        assertEquals(toggleEmphasis(source, word, Emphasis.Bold), FormatAction.Bold.directEdit(source, word))
        assertEquals(toggleBlock(source, word, BlockKind.Task), FormatAction.Checklist.directEdit(source, word))
        assertEquals("plan the **week**", FormatAction.Bold.directEdit(source, word)!!.applyTo(source))
        assertEquals("- [ ] plan the week", FormatAction.Checklist.directEdit(source, word)!!.applyTo(source))
    }

    @Test
    fun `heading and link ask first so they have no direct edit`() {
        assertNull(FormatAction.Heading.directEdit("text", SourceRange(0)))
        assertNull(FormatAction.Link.directEdit("text", SourceRange(0)))
    }

    @Test
    fun `the heading menu writes a level or takes the heading off`() {
        assertEquals("### Plan", pickHeading("Plan", SourceRange(2), 3).applyTo("Plan"))
        assertEquals("Plan", pickHeading("## Plan", SourceRange(5), null).applyTo("## Plan"))
    }

    @Test
    fun `heading sizes step down from one and a half times body text`() {
        assertEquals(1.5f, headingScale(1))
        assertEquals(1.0f, headingScale(4))
        assertEquals(0.88f, headingScale(6))
        assertEquals(headingScale(6), headingScale(9), "past the last level keeps its size")
    }
}
