package app.scribekey.markdown.editor

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.AbstractApplier
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Composition
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.MonotonicFrameClock
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.measureTime

class MarkdownPresentationMemoizationTest {

    @Test
    fun `recomposition with unchanged inputs returns cached AnnotatedString without recomputing`() {
        var tick by mutableIntStateOf(0)
        var recompositionCount = 0
        val results = mutableListOf<AnnotatedString>()
        val raw = "## Standup\n- [ ] Review **bold** and _italic_ [docs](https://scribekey.app)"
        val uriHandler = RecordingUriHandler()

        runComposition(
            content = {
                @Suppress("UNUSED_VARIABLE")
                val observedTick = tick
                recompositionCount++
                CompositionLocalProvider(LocalUriHandler provides uriHandler) {
                    MaterialTheme(colorScheme = lightColorScheme()) {
                        // Mirror ReaderPartText by passing a fresh equal AnnotatedString each recomposition.
                        results += markdownPresentationThemed(
                            source = AnnotatedString(raw),
                            startsNote = true,
                            quote = Color.Gray,
                        )
                    }
                }
            },
        ) { recompose ->
            repeat(5) {
                tick++
                recompose()
            }
        }

        assertEquals(6, recompositionCount)
        assertEquals(6, results.size)
        val first = results.first()
        results.forEachIndexed { index, rendered ->
            assertSame("Recomposition $index should reuse memoized AnnotatedString", first, rendered)
        }
    }

    @Test
    fun `changing source text or spanStyles invalidates memoized presentation`() {
        var source by mutableStateOf(AnnotatedString("**bold** text"))
        var latest: AnnotatedString? = null

        runComposition(
            content = {
                CompositionLocalProvider(LocalUriHandler provides RecordingUriHandler()) {
                    MaterialTheme(colorScheme = lightColorScheme()) {
                        latest = markdownPresentationThemed(source)
                    }
                }
            },
        ) { recompose ->
            val initial = requireNotNull(latest)
            assertEquals("bold text", initial.text)

            // Same text, add search highlight span -> must invalidate and preserve search highlight.
            val highlighted = AnnotatedString.Builder("**bold** text").apply {
                addStyle(SpanStyle(color = Color.Red), 2, 6)
            }.toAnnotatedString()
            source = highlighted
            recompose()
            val afterHighlight = requireNotNull(latest)
            assertNotSame(initial, afterHighlight)
            assertTrue(afterHighlight.spanStyles.any { it.item.color == Color.Red && it.start == 0 && it.end == 4 })

            // Different text -> must invalidate.
            source = AnnotatedString("**updated** text")
            recompose()
            val afterTextChange = requireNotNull(latest)
            assertNotSame(afterHighlight, afterTextChange)
            assertEquals("updated text", afterTextChange.text)
        }
    }

    @Test
    fun `changing theme colors quote startsNote or uriHandler invalidates memoized presentation`() {
        val raw = """
            ---
            title: Note
            ---
            > Quote with [docs](https://scribekey.app/docs)
        """.trimIndent()
        val firstHandler = RecordingUriHandler()
        val secondHandler = RecordingUriHandler()

        var useDark by mutableStateOf(false)
        var quoteColor by mutableStateOf(Color.Unspecified)
        var startsNote by mutableStateOf(true)
        var uriHandler by mutableStateOf<UriHandler>(firstHandler)
        var latest: AnnotatedString? = null

        runComposition(
            content = {
                CompositionLocalProvider(LocalUriHandler provides uriHandler) {
                    MaterialTheme(colorScheme = if (useDark) darkColorScheme() else lightColorScheme()) {
                        latest = markdownPresentationThemed(
                            source = AnnotatedString(raw),
                            startsNote = startsNote,
                            quote = quoteColor,
                        )
                    }
                }
            },
        ) { recompose ->
            val initial = requireNotNull(latest)

            // Theme color change.
            useDark = true
            recompose()
            val afterTheme = requireNotNull(latest)
            assertNotSame(initial, afterTheme)

            // Quote color change toggles hiding of `> ` prefix.
            quoteColor = Color.Gray
            recompose()
            val afterQuote = requireNotNull(latest)
            assertNotSame(afterTheme, afterQuote)
            assertTrue(afterTheme.text.contains("> Quote"))
            assertTrue(!afterQuote.text.contains("> Quote"))

            // startsNote change toggles frontmatter parsing.
            startsNote = false
            recompose()
            val afterStartsNote = requireNotNull(latest)
            assertNotSame(afterQuote, afterStartsNote)
            assertTrue(afterStartsNote.text.contains("title: Note"))

            // LocalUriHandler change updates link interaction listener.
            uriHandler = secondHandler
            recompose()
            val afterHandler = requireNotNull(latest)
            assertNotSame(afterStartsNote, afterHandler)
            val link = afterHandler.getLinkAnnotations(0, afterHandler.length).single().item as LinkAnnotation.Url
            link.linkInteractionListener?.onClick(link)
            assertEquals(emptyList<String>(), firstHandler.opened)
            assertEquals(listOf("https://scribekey.app/docs"), secondHandler.opened)
        }
    }

    @Test
    fun `50 recompositions of a 10-part document perform zero redundant presentations`() {
        val parts = sampleDocumentParts(count = 10)
        val recompositions = 50
        val scheme = lightColorScheme()
        val (baselineComputations, baselineTime) = measureBaselinePresentations(parts, recompositions, scheme)

        var tick by mutableIntStateOf(0)
        var recompositionCount = 0
        var initialComputations = 0
        var recompositionComputations = 0
        val previous = arrayOfNulls<AnnotatedString>(parts.size)
        var inRecompositionPhase = false
        val uriHandler = RecordingUriHandler()

        val memoizedTime = measureTime {
            runComposition(
                content = {
                    @Suppress("UNUSED_VARIABLE")
                    val observedTick = tick
                    recompositionCount++
                    CompositionLocalProvider(LocalUriHandler provides uriHandler) {
                        MaterialTheme(colorScheme = scheme) {
                            parts.forEachIndexed { index, part ->
                                val rendered = markdownPresentationThemed(
                                    source = AnnotatedString(part),
                                    startsNote = false,
                                    quote = Color.Gray,
                                )
                                if (previous[index] !== rendered) {
                                    if (inRecompositionPhase) recompositionComputations++ else initialComputations++
                                    previous[index] = rendered
                                }
                            }
                        }
                    }
                },
            ) { recompose ->
                inRecompositionPhase = true
                repeat(recompositions) {
                    tick++
                    recompose()
                }
            }
        }

        println(
            "markdownPresentationThemed 10-part x $recompositions recompositions: " +
                "baseline=$baselineComputations presentations ($baselineTime), " +
                "memoized=$initialComputations initial + $recompositionComputations on recomposition ($memoizedTime)",
        )
        assertEquals(recompositions + 1, recompositionCount)
        assertEquals(parts.size * recompositions, baselineComputations)
        assertEquals(parts.size, initialComputations)
        assertEquals("Unchanged parts must not recompute on recomposition", 0, recompositionComputations)
        assertTrue(
            "Expected memoized recomposition time ($memoizedTime) < baseline ($baselineTime)",
            memoizedTime < baselineTime,
        )
    }

    private fun sampleDocumentParts(count: Int): List<String> = List(count) { index ->
        buildString {
            appendLine("## Part $index")
            repeat(5) { line ->
                appendLine("- [ ] Task $index.$line **bold** _italic_ ==lit== `code$line`")
                appendLine("> Quote $index.$line [link](https://scribekey.app/$index/$line)")
            }
        }
    }

    private fun measureBaselinePresentations(
        parts: List<String>,
        recompositions: Int,
        scheme: androidx.compose.material3.ColorScheme,
    ): Pair<Int, kotlin.time.Duration> {
        val baselineColors = MarkdownColors(
            syntax = Color.Unspecified,
            heading = scheme.primary,
            highlight = scheme.tertiaryContainer.copy(alpha = 0.42f),
            onHighlight = scheme.onSurface,
            code = scheme.onSurfaceVariant.copy(alpha = 0.18f),
            done = scheme.onSurfaceVariant,
            tag = scheme.tertiary,
            link = scheme.primary,
            quote = Color.Gray,
        )
        parts.forEach { markdownPresentation(AnnotatedString(it), baselineColors, startsNote = false) }
        var computations = 0
        val previous = arrayOfNulls<AnnotatedString>(parts.size)
        val elapsed = measureTime {
            repeat(recompositions) {
                parts.forEachIndexed { index, part ->
                    val rendered = markdownPresentation(AnnotatedString(part), baselineColors, startsNote = false)
                    if (previous[index] !== rendered) {
                        computations++
                        previous[index] = rendered
                    }
                }
            }
        }
        return computations to elapsed
    }

    private fun runComposition(
        content: @Composable () -> Unit,
        block: suspend (recompose: suspend () -> Unit) -> Unit,
    ) = runBlocking(ImmediateFrameClock()) {
        val recomposer = Recomposer(coroutineContext)
        val recomposerJob = launch { recomposer.runRecomposeAndApplyChanges() }
        // Let runRecomposeAndApplyChanges() register its snapshot apply observer before composing.
        yield()
        val composition = Composition(NoOpApplier(), recomposer)
        try {
            composition.setContent(content)
            block {
                Snapshot.sendApplyNotifications()
                yield()
                while (recomposer.hasPendingWork) {
                    yield()
                }
            }
        } finally {
            composition.dispose()
            recomposer.cancel()
            recomposerJob.join()
        }
    }

    private class RecordingUriHandler : UriHandler {
        val opened = mutableListOf<String>()
        override fun openUri(uri: String) {
            opened += uri
        }
    }

    private class NoOpApplier : AbstractApplier<Unit>(Unit) {
        override fun insertTopDown(index: Int, instance: Unit) = Unit
        override fun insertBottomUp(index: Int, instance: Unit) = Unit
        override fun remove(index: Int, count: Int) = Unit
        override fun move(from: Int, to: Int, count: Int) = Unit
        override fun onClear() = Unit
    }

    private class ImmediateFrameClock : MonotonicFrameClock {
        private var frameNanos = 0L
        override suspend fun <R> withFrameNanos(onFrame: (Long) -> R): R {
            frameNanos += 16_000_000L
            return onFrame(frameNanos)
        }
    }
}
