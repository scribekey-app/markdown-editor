package app.scribekey.ui.home.editor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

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
    fun `digit-led and hex-looking tags are tags, as in Obsidian`() {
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
    fun `existing session tag is not re-added`() {
        assertNull(mergedInlineTags(listOf("Work"), emptySet(), listOf("work")))
    }

    @Test
    fun `known spelling is reused`() {
        assertEquals(listOf("a", "Project"), mergedInlineTags(listOf("a"), setOf("Project"), listOf("project")))
    }

    @Test
    fun `nothing new returns null`() {
        assertNull(mergedInlineTags(listOf("a"), emptySet(), emptyList()))
    }
}
