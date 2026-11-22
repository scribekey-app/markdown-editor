package app.scribekey.markdown

import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.Test

class ListItemDropTest {

    private val list = "- a\n- b\n  - b1\n- c\n- d"

    private fun drop(source: String, item: String, target: String) =
        listItemDrop(source, source.indexOf(item), source.indexOf(target))

    @Test
    fun `a drop on the next sibling moves down one`() {
        assertEquals(1, drop(list, "- a", "- b")?.by)
    }

    @Test
    fun `a drop two siblings down moves down two and applies`() {
        val by = drop(list, "- a", "- c")!!.by

        assertEquals(2, by)
        assertEquals("- b\n  - b1\n- c\n- a\n- d", moveListItem(list, SourceRange(0), 0, by)?.applyTo(list))
    }

    @Test
    fun `a drop up moves up`() {
        assertEquals(-3, drop(list, "- d", "- a")?.by)
    }

    @Test
    fun `a drop on the item's own block is nothing as moveListItem refuses 0`() {
        assertNull(drop(list, "- b", "- b"))
        assertNull(drop(list, "- b", "  - b1"))
        assertNull(moveListItem(list, SourceRange(0), list.indexOf("- b"), 0))
    }

    @Test
    fun `a drop on a sibling's child lands on that sibling beside its whole block`() {
        val drop = drop(list, "- a", "  - b1")!!

        assertEquals(1, drop.by)
        assertEquals(list.indexOf("- b"), drop.start)
        assertEquals(list.indexOf("b1") + 2, drop.end)
    }

    @Test
    fun `a drop outside the run is nothing`() {
        val gap = "- a\n- b\n\n- c"
        val heading = "- a\n- b\n# H\n- c"

        assertNull(drop(gap, "- a", "- c"))
        assertNull(listItemDrop(gap, 0, gap.indexOf("\n\n") + 1))
        assertNull(drop(heading, "- a", "- c"))
        assertNull(drop(heading, "- a", "# H"))
    }

    @Test
    fun `a drop on another parent's child is nothing`() {
        val nested = "- a\n  - a1\n  - a2\n- b\n  - b1"

        assertNull(drop(nested, "  - a1", "  - b1"))
        assertEquals(1, drop(nested, "  - a1", "  - a2")?.by)
    }

    @Test
    fun `a line that is not an item drags nothing`() {
        assertNull(listItemDrop("Intro\n- a\n- b", 0, 8))
    }
}
