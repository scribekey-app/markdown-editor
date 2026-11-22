package app.scribekey.ui.home.editor

import app.scribekey.markdown.editor.ListItemLabels
import app.scribekey.markdown.editor.caretItemActions
import app.scribekey.markdown.editor.listItemActions
import androidx.compose.ui.text.TextRange
import org.junit.Assert.assertEquals
import org.junit.Test

class ListItemActionsTest {

    private val labels = ListItemLabels(
        check = { "Check $it" },
        uncheck = { "Uncheck $it" },
        moveUp = { "Move $it up" },
        moveDown = { "Move $it down" },
        caretCheck = "Check item",
        caretUncheck = "Uncheck item",
        caretUp = "Move item up",
        caretDown = "Move item down",
    )

    private fun labelsFor(source: String, start: Int = 0, end: Int = source.length) =
        listItemActions(source, start, end, TextRange.Zero, labels).map { it.label }

    @Test
    fun `each item offers its check and the moves it can make`() {
        val source = "# Plan\n- [ ] milk\n- [x] eggs\n- bread"

        assertEquals(
            listOf(
                "Check milk", "Move milk down",
                "Uncheck eggs", "Move eggs up", "Move eggs down",
                "Move bread up",
            ),
            labelsFor(source),
        )
    }

    @Test
    fun `a check action flips only the box and a move swaps the items`() {
        val source = "- [ ] milk\n- [x] eggs"
        val actions = listItemActions(source, 0, source.length, TextRange.Zero, labels).associateBy { it.label }

        assertEquals("- [x] milk\n- [x] eggs", actions.getValue("Check milk").edit.applyTo(source))
        assertEquals("- [ ] milk\n- [ ] eggs", actions.getValue("Uncheck eggs").edit.applyTo(source))
        assertEquals("- [x] eggs\n- [ ] milk", actions.getValue("Move milk down").edit.applyTo(source))
    }

    @Test
    fun `only items starting in the range are offered`() {
        val source = "- one\n- two\n- three"
        val second = source.indexOf("- two")

        assertEquals(listOf("Move two up", "Move two down"), labelsFor(source, second, second + "- two".length))
    }

    @Test
    fun `numbered items move and an item with no text is left out`() {
        assertEquals(listOf("Move a down", "Move b up"), labelsFor("1. a\n2. b"))
        assertEquals(listOf("Move b up"), labelsFor("- \n- b"))
    }

    @Test
    fun `long item text is cut short in its label`() {
        val words = "a".repeat(60)

        assertEquals("Check ${"a".repeat(40)}…", labelsFor("- [ ] $words").single())
    }

    @Test
    fun `the caret offers its task's tick then its moves, and nothing off a list`() {
        val source = "Intro\n- [ ] milk\n- [ ] eggs"
        val onEggs = TextRange(source.indexOf("eggs"))

        assertEquals(
            listOf("Check item", "Move item up"),
            caretItemActions(source, onEggs, labels).map { it.label },
        )
        assertEquals(
            listOf("Uncheck item"),
            caretItemActions("- [x] done", TextRange(7), labels).map { it.label },
        )
        assertEquals(emptyList<String>(), caretItemActions(source, TextRange(2), labels).map { it.label })
        assertEquals(
            listOf("Move item down"),
            caretItemActions("1) a\n2) b", TextRange(1), labels).map { it.label },
        )
    }

    @Test
    fun `parenthesised numbers are items and labels read the words, not the syntax`() {
        assertEquals(
            listOf("Move a down", "Move b up"),
            labelsFor("1) a\n2) b"),
        )
        assertEquals(
            listOf("Check Buy milk now", "Move Buy milk now down", "Move snake_case up"),
            labelsFor("- [ ] **Buy** [milk](https://x.com) `now`\n- snake_case"),
        )
    }

    @Test
    fun `a long checklist offers actions for up to forty items`() {
        val source = (1..45).joinToString("\n") { "- [ ] item $it" }
        val checks = labelsFor(source).filter { it.startsWith("Check ") }

        assertEquals(40, checks.size)
        assertEquals("Check item 40", checks.last())
    }
}
