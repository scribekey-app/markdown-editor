package app.scribekey.markdown

import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.Test
import kotlin.time.Duration
import kotlin.time.measureTime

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

    private fun linearMap(rewrites: List<MarkerRewrite>, offset: Int): Int {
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

    @Test
    fun `binary search matches linear reference on a document with thousands of markers`() {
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

    private fun referenceBlockRewrite(source: CharSequence, line: MarkdownLine, editing: Boolean): MarkerRewrite? {
        val indent = source.subSequence(line.start, line.start + line.indent).toString()
        return when (line.kind) {
            BlockKind.Heading -> MarkerRewrite(line.start, line.markerEnd, indent)
            BlockKind.Bullet -> MarkerRewrite(line.start, line.markerEnd, indent + BULLET_GLYPH)
            BlockKind.Task ->
                MarkerRewrite(line.start, line.markerEnd, indent + if (line.checked) CHECKED_GLYPH else UNCHECKED_GLYPH)
            BlockKind.Code -> MarkerRewrite(line.start, minOf(line.end + 1, source.length), "").takeIf {
                !editing && line.level > 0
            }
            BlockKind.Body, BlockKind.Numbered, BlockKind.Quote -> null
        }
    }

    private fun referenceStaysDrawn(line: MarkdownLine, selection: SourceRange): Boolean {
        val marker = line.start until line.markerEnd
        return (line.kind == BlockKind.Bullet || line.kind == BlockKind.Task) &&
            selection.min !in marker && selection.max !in marker
    }

    private fun referenceMarkerRewrites(
        source: CharSequence,
        document: MarkdownDocument,
        selection: SourceRange,
        editing: Boolean = true,
        diagrams: List<MarkerRewrite> = emptyList(),
        quotes: Boolean = false,
    ): List<MarkerRewrite> {
        val editingLines = if (editing) document.linesIn(selection.min, selection.max).toSet() else emptySet()
        val quoteDepths = if (quotes) blockQuoteDepths(document.lines) else emptyMap()
        val blocks = document.lines
            .filterNot { it in editingLines && !referenceStaysDrawn(it, selection) }
            .mapNotNull { line ->
                if (line.kind == BlockKind.Quote) {
                    quoteDepths[line.start]?.let { quoteRewrite(source, line, it) }
                } else {
                    referenceBlockRewrite(source, line, editing)
                }
            }
        val delimiters = document.inline
            .filterNot { span -> editingLines.any { span.start >= it.start && span.start <= it.end } }
            .flatMap {
                listOf(
                    MarkerRewrite(it.start, it.start + it.markerLength, ""),
                    MarkerRewrite(it.end - it.markerLength, it.end, ""),
                )
            }
        val markers = (blocks + delimiters).sortedBy { it.start }
        if (diagrams.isEmpty()) return markers
        val outside = markers.filter { marker -> diagrams.none { marker.start < it.end && marker.end > it.start } }
        return (outside + diagrams).sortedBy { it.start }
    }

    private fun buildLargeDocument(lineCount: Int): String = buildString {
        for (i in 0 until lineCount) {
            if (i > 0) append('\n')
            when (i % 5) {
                0 -> append("## Heading $i **bold$i**")
                1 -> append("- bullet $i _italic${i}_")
                2 -> append("- [ ] task $i ==hi$i==")
                3 -> append("> quote $i ~~strike$i~~")
                else -> append("plain $i `code$i`")
            }
        }
    }

    private fun buildDiagrams(document: MarkdownDocument, count: Int): List<MarkerRewrite> {
        val step = (document.lines.size / count).coerceAtLeast(1)
        return buildList {
            for (i in 0 until count) {
                val line = document.lines[(i * step) % document.lines.size]
                add(MarkerRewrite(line.start, line.end, " "))
                if (i % 4 == 0 && line.end > line.start + 4) {
                    // Add an overlapping diagram to exercise interval merging.
                    add(MarkerRewrite(line.start + 2, line.end + 1, " "))
                }
            }
        }.asReversed()
    }

    private fun medianDuration(warmups: Int = 3, samples: Int = 11, block: () -> Unit): Duration {
        repeat(warmups) { block() }
        val timings = List(samples) { measureTime(block) }.sorted()
        return timings[samples / 2]
    }

    @Test
    fun `markerRewrites matches reference implementation across selections quotes and diagrams`() {
        val source = listOf(
            "---",
            "title: Plan",
            "---",
            "# Heading **one**",
            "",
            "- bullet _two_",
            "  * nested `code`",
            "- [ ] todo ==three==",
            "- [x] done ~~four~~",
            "> quote **five**",
            ">> nested _six_",
            "```",
            "fenced **not bold**",
            "```",
            "trailing **seven**",
        ).joinToString("\n")
        val document = parseMarkdown(source)
        val emptyLineOffset = document.lines.first { it.start == it.end }.start
        val taskLine = document.lines.first { it.kind == BlockKind.Task }
        val quoteStart = source.indexOf("> quote")
        val fenceStart = source.indexOf("```")
        val fenceEnd = source.lastIndexOf("```") + 3

        val selections = listOf(
            SourceRange(0),
            SourceRange(source.length),
            SourceRange(emptyLineOffset),
            SourceRange(taskLine.start + 2),
            SourceRange(taskLine.markerEnd),
            SourceRange(taskLine.start, quoteStart + 5),
            SourceRange(quoteStart + 5, taskLine.start),
            SourceRange(0, source.length),
        )
        val diagramSets = listOf(
            emptyList(),
            listOf(MarkerRewrite(fenceStart, fenceEnd, " ")),
            // Unsorted, overlapping, nested, adjacent, and zero-length diagrams.
            listOf(
                MarkerRewrite(fenceStart, fenceEnd, " "),
                MarkerRewrite(quoteStart + 4, fenceStart, " "),
                MarkerRewrite(taskLine.start, quoteStart + 8, " "),
                MarkerRewrite(taskLine.start + 2, taskLine.end, " "),
                MarkerRewrite(emptyLineOffset, emptyLineOffset, " "),
            ),
        )
        val modes = listOf(false to false, false to true, true to false, true to true)
        for ((editing, quotes) in modes) {
            for (diagrams in diagramSets) {
                for (selection in selections) {
                    assertEquals(
                        referenceMarkerRewrites(source, document, selection, editing, diagrams, quotes),
                        markerRewrites(source, document, selection, editing, diagrams, quotes),
                        "mismatch for editing=$editing quotes=$quotes diagrams=${diagrams.size} selection=$selection",
                    )
                }
            }
        }
    }

    @Test
    fun `select all on a 1000-line document matches reference and scales linearly`() {
        val source = buildLargeDocument(lineCount = 1000)
        val document = parseMarkdown(source)
        assertEquals(1000, document.lines.size)
        assertEquals(1000, document.inline.size)

        val selectAll = SourceRange(0, source.length)
        val diagrams = buildDiagrams(document, count = 200)

        assertEquals(
            referenceMarkerRewrites(source, document, selectAll, editing = true, quotes = true),
            markerRewrites(source, document, selectAll, editing = true, quotes = true),
        )
        assertEquals(
            referenceMarkerRewrites(source, document, selectAll, editing = true, diagrams = diagrams, quotes = true),
            markerRewrites(source, document, selectAll, editing = true, diagrams = diagrams, quotes = true),
        )

        val medianNoDiagrams = medianDuration {
            markerRewrites(source, document, selectAll, editing = true, quotes = true)
        }
        val medianWithDiagrams = medianDuration {
            markerRewrites(source, document, selectAll, editing = true, diagrams = diagrams, quotes = true)
        }
        assertTrue(
            medianNoDiagrams.inWholeMilliseconds < 100,
            "Expected linear Select All under 100ms, got $medianNoDiagrams",
        )
        assertTrue(
            medianWithDiagrams.inWholeMilliseconds < 100,
            "Expected linear Select All with diagrams under 100ms, got $medianWithDiagrams",
        )
    }

    private fun assertPrecomputedMatchesSource(
        source: String,
        document: MarkdownDocument,
        selection: SourceRange,
        editing: Boolean,
        diagrams: List<MarkerRewrite>,
        startsNote: Boolean,
    ) {
        val rewrites = markerRewrites(source, document, selection, editing, diagrams)
        val drawnLength = source.length + MarkerOffsets(rewrites).delta
        for (drawnOffset in 0..drawnLength) {
            assertEquals(
                taskToggleAtDrawnOffset(source, selection, drawnOffset, editing, diagrams, startsNote),
                taskToggleAtDrawnOffset(source, document, rewrites, selection, drawnOffset),
                "taskToggle mismatch drawn=$drawnOffset editing=$editing",
            )
            assertEquals(
                listGlyphLineAt(source, drawnOffset, editing, selection, diagrams, startsNote),
                listGlyphLineAt(source, document, rewrites, drawnOffset),
                "listGlyphLineAt mismatch drawn=$drawnOffset editing=$editing",
            )
        }
    }

    @Test
    fun `precomputed taskToggleAtDrawnOffset listGlyphLineAt and listNumberLineAt match source overloads`() {
        val source = """
            ---
            title: Plan
            ---
            # Heading **bold**
            - [ ] first task
              - [x] nested task
            - bullet item
            1. numbered dot
            2) numbered paren
            ```mermaid
            graph TD
            A-->B
            ```
            - [ ] task after diagram
            plain text
        """.trimIndent()
        val fenceStart = source.indexOf("```mermaid")
        val fenceEnd = source.indexOf("```", fenceStart + 3) + 3
        val diagram = listOf(MarkerRewrite(fenceStart, fenceEnd, " "))
        val taskStart = source.indexOf("- [ ] first")
        val selections = listOf(
            SourceRange(0),
            SourceRange(taskStart + 2), // cursor inside task marker
            SourceRange(taskStart + 7), // cursor in task text
            SourceRange(source.length),
        )
        val configs = listOf(false to emptyList(), false to diagram, true to emptyList(), true to diagram)
        for (startsNote in listOf(true, false)) {
            val document = parseMarkdown(source, startsNote)
            for (at in 0..source.length step 3) {
                assertEquals(
                    listNumberLineAt(source, at, startsNote),
                    listNumberLineAt(source, document, at),
                )
            }
            for ((editing, diagrams) in configs) {
                selections.forEach { selection ->
                    assertPrecomputedMatchesSource(source, document, selection, editing, diagrams, startsNote)
                }
            }
        }
    }

    private fun buildBenchmarkNoteWithLinks(lineCount: Int): String = buildString {
        for (i in 0 until lineCount) {
            if (i > 0) append('\n')
            when (i % 4) {
                0 -> append("- [ ] Task $i with **bold$i** and [docs $i](https://example.com/$i)")
                1 -> append("- Bullet $i with _italic${i}_ and ==mark$i==")
                2 -> append("1. Numbered $i with ~~strike$i~~ and `code$i`")
                else -> append("Plain paragraph $i linking [guide $i](https://scribekey.app/$i) here")
            }
        }
    }

    private fun runBaselineTouchHitTest(
        source: String,
        selection: SourceRange,
        linkDrawnOffset: Int,
        plainDrawnOffset: Int,
    ): Int {
        val t1 = taskToggleAtDrawnOffset(source, selection, linkDrawnOffset, editing = true)
        val t2 = taskToggleAtDrawnOffset(source, selection, plainDrawnOffset, editing = true)
        val glyph = listGlyphLineAt(source, linkDrawnOffset, editing = true, selection = selection)
        val linkDown = collapsedLinkUrlAtDrawnOffset(source, selection, linkDrawnOffset, editing = true)
        val linkUp = collapsedLinkUrlAtDrawnOffset(source, selection, linkDrawnOffset, editing = true)
        return (t1?.start ?: 0) + (t2?.start ?: 0) + (glyph?.start ?: 0) +
            (linkDown?.length ?: 0) + (linkUp?.length ?: 0)
    }

    private fun runPrecomputedTouchHitTest(
        source: String,
        selection: SourceRange,
        linkDrawnOffset: Int,
        plainDrawnOffset: Int,
    ): Int {
        val document = parseMarkdown(source)
        val rewrites = markerRewrites(source, document, selection, editing = true)
        val offsets = MarkerOffsets(rewrites)
        val t1 = taskToggleAtDrawnOffset(source, document, rewrites, selection, linkDrawnOffset)
        val t2 = taskToggleAtDrawnOffset(source, document, rewrites, selection, plainDrawnOffset)
        val glyph = listGlyphLineAt(source, document, rewrites, linkDrawnOffset)
        val linkDown = collapsedLinkUrlAtDrawnOffset(
            document, rewrites, selection, linkDrawnOffset, editing = true, offsets = offsets,
        )
        val linkUp = collapsedLinkUrlAtDrawnOffset(
            document, rewrites, selection, linkDrawnOffset, editing = true, offsets = offsets,
        )
        return (t1?.start ?: 0) + (t2?.start ?: 0) + (glyph?.start ?: 0) +
            (linkDown?.length ?: 0) + (linkUp?.length ?: 0)
    }

    @Test
    fun `precomputed touch hit-test sequence is at least 3x faster than repeated parses`() {
        val source = buildBenchmarkNoteWithLinks(lineCount = 400)
        val selection = SourceRange(source.length)
        val probeDoc = parseMarkdown(source)
        val probeOffsets = MarkerOffsets(markerRewrites(source, probeDoc, selection, editing = true))
        val linkDrawnOffset = probeOffsets.map(probeDoc.links.last().labelStart)
        val plainDrawnOffset = (linkDrawnOffset - 3).coerceAtLeast(0)

        var baselineSink = 0
        var optimizedSink = 0
        // Interleave warmups and samples so JIT compilation and CPU load affect both paths equally.
        repeat(8) {
            baselineSink += runBaselineTouchHitTest(source, selection, linkDrawnOffset, plainDrawnOffset)
            optimizedSink += runPrecomputedTouchHitTest(source, selection, linkDrawnOffset, plainDrawnOffset)
        }
        val baselineTimings = ArrayList<Duration>(15)
        val optimizedTimings = ArrayList<Duration>(15)
        repeat(15) {
            baselineTimings += measureTime {
                baselineSink += runBaselineTouchHitTest(source, selection, linkDrawnOffset, plainDrawnOffset)
            }
            optimizedTimings += measureTime {
                optimizedSink += runPrecomputedTouchHitTest(source, selection, linkDrawnOffset, plainDrawnOffset)
            }
        }
        assertEquals(baselineSink, optimizedSink)
        val baseline = baselineTimings.sorted()[baselineTimings.size / 2]
        val optimized = optimizedTimings.sorted()[optimizedTimings.size / 2]
        val speedup = baseline.inWholeNanoseconds.toDouble() / optimized.inWholeNanoseconds.coerceAtLeast(1L).toDouble()
        println("Touch hit-test benchmark (400 lines): baseline=$baseline, optimized=$optimized, speedup=${speedup}x")
        assertTrue(
            speedup >= 3.0,
            "Expected >= 3.0x speedup, got ${speedup}x (baseline=$baseline, optimized=$optimized)",
        )
    }
}
