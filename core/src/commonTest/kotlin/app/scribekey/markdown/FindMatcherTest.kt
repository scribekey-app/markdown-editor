package app.scribekey.markdown

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class FindMatcherTest {

    @Test
    fun emptyQueryOrSourceReturnsNoMatches() {
        assertTrue(findMatches("Hello world", "").isEmpty())
        assertTrue(findMatches("", "hello").isEmpty())
        assertTrue(findMatches("", "").isEmpty())
    }

    @Test
    fun matchesAreCaseInsensitiveAndNonOverlapping() {
        val source = "Alpha beta ALPHA alpha"
        val matches = findMatches(source, "alpha")
        assertEquals(
            listOf(SourceRange(0, 5), SourceRange(11, 16), SourceRange(17, 22)),
            matches,
        )
    }

    @Test
    fun overlappingCandidatesAdvancePastMatchEnd() {
        val matches = findMatches("aaaaa", "aa")
        assertEquals(listOf(SourceRange(0, 2), SourceRange(2, 4)), matches)
    }

    @Test
    fun matchesInsideMarkdownSyntaxUseOriginalSourceOffsets() {
        val source = "## **Project** plan for **project** launch"
        val matches = findMatches(source, "project")
        assertEquals(listOf(SourceRange(5, 12), SourceRange(26, 33)), matches)
        matches.forEach { range ->
            assertEquals("project", source.substring(range.min, range.max).lowercase())
        }
    }

    @Test
    fun queryLongerThanSourceReturnsEmpty() {
        assertTrue(findMatches("hi", "hello").isEmpty())
    }
}
