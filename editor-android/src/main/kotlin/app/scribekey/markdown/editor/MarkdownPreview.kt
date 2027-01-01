// The read-only presentation: Compose styles over the drawn coordinates that
// app.scribekey.markdown's marker rewrites and offsets give.

package app.scribekey.markdown.editor

import androidx.compose.ui.graphics.Color
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.LinkInteractionListener
import androidx.compose.ui.text.buildAnnotatedString
import app.scribekey.markdown.LinkSpan
import app.scribekey.markdown.MarkerOffsets
import app.scribekey.markdown.SourceRange
import app.scribekey.markdown.markerRewrites
import app.scribekey.markdown.parseMarkdown
import app.scribekey.markdown.safeLinkUrl

/** Host-provided fallback called when [markdownPresentationThemed] fails to open a link. */
val LocalLinkOpenFailed = staticCompositionLocalOf<(() -> Unit)?> { null }

/** Read-only presentation using the editor's parser; source text and search ranges stay intact. */
fun markdownPresentation(source: AnnotatedString): AnnotatedString = markdownPresentation(
    source,
    MarkdownColors(Color.Unspecified, Color.Unspecified, Color.Unspecified, Color.Unspecified, Color.Unspecified),
)

/** [startsNote] is false for a piece of a note that does not start it, as `parseMarkdown` takes it. */
@Composable
fun markdownPresentationThemed(
    source: AnnotatedString,
    startsNote: Boolean = true,
    /** A quote's bars; unspecified leaves a `>` line as typed. */
    quote: Color = Color.Unspecified,
    onLinkOpenFailed: (() -> Unit)? = null,
): AnnotatedString {
    val colors = rememberMarkdownPreviewColors()
    val uriHandler = LocalUriHandler.current
    val onFailed = onLinkOpenFailed ?: LocalLinkOpenFailed.current
    val openLink: (String) -> Unit = remember(uriHandler, onFailed) {
        { url -> runCatching { uriHandler.openUri(url) }.onFailure { onFailed?.invoke() } }
    }
    return markdownPresentation(
        source,
        remember(colors, quote) { colors.copy(quote = quote) },
        startsNote,
        onLinkClick = openLink,
    )
}

@Composable
fun rememberMarkdownPreviewColors(): MarkdownColors {
    val scheme = MaterialTheme.colorScheme
    return remember(scheme) {
        MarkdownColors(
            syntax = Color.Unspecified,
            heading = scheme.primary,
            highlight = scheme.tertiaryContainer.copy(alpha = 0.42f),
            onHighlight = scheme.onSurface,
            code = scheme.onSurfaceVariant.copy(alpha = 0.18f),
            done = scheme.onSurfaceVariant,
            tag = scheme.tertiary,
            link = scheme.primary,
        )
    }
}

fun markdownPresentation(
    source: AnnotatedString,
    colors: MarkdownColors,
    startsNote: Boolean = true,
    onLinkClick: ((String) -> Unit)? = null,
): AnnotatedString {
    val raw = source.text
    val document = parseMarkdown(raw, startsNote)
    val rewrites = markerRewrites(
        raw,
        document,
        SourceRange(0),
        editing = false,
        quotes = colors.drawsQuotes,
    )
    val offsets = MarkerOffsets(rewrites)
    val runs = paragraphRuns(document.lines, colors.drawsQuotes)
    val styles = drawnStyles(
        raw.length,
        document.markdownStyles(raw, runs, colors, startsNote = startsNote),
        rewrites,
        offsets,
        colors,
    )
    val text = if (rewrites.isEmpty()) {
        raw
    } else {
        buildString((raw.length + offsets.delta).coerceAtLeast(0)) {
            var cursor = 0
            rewrites.forEach { rewrite ->
                append(raw, cursor, rewrite.start)
                append(rewrite.replacement)
                cursor = rewrite.end
            }
            append(raw, cursor, raw.length)
        }
    }
    return buildAnnotatedString {
        append(text)
        styles.forEach { style ->
            when (style) {
                is MarkdownStyle.Span -> addStyle(style.style, style.start, style.end)
                is MarkdownStyle.Paragraph -> addStyle(style.style, style.start, style.end)
            }
        }
        addMarkdownLinks(document.links, offsets, text.length, onLinkClick)
        source.spanStyles.forEach { span ->
            val start = offsets.map(span.start)
            val end = offsets.map(span.end)
            if (end > start) addStyle(span.item, start, end)
        }
    }
}

private fun AnnotatedString.Builder.addMarkdownLinks(
    links: List<LinkSpan>,
    offsets: MarkerOffsets,
    textLength: Int,
    onLinkClick: ((String) -> Unit)?,
) {
    links.forEach { link ->
        val safeUrl = safeLinkUrl(link.url) ?: return@forEach
        val start = offsets.map(link.labelStart)
        val end = offsets.map(link.labelEnd)
        if (end > start && end <= textLength) {
            addLink(
                LinkAnnotation.Url(
                    url = safeUrl,
                    linkInteractionListener = onLinkClick?.let { listener ->
                        LinkInteractionListener { listener(safeUrl) }
                    },
                ),
                start,
                end,
            )
        }
    }
}
