package app.scribekey.markdown

import kotlin.test.assertEquals
import kotlin.test.Test

/**
 * The drawn text and the styles on it are computed from two different passes over the same source,
 * and they have to agree to the character. A mapping that is off by one is not a cosmetic bug: the
 * styles go on through `addStyle`, which ends in `requireValidStyleRange` and throws.
 *
 * [drawn] is what the buffer would read after the rewrites, worked out the same way
 * `transformOutput` does it — last first, so each replacement's indices are still the source's.
 */
class MarkerRewritesTest {
    private fun drawn(source: String, selection: SourceRange): String {
        var text = source
        markerRewrites(source, selection).asReversed().forEach {
            text = text.replaceRange(it.start, it.end, it.replacement)
        }
        return text
    }

    /**
     * The cursor is always on some line, so "nowhere near it" needs a line to be on. Every test
     * that is about the drawn form parks it on a trailing one and drops that line from the result.
     */
    private fun away(source: String): String =
        drawn("$source\nx", SourceRange(source.length + 1)).removeSuffix("\nx")

    @Test
    fun `a bullet is drawn as a dot`() {
        assertEquals("• alpha\n• beta", away("- alpha\n* beta"))
    }

    @Test
    fun `a checklist is drawn as a box ticked or empty`() {
        assertEquals("☐ todo\n☑ done", away("- [ ] todo\n- [x] done"))
    }

    @Test
    fun `only the rendered checkbox resolves to a task toggle`() {
        val source = "- [ ] todo\nplain"
        val selection = SourceRange(source.length)

        assertEquals("- [x] todo\nplain", taskToggleAtDrawnOffset(source, selection, 0)?.applyTo(source))
        assertEquals("- [x] todo\nplain", taskToggleAtDrawnOffset(source, selection, 1)?.applyTo(source))
        assertEquals(null, taskToggleAtDrawnOffset(source, selection, 2))
        assertEquals(null, taskToggleAtDrawnOffset(source, selection, 5))
    }

    @Test
    fun `the cursor's own line keeps its checkbox hit target until the cursor is in the marker`() {
        val source = "- [ ] todo"

        assertEquals("- [x] todo", taskToggleAtDrawnOffset(source, SourceRange(8), 0)?.applyTo(source))
        assertEquals(null, taskToggleAtDrawnOffset(source, SourceRange(3), 0))
    }

    @Test
    fun `indentation is not part of a rendered checkbox hit target`() {
        val source = "  * [ ] todo\nplain"
        val selection = SourceRange(source.length)

        assertEquals(null, taskToggleAtDrawnOffset(source, selection, 1))
        assertEquals("  * [x] todo\nplain", taskToggleAtDrawnOffset(source, selection, 2)?.applyTo(source))
    }

    @Test
    fun `a heading loses its hashes and keeps its words`() {
        assertEquals("Standup", away("## Standup"))
    }

    @Test
    fun `emphasis delimiters are not drawn`() {
        assertEquals("run Kubernetes now", away("run **Kubernetes** now"))
        assertEquals("run Kubernetes now", away("run ==Kubernetes== now"))
    }

    @Test
    fun `indentation survives the symbol`() {
        assertEquals("    • alpha", away("    - alpha"))
    }

    @Test
    fun `numbers are left as they are because the number is the symbol`() {
        assertEquals("1. alpha", away("1. alpha"))
    }

    @Test
    fun `a cursor inside a list marker spells that marker out`() {
        val source = "- [ ] todo\n- [x] done"
        assertEquals("- [ ] todo\n☑ done", drawn(source, SourceRange(3)))
        assertEquals("☐ todo\n- [x] done", drawn(source, SourceRange(15)))
    }

    @Test
    fun `a list marker stays a symbol while its own text is edited`() {
        val source = "- [ ] todo\n- one"
        // At the start of the item's text, in it, and on a new item with nothing typed yet.
        assertEquals("☐ todo\n• one", drawn(source, SourceRange(6)))
        assertEquals("☐ todo\n• one", drawn(source, SourceRange(14)))
        assertEquals("☐ ", drawn("- [ ] ", SourceRange(6)))
    }

    @Test
    fun `a heading under the cursor still shows its hashes`() {
        assertEquals("## Standup", drawn("## Standup", SourceRange(5)))
    }

    @Test
    fun `a selection keeps a marker drawn unless one of its ends is inside it`() {
        val source = "- one\n- two\n- three"
        assertEquals("• one\n• two\n• three", drawn(source, SourceRange(2, 9)))
        assertEquals("• one\n- two\n• three", drawn(source, SourceRange(2, 7)))
    }

    @Test
    fun `an inline run on the cursor's line keeps its delimiters`() {
        val source = "a **bold** b\nc **bold** d"
        assertEquals("a **bold** b\nc bold d", drawn(source, SourceRange(4)))
    }

    @Test
    fun `the drawn length matches what the mapping predicts`() {
        val source = "## Standup\n- [ ] todo\n- alpha\nrun **fast** now\n1. last"
        listOf(SourceRange(0), SourceRange(15), SourceRange(40), SourceRange(2, 30)).forEach { selection ->
            val rewrites = markerRewrites(source, selection)
            assertEquals(drawn(source, selection).length, source.length + MarkerOffsets(rewrites).delta)
        }
    }

    @Test
    fun `empty rewrites leave offsets and delta unchanged`() {
        val offsets = MarkerOffsets(emptyList())
        assertEquals(0, offsets.delta)
        listOf(-5, 0, 1, 42, 1000).forEach { offset ->
            assertEquals(offset, offsets.map(offset))
        }
    }

    @Test
    fun `offsets before the first rewrite and after the last rewrite map cleanly`() {
        val rewrites = listOf(
            MarkerRewrite(5, 11, UNCHECKED_GLYPH), // delta -4
            MarkerRewrite(20, 22, ""), // delta -2
            MarkerRewrite(30, 31, ">>>"), // delta +2
        )
        val offsets = MarkerOffsets(rewrites)
        assertEquals(-4, offsets.delta)

        // Before the first rewrite
        assertEquals(0, offsets.map(0))
        assertEquals(4, offsets.map(4))
        assertEquals(5, offsets.map(5))

        // After the last rewrite
        assertEquals(27, offsets.map(31))
        assertEquals(46, offsets.map(50))
    }

    @Test
    fun `adjacent rewrites include every completed rewrite shift at the boundary`() {
        val rewrites = listOf(
            MarkerRewrite(2, 5, "x"), // delta -2, drawn [2, 3)
            MarkerRewrite(5, 8, "yyyy"), // delta +1, drawn [3, 7)
            MarkerRewrite(8, 10, ""), // delta -2, drawn [7, 7)
        )
        val offsets = MarkerOffsets(rewrites)
        assertEquals(-3, offsets.delta)

        assertEquals(2, offsets.map(2))
        assertEquals(3, offsets.map(3)) // inside first -> end of "x"
        assertEquals(3, offsets.map(4)) // inside first -> end of "x"
        assertEquals(3, offsets.map(5)) // boundary between first and second
        assertEquals(7, offsets.map(6)) // inside second -> end of "yyyy"
        assertEquals(7, offsets.map(7)) // inside second -> end of "yyyy"
        assertEquals(7, offsets.map(8)) // boundary between second and third
        assertEquals(7, offsets.map(9)) // inside third -> end of ""
        assertEquals(7, offsets.map(10)) // after third
        assertEquals(12, offsets.map(15))
    }

    @Test
    fun `zero-length rewrites shift offsets at and after their position`() {
        val rewrites = listOf(
            MarkerRewrite(4, 4, "AB"), // delta +2
            MarkerRewrite(4, 4, "CDE"), // delta +3 (consecutive zero-length at same offset)
            MarkerRewrite(4, 7, "x"), // delta -2 (adjacent non-empty rewrite)
            MarkerRewrite(10, 10, "!"), // delta +1
        )
        val offsets = MarkerOffsets(rewrites)
        assertEquals(4, offsets.delta)

        assertEquals(3, offsets.map(3))
        assertEquals(9, offsets.map(4)) // past both zero-length rewrites at 4, at start of [4, 7)
        assertEquals(10, offsets.map(5)) // inside [4, 7) -> 4 + 5 + 1 = 10
        assertEquals(10, offsets.map(6)) // inside [4, 7)
        assertEquals(10, offsets.map(7)) // at end of [4, 7)
        assertEquals(12, offsets.map(9))
        assertEquals(14, offsets.map(10)) // includes zero-length rewrite at 10
        assertEquals(15, offsets.map(11))
    }

    @Test
    fun `offsets strictly inside replaced ranges collapse to the replacement end`() {
        val rewrites = listOf(
            MarkerRewrite(0, 6, CHECKED_GLYPH), // [0, 6) -> 2 chars, delta -4
            MarkerRewrite(10, 14, ""), // [10, 14) -> 0 chars, delta -4
            MarkerRewrite(18, 20, "12345"), // [18, 20) -> 5 chars, delta +3
        )
        val offsets = MarkerOffsets(rewrites)
        assertEquals(-5, offsets.delta)

        assertEquals(0, offsets.map(0))
        for (inside in 1 until 6) {
            assertEquals(2, offsets.map(inside))
        }
        assertEquals(2, offsets.map(6))

        assertEquals(6, offsets.map(10))
        for (inside in 11 until 14) {
            assertEquals(6, offsets.map(inside))
        }
        assertEquals(6, offsets.map(14))

        assertEquals(10, offsets.map(18))
        assertEquals(15, offsets.map(19))
        assertEquals(15, offsets.map(20))
    }

    @Test
    fun `binary search matches linear reference on a document with thousands of markers`() {
        fun linearMap(rewrites: List<MarkerRewrite>, offset: Int): Int {
            var shift = 0
            val landed = rewrites.firstNotNullOfOrNull { rewrite ->
                when {
                    offset >= rewrite.end -> {
                        shift += rewrite.replacement.length - (rewrite.end - rewrite.start)
                        null
                    }
                    offset > rewrite.start -> rewrite.start + shift + rewrite.replacement.length
                    else -> offset + shift
                }
            }
            return landed ?: (offset + shift)
        }

        val rewrites = buildList {
            var pos = 0
            for (i in 0 until 3000) {
                when (i % 5) {
                    0 -> {
                        add(MarkerRewrite(pos, pos + 6, UNCHECKED_GLYPH))
                        pos += 14
                    }
                    1 -> {
                        add(MarkerRewrite(pos, pos + 2, ""))
                        pos += 2 // adjacent to next rewrite
                    }
                    2 -> {
                        add(MarkerRewrite(pos, pos, "+")) // zero-length rewrite
                        pos += 7
                    }
                    3 -> {
                        add(MarkerRewrite(pos, pos + 3, ""))
                        pos += 11
                    }
                    else -> {
                        add(MarkerRewrite(pos, pos + 2, BULLET_GLYPH))
                        pos += 9
                    }
                }
            }
        }
        val offsets = MarkerOffsets(rewrites)
        assertEquals(rewrites.sumOf { it.replacement.length - (it.end - it.start) }, offsets.delta)

        val sampledOffsets = buildList {
            add(0)
            for (i in rewrites.indices step 7) {
                val r = rewrites[i]
                if (r.start > 0) add(r.start - 1)
                add(r.start)
                if (r.end > r.start + 1) add(r.start + 1)
                add(r.end)
                add(r.end + 1)
            }
            add(rewrites.last().end + 25)
        }
        sampledOffsets.forEach { offset ->
            assertEquals(linearMap(rewrites, offset), offsets.map(offset), "mismatch at offset=$offset")
        }
    }

    @Test
    fun `pre-parsed document overload matches source-parsing overload`() {
        val source = "---\ntitle: Plan\n---\n# Heading\n- [ ] todo\n- [x] done\n> quoted **bold**\n```\ncode\n```\nend"
        val diagram = listOf(MarkerRewrite(source.indexOf("```"), source.lastIndexOf("```") + 3, " "))
        val selections = listOf(SourceRange(0), SourceRange(25), SourceRange(35), SourceRange(source.length))
        val modes = listOf(false to false, false to true, true to false, true to true)
        for (startsNote in listOf(true, false)) {
            val document = parseMarkdown(source, startsNote)
            for ((editing, quotes) in modes) {
                for (diagrams in listOf(emptyList(), diagram)) {
                    selections.forEach { selection ->
                        assertEquals(
                            markerRewrites(source, selection, editing, diagrams, startsNote, quotes),
                            markerRewrites(source, document, selection, editing, diagrams, quotes),
                        )
                    }
                }
            }
        }
    }
}
