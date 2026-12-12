package app.scribekey.markdown

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * What the editor must keep true for any text and any edit (#2088, ADR 0056 decision 5).
 *
 * Each test runs [CASES] seeded cases from [MarkdownCase], which every platform generates alike.
 * A failure names the seed, the text, the selection and the edit; `MarkdownCase(seed)` rebuilds it.
 */
class MarkdownEditInvariantsTest {

    @Test
    fun `styling never changes the text`() {
        everyCase { case ->
            val builder = StringBuilder(case.text)
            val rewrites = markerRewrites(builder, case.selection, case.editing, diagramsFor(case), quotes = true)
            MarkerOffsets(rewrites).map(case.selection.max)
            parseMarkdown(builder)
            check(builder.toString() == case.text) {
                case.describe("the source changed to ${MarkdownCase.show(builder.toString())}")
            }
            var cursor = 0
            rewrites.forEach { rewrite ->
                check(rewrite.start >= cursor && rewrite.start <= rewrite.end && rewrite.end <= case.text.length) {
                    case.describe("rewrites out of order or outside the text, got ${MarkdownCase.show(rewrites)}")
                }
                cursor = rewrite.end
            }
        }
    }

    @Test
    fun `offsets map in order and the drawn length is the source plus delta`() {
        everyCase { case ->
            val rewrites = markerRewrites(case.text, case.selection, case.editing, diagramsFor(case), quotes = true)
            val offsets = MarkerOffsets(rewrites)
            val drawn = drawn(case.text, rewrites)
            val context = "rewrites=${MarkdownCase.show(rewrites)}"
            check(drawn.length == case.text.length + offsets.delta) {
                case.describe("drawn ${drawn.length} is not ${case.text.length} + ${offsets.delta}, $context")
            }
            check(offsets.map(0) == 0) { case.describe("offset 0 maps to ${offsets.map(0)}, $context") }
            check(offsets.map(case.text.length) == drawn.length) {
                case.describe("the end maps to ${offsets.map(case.text.length)}, not ${drawn.length}, $context")
            }
            rewrites.forEach { rewrite ->
                // A replaced region is drawn whole at the offset its start maps to, and every
                // offset inside it lands at its end.
                val at = offsets.map(rewrite.start)
                check(at + rewrite.replacement.length <= drawn.length && drawn.startsWith(rewrite.replacement, at)) {
                    case.describe("rewrite $rewrite is not drawn at ${offsets.map(rewrite.start)}, $context")
                }
                val landing = at + rewrite.replacement.length
                for (inside in rewrite.start + 1 until rewrite.end) {
                    check(offsets.map(inside) == landing) {
                        case.describe("offset $inside in $rewrite maps to ${offsets.map(inside)}, not $landing")
                    }
                }
            }
            var previous = 0
            for (offset in 0..case.text.length) {
                val mapped = offsets.map(offset)
                check(mapped in previous..drawn.length) {
                    case.describe("offset $offset maps to $mapped after $previous inside 0..${drawn.length}, $context")
                }
                previous = mapped
                // A character no rewrite replaced is drawn as itself, at the offset it maps to.
                val kept = offset < case.text.length && rewrites.none { offset >= it.start && offset < it.end }
                if (kept) {
                    check(mapped < drawn.length && drawn[mapped] == case.text[offset]) {
                        case.describe("offset $offset maps to $mapped, which draws a different character, $context")
                    }
                }
            }
        }
    }

    @Test
    fun `a drawn quote moves no offset outside its markers`() {
        everyCase { case ->
            val plain = MarkerOffsets(markerRewrites(case.text, case.selection, case.editing, diagramsFor(case)))
            val rewrites = markerRewrites(case.text, case.selection, case.editing, diagramsFor(case), quotes = true)
            val drawn = MarkerOffsets(rewrites)
            val quotes = rewrites.filter { QUOTE_LEVEL_GLYPH in it.replacement }
            for (offset in 0..case.text.length) {
                if (quotes.none { offset > it.start && offset < it.end }) {
                    val (with, without) = drawn.map(offset) to plain.map(offset)
                    check(with == without) { case.describe("offset $offset maps to $with with quotes, $without not") }
                }
            }
        }
    }

    @Test
    fun `an edit touches only its range`() {
        everyCase { case ->
            val before = parseMarkdown(case.text).lines
            edits(case).forEach { (name, edit) ->
                val describe = { extra: String -> case.describe("edit=$name ${MarkdownCase.show(edit)} $extra") }
                check(edit.start in 0..edit.end && edit.end <= case.text.length) {
                    describe("range is outside the text")
                }
                val result = edit.applyTo(case.text)
                val outside = result.startsWith(case.text.take(edit.start)) && result.endsWith(case.text.drop(edit.end))
                check(outside) {
                    describe("text outside the range changed: ${MarkdownCase.show(result)}")
                }
                check(edit.selection.max <= result.length) {
                    describe("selection is past the new text: ${MarkdownCase.show(result)}")
                }
                // applyTo only splices, so the range itself must not eat the text it was not asked to
                // change: each line the edit covers keeps everything after its marker.
                val old = case.text.substring(edit.start, edit.end)
                if (name == "toggleCodeBlock") {
                    check(edit.replacement.contains(old) || old.contains(edit.replacement)) {
                        describe("a fence edit dropped text, old=${MarkdownCase.show(old)}")
                    }
                } else {
                    // Marker edits move no line break, and every line keeps what follows its marker.
                    val written = result.split("\n")
                    check(written.size == before.size) { describe("has ${written.size} lines, was ${before.size}") }
                    before.zip(written).forEach { (line, now) ->
                        val kept = case.text.substring(line.markerEnd, line.end)
                        check(now.endsWith(kept)) {
                            describe("line $line lost ${MarkdownCase.show(kept)}, now ${MarkdownCase.show(now)}")
                        }
                    }
                }
            }
        }
    }

    @Test
    fun `block toggles undo themselves`() {
        val applied = casesThatApply { case ->
            val touched = parseMarkdown(case.text).linesIn(case.selection.min, case.selection.max)
            var ran = false
            listOf(BlockKind.Bullet, BlockKind.Numbered, BlockKind.Task, BlockKind.Quote).forEach { kind ->
                // The first toggle puts a marker on lines that have none, so only lines that are
                // plain body text come back as they were.
                if (touched.all { it.kind == BlockKind.Body }) {
                    val first = toggleBlock(case.text, case.selection, kind)
                    val once = first.applyTo(case.text)
                    // Text that reads as another marker once this one is written ("[ ] x" after "- ")
                    // is a different block, and toggling that kind is not this one's undo.
                    val written = parseMarkdown(once).linesIn(first.selection.min, first.selection.max)
                    if (written.all { it.kind == kind }) {
                        val second = toggleBlock(once, first.selection, kind)
                        val twice = second.applyTo(once)
                        check(twice == case.text) {
                            undoFailure(case, "toggleBlock($kind)", twice, once, first, second)
                        }
                        ran = true
                    }
                }
            }
            ran
        }
        assertTrue(applied >= MIN_APPLICABLE, "only $applied cases applied")
    }

    @Test
    fun `emphasis toggles undo themselves`() {
        val applied = casesThatApply { case ->
            var ran = false
            Emphasis.entries.forEach { emphasis ->
                val first = toggleEmphasis(case.text, case.selection, emphasis)
                val once = first.applyTo(case.text)
                // A wrap the parser cannot read back as runs of this kind (around its own marker) is
                // wrapped again by the next press: a known failure (see [MarkdownKnownFailuresTest],
                // listed on #2121), so only that precondition is skipped.
                val wrapped = first.replacement.length > first.end - first.start
                val written = SourceRange(first.start, first.start + first.replacement.length)
                val readsBack = first.selection.collapsed || readsBackAsRuns(once, first.selection, emphasis, written)
                val known = skipsKnownBacktickRunFailure(case.text, first, emphasis) ||
                    skipsKnownMarkerHoldingSelection(case, emphasis)
                if ((!wrapped || readsBack) && !known) {
                    val second = toggleEmphasis(once, first.selection, emphasis)
                    val twice = second.applyTo(once)
                    // Taking back a pair the text already held leaves the cursor on whatever it lands
                    // beside; when that is a word, the next press wraps the word, as it should.
                    val removedThenWrapped = first.replacement.isEmpty() && first.selection.collapsed &&
                        second.end > second.start && second.replacement.length > second.end - second.start
                    check(twice == case.text || removedThenWrapped) {
                        undoFailure(case, "toggleEmphasis($emphasis)", twice, once, first, second)
                    }
                    ran = true
                }
            }
            ran
        }
        assertTrue(applied >= MIN_APPLICABLE, "only $applied cases applied")
    }

    @Test
    fun `indent then outdent undo themselves`() {
        everyCase { case ->
            val first = indentLines(case.text, case.selection, increase = true)
            val once = first.applyTo(case.text)
            val second = indentLines(once, first.selection, increase = false)
            val twice = second.applyTo(once)
            check(twice == case.text) {
                undoFailure(case, "indent then outdent", twice, once, first, second)
            }
        }
    }

    @Test
    fun `code block toggles undo themselves`() {
        val applied = casesThatApply { case ->
            val touched = parseMarkdown(case.text).linesIn(case.selection.min, case.selection.max)
            if (touched.any { it.kind == BlockKind.Code }) return@casesThatApply false
            val first = toggleCodeBlock(case.text, case.selection)
            val once = first.applyTo(case.text)
            val second = toggleCodeBlock(once, first.selection)
            val twice = second.applyTo(once)
            check(twice == case.text) {
                undoFailure(case, "toggleCodeBlock", twice, once, first, second)
            }
            true
        }
        assertTrue(applied >= MIN_APPLICABLE, "only $applied cases applied")
    }

    @Test
    fun `a window reads like the whole`() {
        everyCase { case ->
            val whole = parseMarkdown(case.text)
            val from = case.window.min
            val to = case.window.max
            val window = parseMarkdownLines(case.text, from, to)
            val start = case.text.lastIndexOf('\n', from - 1) + 1
            val newline = case.text.indexOf('\n', to.coerceIn(start, case.text.length))
            val end = if (newline == -1) case.text.length else newline
            assertEquals(
                whole.lines.filter { it.start >= start && it.end <= end },
                window.lines,
                case.describe("window lines differ from the whole's"),
            )
            assertEquals(
                whole.inline.filter { it.start >= start && it.end <= end },
                window.inline,
                case.describe("window runs differ from the whole's"),
            )
        }
    }

    @Test
    fun `lines tile the source`() {
        everyCase { case ->
            val document = parseMarkdown(case.text)
            val lines = document.lines
            val expected = case.text.count { it == '\n' } + 1
            check(lines.size == expected) { case.describe("${lines.size} lines for $expected") }
            check(lines.first().start == 0 && lines.last().end == case.text.length) {
                case.describe("lines do not reach both ends: $lines")
            }
            lines.zipWithNext().forEach { (above, below) ->
                check(above.end + 1 == below.start && case.text[above.end] == '\n') {
                    case.describe("gap or overlap between $above and $below")
                }
            }
            lines.forEach { line ->
                check(line.start <= line.markerEnd && line.markerEnd <= line.end) {
                    case.describe("marker outside the line $line")
                }
            }
            var cursor = 0
            var outer: InlineSpan? = null
            document.inline.forEach { span ->
                // Inline code may sit whole inside the run before it, as in `**a `b` c**` (#2105).
                val holder = outer
                val nested = span.emphasis == Emphasis.Code && holder != null &&
                    span.start >= holder.start && span.end <= holder.end
                check((nested || span.start >= cursor) && span.end <= document.lineAt(span.start).end) {
                    case.describe("run $span overlaps another or leaves its line")
                }
                val marker = span.emphasis.marker
                val closing = span.end - marker.length
                val wrapped = case.text.startsWith(marker, span.start) && case.text.startsWith(marker, closing)
                check(wrapped) {
                    case.describe("run $span is not wrapped in its marker")
                }
                if (!nested) {
                    cursor = span.end
                    outer = span
                }
            }
        }
    }

    @Test
    fun `the generator reaches what the editor must survive`() {
        val cases = (0 until CASES.toLong()).map { MarkdownCase(it) }
        val texts = cases.map { it.text }
        fun count(test: (String) -> Boolean) = texts.count(test)
        assertTrue(count { text -> text.any { it.isHighSurrogate() } } >= MIN_REACH, "too few texts above U+FFFF")
        assertTrue(count { text -> text.any { it in '\u0590'..'\u06FF' } } >= MIN_REACH, "too few right-to-left texts")
        assertTrue(count { "\u202E" in it || "\u200F" in it } >= MIN_REACH, "too few bidi controls")
        listOf("\t", "\n\n", "- [ ", "**half", "_half", "``", "```", "####### ", "1.", "\u0663. ").forEach { piece ->
            assertTrue(count { piece in it } >= MIN_REACH, "too few texts hold ${MarkdownCase.show(piece)}")
        }
        // A selection between the halves of a surrogate pair is the offset a UTF-16 editor must survive.
        val split = cases.count { case ->
            listOf(case.selection.start, case.selection.end).any {
                it in 1 until case.text.length && case.text[it - 1].isHighSurrogate() && case.text[it].isLowSurrogate()
            }
        }
        assertTrue(split >= MIN_REACH, "only $split selections split a pair")
        assertTrue(count { frontmatterOf(it) != null } >= MIN_REACH, "too few texts open with frontmatter")
        val quoted = count { text -> parseMarkdown(text).lines.any { it.kind == BlockKind.Quote && it.level > 1 } }
        assertTrue(quoted >= MIN_REACH, "too few texts hold a nested quote")
        // Pinned: another platform that draws a different case from a seed fails here, not in an invariant.
        assertEquals(PINNED_SEED_7, MarkdownCase(7).text.let(MarkdownCase::show))
    }

    private fun undoFailure(
        case: MarkdownCase,
        name: String,
        twice: String,
        once: String,
        first: TextEdit,
        second: TextEdit,
    ): String = case.describe(
        "$name twice gave ${MarkdownCase.show(twice)} via ${MarkdownCase.show(once)}, " +
            "edits ${MarkdownCase.show(first)} then ${MarkdownCase.show(second)}",
    )

    private fun everyCase(body: (MarkdownCase) -> Unit) {
        casesThatApply { case ->
            body(case)
            true
        }
    }

    /** Runs every seed; [body] says whether the case applied. Returns how many did. */
    private fun casesThatApply(body: (MarkdownCase) -> Boolean): Int {
        var applied = 0
        for (seed in 0 until CASES.toLong()) {
            val case = MarkdownCase(seed)
            val ran = try {
                body(case)
            } catch (failure: RuntimeException) {
                // A failed check already names its case; anything else is a crash, which needs it.
                val named = failure is IllegalStateException && failure.message.orEmpty().startsWith("seed=")
                throw if (named) failure else AssertionError(case.describe("threw $failure"), failure)
            }
            if (ran) applied++
        }
        return applied
    }

    /**
     * A written wrap reads back when the runs of that emphasis in the result cover its selection with
     * no gap: one run for a selection on one line, one per line for a selection across a line break,
     * which is how each layout of the formatting bar's toggle writes it. Only runs inside the [written]
     * range count: a run reaching past it pairs a marker the wrap wrote with one the text already held,
     * as when the wrap's closing marker lands inside a code span (`` _p `a _b` y_ ``) or a stray
     * backtick run (#2121). Before code spans were blanked (#2105) such a wrap read back as no run.
     */
    private fun readsBackAsRuns(
        text: String,
        selection: SourceRange,
        emphasis: Emphasis,
        written: SourceRange,
    ): Boolean {
        val runs = parseMarkdown(text).inline
            .filter { it.emphasis == emphasis && it.start >= written.min && it.end <= written.max }
            .sortedBy { it.start }
        var cursor = selection.min
        runs.filter { it.end > cursor }.forEach { run ->
            if (run.start <= cursor) cursor = maxOf(cursor, run.end)
        }
        return cursor >= selection.max
    }

    /**
     * A selection whose own text holds the marker character cannot be wrapped in a way the parser
     * reads back — `**a*b**` is not bold — so the next press wraps again (see
     * [MarkdownKnownFailuresTest], listed on #2121). The fix is escaping the inner marker, which
     * changes the note's text, so only this precondition is skipped.
     */
    private fun skipsKnownMarkerHoldingSelection(case: MarkdownCase, emphasis: Emphasis): Boolean =
        case.text.substring(case.selection.min, case.selection.max).contains(emphasis.marker.first())

    /**
     * Inline code reads one backtick of a longer run as its marker (see [MarkdownKnownFailuresTest],
     * listed on #2121). Only a code edit with a backtick right outside its range is skipped.
     */
    private fun skipsKnownBacktickRunFailure(text: String, first: TextEdit, emphasis: Emphasis): Boolean =
        emphasis == Emphasis.Code && (text.getOrNull(first.start - 1) == '`' || text.getOrNull(first.end) == '`')

    private fun diagramsFor(case: MarkdownCase): List<MarkerRewrite> {
        // Drawn as properties, the whole frontmatter block is one slot, its newline included, as the
        // field's slot is (markdownParts in :app).
        val frontmatter = frontmatterOf(case.text)
        if (frontmatter != null && case.seed % DIAGRAM_ONE_IN == 0L) {
            return listOf(MarkerRewrite(0, minOf(frontmatter.end + 1, case.text.length), "\u25C7"))
        }
        val line = parseMarkdown(case.text).lines.firstOrNull { it.end > it.start && it.start >= case.window.min }
        return if (case.seed % DIAGRAM_ONE_IN != 0L || line == null) {
            emptyList()
        } else {
            listOf(MarkerRewrite(line.start, line.end, "\u25C7"))
        }
    }

    private fun drawn(text: String, rewrites: List<MarkerRewrite>): String = buildString {
        var cursor = 0
        rewrites.forEach {
            append(text, cursor, it.start)
            append(it.replacement)
            cursor = it.end
        }
        append(text, cursor, text.length)
    }

    private fun edits(case: MarkdownCase): List<Pair<String, TextEdit>> = buildList {
        add("setHeading(1)" to setHeading(case.text, case.selection, 1))
        add("setHeading(6)" to setHeading(case.text, case.selection, MAX_HEADING_LEVEL))
        add("clearBlock" to clearBlock(case.text, case.selection))
        listOf(BlockKind.Bullet, BlockKind.Numbered, BlockKind.Task, BlockKind.Quote).forEach {
            add("toggleBlock($it)" to toggleBlock(case.text, case.selection, it))
        }
        add("indentLines(true)" to indentLines(case.text, case.selection, increase = true))
        add("indentLines(false)" to indentLines(case.text, case.selection, increase = false))
        add("toggleCodeBlock" to toggleCodeBlock(case.text, case.selection))
    }

    private companion object {
        const val CASES = 2000
        const val MIN_APPLICABLE = 1000
        const val MIN_REACH = 50
        const val PINNED_SEED_7 =
            "\"\\uD835\\uDFD9. - [ + `code`\\u05E9\\u05DC\\u05D5\\u05DD1.world+e\\u0301######" +
            " \\t\\n- [X] \\n_- [ ] \\uD83D\\uDE00**\\n\\n- [ ][ ] +==mark==\\u0645\\u0631\\u" +
            "062D\\u0628\\u0627 \\n\""
        const val DIAGRAM_ONE_IN = 4
    }
}
