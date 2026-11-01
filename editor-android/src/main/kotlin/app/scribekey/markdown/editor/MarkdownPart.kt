// A read-only Markdown view that draws its ```mermaid fences. Presentation only: the source string,
// its offsets and everything copied, shared or exported from it stay exactly as written (ADR 0007).

package app.scribekey.ui.home.editor

import android.util.LruCache
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import app.scribekey.R
import app.scribekey.render.mermaid.MermaidRenderer
import app.scribekey.render.mermaid.MermaidRenderers
import app.scribekey.render.mermaid.MermaidTheme
import app.scribekey.render.mermaid.diagramWidth
import app.scribekey.render.mermaid.mermaidLabels

/** A stretch of the source: Markdown as presented today, or one closed ```mermaid fence. */
internal sealed interface MarkdownPart {
    /** Source offsets, end exclusive; the parts cover the whole source in order. */
    val start: Int
    val end: Int

    data class Markdown(override val start: Int, override val end: Int) : MarkdownPart

    /** [source] is the text between the fence lines, which is what gets drawn. */
    data class Mermaid(override val start: Int, override val end: Int, val source: String) : MarkdownPart
}

/**
 * [source] split at its closed ```mermaid fences, read from the editor's own parser so a fence is
 * found exactly where the editor finds one. An unclosed fence stays Markdown.
 */
internal fun markdownParts(source: String): List<MarkdownPart> {
    val fences = parseMarkdown(source).lines.filter { it.kind == BlockKind.Code && it.level > 0 }
    val parts = mutableListOf<MarkdownPart>()
    var cursor = 0
    fences.chunked(2).filter { it.size == 2 }.forEach { (open, close) ->
        val info = source.substring(open.start, open.end).trim().trimStart('`').trim()
        if (!info.equals(MERMAID_INFO, ignoreCase = true)) return@forEach
        val end = minOf(close.end + 1, source.length)
        if (open.start > cursor) parts += MarkdownPart.Markdown(cursor, open.start)
        val body = source.substring(minOf(open.end + 1, close.start), close.start).removeSuffix("\n")
        parts += MarkdownPart.Mermaid(open.start, end, body)
        cursor = end
    }
    if (cursor < source.length || parts.isEmpty()) parts += MarkdownPart.Markdown(cursor, source.length)
    return parts
}

/**
 * [source] as the read-only views present Markdown, with each ```mermaid fence drawn as its diagram
 * once it is on screen. Until then, and whenever it cannot be drawn, the fence shows as it always has.
 */
@Composable
internal fun MarkdownWithDiagrams(
    source: String,
    style: TextStyle,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
) {
    val parts = remember(source) { markdownParts(source) }
    if (parts.none { it is MarkdownPart.Mermaid }) {
        Text(markdownPresentationThemed(AnnotatedString(source)), modifier, color = color, style = style)
        return
    }
    val context = LocalContext.current
    // One renderer for every fence in this view, started only when the first one comes on screen.
    val renderer = remember(context) { lazy { MermaidRenderers.default(context) } }
    DisposableEffect(renderer) { onDispose { if (renderer.isInitialized()) renderer.value.close() } }
    BoxWithConstraints(modifier) {
        val width = diagramWidth(maxWidth.value)
        Column {
            parts.forEach { part ->
                val text = source.substring(part.start, part.end)
                val fallback: @Composable () -> Unit = {
                    val shown = markdownPresentationThemed(AnnotatedString(text.removeSuffix("\n")))
                    Text(shown, color = color, style = style)
                }
                when (part) {
                    is MarkdownPart.Markdown -> fallback()
                    is MarkdownPart.Mermaid -> MarkdownDiagram(part.source, width, renderer, fallback)
                }
            }
        }
    }
}

@Composable
private fun MarkdownDiagram(
    source: String,
    maxWidth: Int,
    renderer: Lazy<MermaidRenderer>,
    fallback: @Composable () -> Unit,
) {
    var onScreen by remember(source) { mutableStateOf(false) }
    val theme = diagramTheme()
    val key = DiagramKey(source, theme, maxWidth)
    // Leaving the screen cancels a render under way, which stops its JavaScript.
    val state by produceState(drawnDiagrams.get(key) as DiagramState?, onScreen, key) {
        if (value == null && onScreen) {
            value = drawDiagram(renderer.value, source, theme, maxWidth).also {
                if (it is DiagramState.Drawn) drawnDiagrams.put(key, it)
            }
        }
    }
    val watch = Modifier.onGloballyPositioned { if (!onScreen) onScreen = it.boundsInWindow().height > 0f }
    val drawn = state as? DiagramState.Drawn
    Column(watch) {
        if (drawn == null) {
            fallback()
        } else {
            val labels = remember(source) { mermaidLabels(source).joinToString(", ") }
            DiagramImage(drawn.picture, stringResource(R.string.documents_diagram_description, labels))
        }
    }
}

private data class DiagramKey(val source: String, val theme: MermaidTheme, val maxWidth: Int)

/** Drawings by source, theme and width, so scrolling back or reopening a view does not draw them again. */
private val drawnDiagrams = LruCache<DiagramKey, DiagramState.Drawn>(DRAWN_DIAGRAMS_KEPT)

private const val DRAWN_DIAGRAMS_KEPT = 8
private const val MERMAID_INFO = "mermaid"
