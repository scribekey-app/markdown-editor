package app.scribekey.ui.home.editor

import app.scribekey.markdown.editor.DefaultToolbar
import app.scribekey.markdown.editor.FormatAction
import app.scribekey.markdown.editor.decodeToolbar
import app.scribekey.markdown.editor.encodeToolbar
import app.scribekey.markdown.editor.isActive
import app.scribekey.markdown.editor.moved
import app.scribekey.markdown.editor.toggledVisibility
import app.scribekey.markdown.Emphasis
import app.scribekey.markdown.ActiveFormats
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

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
    fun `every control hidden is a real arrangement, not an absent one`() {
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
    fun `a control the stored row predates is appended, visible`() {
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
    fun `indent, outdent and link never read as on`() {
        val everything = ActiveFormats(
            headingLevel = 2,
            emphasis = Emphasis.entries.toSet(),
            bullet = true,
            numbered = true,
            task = true,
            codeBlock = true,
        )
        listOf(FormatAction.Indent, FormatAction.Outdent, FormatAction.Link).forEach {
            assertTrue(!it.isActive(everything))
        }
    }
}
