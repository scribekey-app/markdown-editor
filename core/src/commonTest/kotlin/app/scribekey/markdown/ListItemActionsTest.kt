package app.scribekey.markdown

import kotlin.test.Test
import kotlin.test.assertEquals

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
        listItemActions(source, start, end, SourceRange(0), labels).map { it.label }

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
        val actions = listItemActions(source, 0, source.length, SourceRange(0), labels).associateBy { it.label }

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
    fun `the caret offers its task's tick then its moves and nothing off a list`() {
        val source = "Intro\n- [ ] milk\n- [ ] eggs"
        val onEggs = SourceRange(source.indexOf("eggs"))

        assertEquals(
            listOf("Check item", "Move item up"),
            caretItemActions(source, onEggs, labels).map { it.label },
        )
        assertEquals(
            listOf("Uncheck item"),
            caretItemActions("- [x] done", SourceRange(7), labels).map { it.label },
        )
        assertEquals(emptyList<String>(), caretItemActions(source, SourceRange(2), labels).map { it.label })
        assertEquals(
            listOf("Move item down"),
            caretItemActions("1) a\n2) b", SourceRange(1), labels).map { it.label },
        )
    }

    @Test
    fun `parenthesised numbers are items and labels read the words not the syntax`() {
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

    @Test
    fun `read mode descriptors match listItemActions labels order and resolved edits`() {
        val cases = listOf(
            "# Plan\n- [ ] milk\n- [x] eggs\n- bread",
            "1. first\n2. second\n3. third",
            "1) alpha\n2) beta\n3) gamma",
            """
                - parent one
                  - child a
                  - child b
                - parent two
                  - [ ] nested task
                  - [x] nested done
            """.trimIndent(),
            (1..45).joinToString("\n") { "- [ ] item $it" },
        )
        for (source in cases) {
            val selection = SourceRange(source.length / 2)
            val expected = listItemActions(source, 0, source.length, selection, labels)
            val descriptors = listItemActionDescriptors(source, 0, source.length, labels)

            assertEquals(expected.map { it.label }, descriptors.map { it.label })
            val resolved = descriptors.map { descriptor ->
                ListItemAction(
                    descriptor.label,
                    requireNotNull(resolveListItemAction(source, selection, descriptor)),
                )
            }
            assertEquals(expected, resolved)
        }
    }

    @Test
    fun `caret descriptors match caretItemActions labels order and resolved edits`() {
        val source = listOf(
            "Intro",
            "- [ ] milk",
            "- [x] eggs",
            "  - [ ] nested one",
            "  - [x] nested two",
            "- bread",
            "",
            "1. first",
            "2. second",
            "",
            "1) alpha",
            "2) beta",
        ).joinToString("\n")
        val offsets = listOf(
            source.indexOf("Intro"),
            source.indexOf("milk"),
            source.indexOf("eggs"),
            source.indexOf("nested one"),
            source.indexOf("nested two"),
            source.indexOf("bread"),
            source.indexOf("first"),
            source.indexOf("second"),
            source.indexOf("alpha"),
            source.indexOf("beta"),
        )
        for (offset in offsets) {
            val selection = SourceRange(offset)
            val expected = caretItemActions(source, selection, labels)
            val descriptors = caretItemActionDescriptors(source, offset, labels)

            assertEquals(expected.map { it.label }, descriptors.map { it.label })
            val resolved = descriptors.map { descriptor ->
                assertEquals(null, descriptor.lineStart)
                ListItemAction(
                    descriptor.label,
                    requireNotNull(resolveListItemAction(source, selection, descriptor)),
                )
            }
            assertEquals(expected, resolved)
        }
    }

    @Test
    fun `typing inside a task item keeps caret descriptors equal across keystrokes`() {
        var source = "- [ ] first\n- [ ] milk\n- [ ] third"
        var caret = source.indexOf("milk") + "milk".length
        val initial = caretItemActionDescriptors(source, caret, labels)
        assertEquals(
            listOf(
                ListItemActionDescriptor("Check item", ListItemActionKind.ToggleTask),
                ListItemActionDescriptor("Move item up", ListItemActionKind.MoveUp),
                ListItemActionDescriptor("Move item down", ListItemActionKind.MoveDown),
            ),
            initial,
        )

        for (ch in " and fresh eggs") {
            source = source.substring(0, caret) + ch + source.substring(caret)
            caret++
            assertEquals(initial, caretItemActionDescriptors(source, caret, labels))
        }
    }

    @Test
    fun `fieldItemActionDescriptors skips caretOffset lambda in read mode`() {
        val source = "- [ ] milk\n- [x] eggs"
        var caretReads = 0
        val descriptors = fieldItemActionDescriptors(source, caret = false, caretOffset = {
            caretReads++
            0
        }, labels = labels)

        assertEquals(0, caretReads)
        assertEquals(listItemActionDescriptors(source, 0, source.length, labels), descriptors)
    }
}
