package app.scribekey.markdown

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNotSame
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlin.time.measureTime

class MarkdownParseCacheTest {

    @Test
    fun `alternating distinct inputs up to cache capacity reuse cached MarkdownDocument instances`() {
        MarkdownParseCache.clear()
        val inputs = List(MarkdownParseCache.CAPACITY) { index ->
            "## Part $index\n- [ ] Task **$index** with _emphasis_ and [link](https://example.com/$index)"
        }

        val firstPass = inputs.map { parseMarkdown(it) }
        val secondPass = inputs.map { parseMarkdown(it) }
        val reversePass = inputs.asReversed().map { parseMarkdown(it) }.asReversed()

        inputs.indices.forEach { index ->
            assertSame(firstPass[index], secondPass[index], "Expected cache hit on repeat pass for part $index")
            assertSame(firstPass[index], reversePass[index], "Expected cache hit on reverse pass for part $index")
        }
    }

    @Test
    fun `same source text with different startsNote values are cached separately with output parity`() {
        MarkdownParseCache.clear()
        val source = """
            ---
            title: Note
            ---
            # Heading
        """.trimIndent()

        val asNoteStart = parseMarkdown(source, startsNote = true)
        val asFragment = parseMarkdown(source, startsNote = false)

        assertNotNull(asNoteStart.frontmatter)
        assertNull(asFragment.frontmatter)
        assertNotSame(asNoteStart, asFragment)
        assertSame(asNoteStart, parseMarkdown(source, startsNote = true))
        assertSame(asFragment, parseMarkdown(source, startsNote = false))
    }

    @Test
    fun `evicts least recently used entry when capacity is exceeded`() {
        MarkdownParseCache.clear()
        val inputs = List(MarkdownParseCache.CAPACITY + 1) { index ->
            "Entry **$index** with `code_$index`"
        }

        val initialDocs = inputs.take(MarkdownParseCache.CAPACITY).map { parseMarkdown(it) }

        // Promote entry 0 to MRU so entry 1 becomes the LRU entry.
        assertSame(initialDocs[0], parseMarkdown(inputs[0]))

        // Insert the 33rd distinct entry; entry 1 must be evicted while entry 0 and entry 2 remain cached.
        parseMarkdown(inputs[MarkdownParseCache.CAPACITY])

        assertSame(initialDocs[0], parseMarkdown(inputs[0]), "Recently accessed entry 0 should stay cached")
        assertSame(initialDocs[2], parseMarkdown(inputs[2]), "Entry 2 should stay cached")
        assertNotSame(initialDocs[1], parseMarkdown(inputs[1]), "LRU entry 1 should have been evicted")
    }

    @Test
    fun `skips caching strings longer than max source length while caching strings at the limit`() {
        MarkdownParseCache.clear()
        val atLimit = "a".repeat(MarkdownParseCache.MAX_SOURCE_LENGTH)
        val overLimit = "a".repeat(MarkdownParseCache.MAX_SOURCE_LENGTH + 1)

        val atLimitFirst = parseMarkdown(atLimit)
        val atLimitSecond = parseMarkdown(atLimit)
        assertSame(atLimitFirst, atLimitSecond, "String at exact limit should be cached")

        val overLimitFirst = parseMarkdown(overLimit)
        val overLimitSecond = parseMarkdown(overLimit)
        assertNotSame(overLimitFirst, overLimitSecond, "Oversized string should bypass cache")
        assertEquals(overLimitFirst, overLimitSecond, "Oversized string should still preserve exact output")
    }

    @Test
    fun `multi-part document across 50 passes avoids reparsing and improves elapsed time`() {
        MarkdownParseCache.clear()
        val parts = List(10) { index ->
            buildString {
                appendLine("## Section $index")
                repeat(8) { line ->
                    appendLine("- [ ] Item $index.$line **bold** _italic_ ==mark== ~~old~~ `code$line`")
                    appendLine("> Quote $index.$line with [docs](https://scribekey.app/docs/$index/$line)")
                }
            }
        }
        val passes = 50

        // Warm up regex tables before timing.
        parts.forEach { parseMarkdown(StringBuilder(it)) }

        var baselineParses = 0
        val baselineSeen = HashMap<String, MarkdownDocument>()
        val baselineTime = measureTime {
            repeat(passes) {
                parts.forEach { part ->
                    val doc = parseMarkdown(StringBuilder(part))
                    if (baselineSeen[part] !== doc) {
                        baselineParses++
                        baselineSeen[part] = doc
                    }
                }
            }
        }

        MarkdownParseCache.clear()
        var cachedParses = 0
        val cachedSeen = HashMap<String, MarkdownDocument>()
        val cachedTime = measureTime {
            repeat(passes) {
                parts.forEach { part ->
                    val doc = parseMarkdown(part)
                    if (cachedSeen[part] !== doc) {
                        cachedParses++
                        cachedSeen[part] = doc
                    }
                }
            }
        }

        println(
            "parseMarkdown 10-part x $passes passes: " +
                "baseline=$baselineParses parses ($baselineTime), " +
                "cached=$cachedParses parses ($cachedTime)",
        )
        assertEquals(parts.size * passes, baselineParses)
        assertEquals(parts.size, cachedParses, "Multi-entry LRU cache should parse each part only once")
        assertTrue(
            cachedTime < baselineTime,
            "Expected cached time ($cachedTime) < baseline time ($baselineTime)",
        )
    }
}
