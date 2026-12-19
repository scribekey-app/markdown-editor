package app.scribekey.markdown

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.measureTime

class InlineHashtagsTest {

    private fun tags(source: String) = inlineHashtags(source).map { it.tag }

    @Test
    fun `plain tag is recognised with its range`() {
        assertEquals(listOf(InlineHashtag(0, 4, "tag")), inlineHashtags("#tag"))
    }

    @Test
    fun `slash joins segments of one tag`() {
        assertEquals(listOf(InlineHashtag(4, 12, "work/q4")), inlineHashtags("see #work/q4"))
    }

    @Test
    fun `precomposed accent is part of the tag`() {
        assertEquals(listOf(InlineHashtag(0, 5, "café")), inlineHashtags("#café"))
    }

    @Test
    fun `combining accent is part of the tag`() {
        val source = "#café"
        assertEquals(listOf(InlineHashtag(0, 6, "café")), inlineHashtags(source))
    }

    @Test
    fun `trailing full stop ends the tag`() {
        assertEquals(listOf(InlineHashtag(0, 4, "tag")), inlineHashtags("#tag."))
    }

    @Test
    fun `tag at the start of a line after a newline`() {
        assertEquals(listOf(InlineHashtag(6, 11, "next")), inlineHashtags("first\n#next"))
    }

    @Test
    fun `several tags in one line`() {
        assertEquals(listOf("one", "two", "three"), tags("#one and #two then #three"))
    }

    @Test
    fun `forty character tag is accepted`() {
        val tag = "a".repeat(MAX_TAG_LENGTH)
        assertEquals(listOf(InlineHashtag(0, MAX_TAG_LENGTH + 1, tag)), inlineHashtags("#$tag"))
    }

    @Test
    fun `heading is not a tag`() {
        assertEquals(emptyList<String>(), tags("# Heading"))
    }

    @Test
    fun `hash inside a word is not a tag`() {
        assertEquals(emptyList<String>(), tags("a#b"))
    }

    @Test
    fun `all digits is not a tag`() {
        assertEquals(emptyList<String>(), tags("#123"))
    }

    @Test
    fun `backticked hash is not a tag`() {
        assertEquals(emptyList<String>(), tags("`#code`"))
    }

    @Test
    fun `tag after a space inside a code span is not a tag`() {
        assertEquals(emptyList<String>(), tags("`a #code` b"))
    }

    @Test
    fun `tag inside a fenced block is not a tag`() {
        assertEquals(emptyList<String>(), tags("```\n#x\n```"))
    }

    @Test
    fun `url fragment is not a tag`() {
        assertEquals(emptyList<String>(), tags("https://x.com/#frag"))
    }

    @Test
    fun `link anchor is not a tag`() {
        assertEquals(emptyList<String>(), tags("[x](#a)"))
    }

    @Test
    fun `tag inside bold markers is a tag`() {
        assertEquals(listOf(InlineHashtag(2, 7, "work")), inlineHashtags("**#work**"))
    }

    @Test
    fun `tag inside italic or struck markers is a tag`() {
        assertEquals(listOf("work", "old"), tags("*#work* and ~~#old~~"))
    }

    @Test
    fun `tag after an opening bracket is a tag`() {
        assertEquals(listOf(InlineHashtag(1, 6, "work")), inlineHashtags("(#work)"))
    }

    @Test
    fun `heading link is not a tag`() {
        assertEquals(emptyList<String>(), tags("see [[#Heading]]"))
    }

    @Test
    fun `bracket or marker inside a word is not an opening`() {
        assertEquals(emptyList<String>(), tags("f(#x) a**#b**"))
    }

    @Test
    fun `trailing hyphen is not part of the tag`() {
        assertEquals(listOf(InlineHashtag(0, 5, "todo")), inlineHashtags("#todo- next"))
    }

    @Test
    fun `trailing slash is not part of the tag`() {
        assertEquals(listOf(InlineHashtag(0, 5, "work")), inlineHashtags("#work/"))
        assertEquals(listOf("a/b"), tags("#a/b/- end"))
    }

    @Test
    fun `hyphens alone are not a tag`() {
        assertEquals(emptyList<String>(), tags("#--"))
    }

    @Test
    fun `digit-led and hex-looking tags are tags as in Obsidian`() {
        // Obsidian's one rule on digits is that a tag is not all digits; #bad or #cafe would also read as hex.
        assertEquals(listOf("2nd", "ff6600"), tags("#2nd and #ff6600"))
    }

    @Test
    fun `double slash is not a tag`() {
        assertEquals(emptyList<String>(), tags("#12//x"))
    }

    @Test
    fun `all digits before a trailing slash is not a tag`() {
        assertEquals(emptyList<String>(), tags("#2024/"))
    }

    @Test
    fun `forty one character tag is rejected rather than truncated`() {
        assertEquals(emptyList<String>(), tags("#" + "a".repeat(MAX_TAG_LENGTH + 1)))
    }

    @Test
    fun `unchanged tag is not added`() {
        assertEquals(emptyList<String>(), addedInlineTags("note #work", "note #work more"))
    }

    @Test
    fun `newly typed tag is added`() {
        assertEquals(listOf("idea"), addedInlineTags("note #work", "note #work #idea"))
    }

    @Test
    fun `added tags ignore case against before`() {
        assertEquals(emptyList<String>(), addedInlineTags("#Work", "#work"))
    }

    @Test
    fun `duplicate added tags collapse to the first spelling`() {
        assertEquals(listOf("Idea"), addedInlineTags("", "#Idea #idea #IDEA"))
    }

    @Test
    fun `tags around frontmatter code fences and inline code spans are filtered accurately`() {
        val source = buildString {
            append("---\ntitle: #frontmatter\n---\n")
            append("#first `#in-code-1` #second `#in-code-2`\n")
            append("```\n#in-fence-1\n```\n")
            append("**#in-bold** `#in-code-3` (#in-parens)\n")
            append("```\n#in-fence-2\n```\n")
            append("#last")
        }
        assertEquals(listOf("first", "second", "in-bold", "in-parens", "last"), tags(source))
    }

    @Test
    fun `inlineHashtags scales linearly on large documents with dense tags and code blocks`() {
        val small = syntheticHashtagDocument(blocks = 60)
        val large = syntheticHashtagDocument(blocks = 240)
        assertTrue(large.length >= 20_000, "Expected >= 20,000 chars, got ${large.length}")

        // Warm up and verify exact tag count (2 accepted tags per block: #live and #after).
        assertEquals(60 * 2, inlineHashtags(small).size)
        assertEquals(240 * 2, inlineHashtags(large).size)

        // Pre-populate cache on each document to isolate inlineHashtags sweep cost, and also test uncached.
        val runs = 5
        val smallTime = measureTime {
            repeat(runs) { inlineHashtags(StringBuilder(small)) }
        }
        val largeTime = measureTime {
            repeat(runs) { inlineHashtags(StringBuilder(large)) }
        }
        val ratio = largeTime.inWholeNanoseconds.toDouble() /
            smallTime.inWholeNanoseconds.coerceAtLeast(1L).toDouble()
        assertTrue(
            ratio < 10.0,
            "Expected linear scaling (< 10x for 4x input), got ${ratio}x ($smallTime vs $largeTime)",
        )
    }

    private fun syntheticHashtagDocument(blocks: Int): String = buildString {
        append("---\ntitle: #frontmatter\n---\n")
        repeat(blocks) { index ->
            append("Note $index #live$index `#skipSpan$index` and **#after$index** `code$index`\n")
            append("```\n#skipFence$index\nval y = #alsoSkip$index\n```\n")
        }
    }
}
