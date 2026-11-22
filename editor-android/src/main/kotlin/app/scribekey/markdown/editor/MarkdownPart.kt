// A read-only Markdown view that draws its ```mermaid fences. Presentation only: the source string,
// its offsets and everything copied, shared or exported from it stay exactly as written (ADR 0007).

package app.scribekey.ui.home.editor

import app.scribekey.markdown.BlockKind
import app.scribekey.markdown.parseMarkdown
import app.scribekey.markdown.TextEdit
import android.graphics.Picture
import android.util.LruCache
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.scribekey.R
import app.scribekey.render.mermaid.DEFAULT_DIAGRAM_WIDTH
import app.scribekey.render.mermaid.MermaidRenderer
import app.scribekey.render.mermaid.MermaidRenderers
import app.scribekey.render.mermaid.MermaidTheme
import app.scribekey.render.mermaid.diagramWidth
import app.scribekey.render.mermaid.mermaidLabels
import app.scribekey.ui.designsystem.LocalScribeSurfacePalette
import app.scribekey.ui.designsystem.ScribeSpacing
import app.scribekey.ui.home.fadeWhenMoreBelow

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
    /** The full-screen viewer's heading for a diagram here: the Document's title, where there is one. */
    title: String = "",
    /** Applies a tick or a move to [source]. Null leaves the text read-only. */
    onEdit: ((TextEdit) -> Unit)? = null,
) {
    val parts = remember(source) { markdownParts(source) }
    if (parts.none { it is MarkdownPart.Mermaid }) {
        ReaderPartText(source, 0, source, style, color, onEdit, modifier)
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
                    is MarkdownPart.Markdown ->
                        ReaderPartText(source, part.start, text.removeSuffix("\n"), style, color, onEdit)
                    is MarkdownPart.Mermaid -> MarkdownDiagram(part.source, title, width, renderer, fallback)
                }
            }
        }
    }
}

@Composable
private fun MarkdownDiagram(
    source: String,
    title: String,
    maxWidth: Int,
    renderer: Lazy<MermaidRenderer>,
    fallback: @Composable () -> Unit,
) {
    var onScreen by remember(source) { mutableStateOf(false) }
    val drawn = rememberCachedDiagram(source, maxWidth, renderer, active = onScreen)
    val watch = Modifier.onGloballyPositioned { if (!onScreen) onScreen = it.boundsInWindow().height > 0f }
    Column(watch) {
        if (drawn == null) {
            fallback()
        } else {
            val labels = remember(source) { mermaidLabels(source).joinToString(", ") }
            DiagramImage(drawn.picture, stringResource(R.string.documents_diagram_description, labels), source, title)
        }
    }
}

/**
 * [source]'s drawing from the shared cache, or drawn once [active] and kept there; null while it is
 * drawn or when it cannot be. Leaving cancels a render under way, which stops its JavaScript.
 */
@Composable
internal fun rememberCachedDiagram(
    source: String,
    maxWidth: Int,
    renderer: Lazy<MermaidRenderer>,
    active: Boolean,
): DiagramState.Drawn? {
    val theme = diagramTheme()
    val key = DiagramKey(source, theme, maxWidth)
    val state by produceState(drawnDiagrams.get(key) as DiagramState?, active, key) {
        // A new key (the theme changed, say) must not keep the last key's drawing.
        value = drawnDiagrams.get(key)
        if (value == null && active) {
            value = drawDiagram(renderer.value, source, theme, maxWidth).also {
                if (it is DiagramState.Drawn) drawnDiagrams.put(key, it)
            }
        }
    }
    return state as? DiagramState.Drawn
}

/**
 * A diagram Document's card lead: the drawing in miniature on the page's own card colour, clipped
 * to [height] and faded where it runs on; [fallback] while it draws or if it cannot be drawn.
 */
@Composable
internal fun DiagramThumbnail(
    source: String,
    description: String,
    height: Dp,
    modifier: Modifier = Modifier,
    fallback: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val renderer = remember(context) { lazy { MermaidRenderers.default(context) } }
    DisposableEffect(renderer) { onDispose { if (renderer.isInitialized()) renderer.value.close() } }
    var onScreen by remember(source) { mutableStateOf(false) }
    val drawn = rememberCachedDiagram(source, DEFAULT_DIAGRAM_WIDTH, renderer, active = onScreen)
    val watch = Modifier.onGloballyPositioned { if (!onScreen) onScreen = it.boundsInWindow().height > 0f }
    Box(modifier.fillMaxWidth().then(watch)) {
        if (drawn == null) fallback() else DiagramMiniature(drawn.picture, description, height)
    }
}

@Composable
private fun DiagramMiniature(picture: Picture, description: String, height: Dp) {
    val density = LocalDensity.current
    val inset = ScribeSpacing.sm
    val drawnHeight = with(density) { (picture.height.coerceAtLeast(1) * THUMBNAIL_SCALE).dp }
    // shortcut: assumes the half-size scale; a diagram wider than the card at that scale draws smaller
    // and may fade early. Measure the fitted scale first if wide diagrams appear.
    val runsOn = drawnHeight + inset * 2 > height
    Canvas(
        Modifier
            .fillMaxWidth()
            .height(minOf(drawnHeight + inset * 2, height))
            .clip(MaterialTheme.shapes.medium)
            .background(LocalScribeSurfacePalette.current.card)
            .fadeWhenMoreBelow(runsOn)
            .semantics {
                contentDescription = description
                role = Role.Image
            },
    ) {
        val pad = inset.toPx()
        val scale = minOf(THUMBNAIL_SCALE * density.density, (size.width - pad * 2) / picture.width.coerceAtLeast(1))
        translate(left = (size.width - picture.width * scale) / 2, top = pad) {
            scale(scale, pivot = Offset.Zero) {
                drawIntoCanvas { it.nativeCanvas.drawPicture(picture) }
            }
        }
    }
}

private data class DiagramKey(val source: String, val theme: MermaidTheme, val maxWidth: Int)

/** Drawings by source, theme and width, so scrolling back or reopening a view does not draw them again. */
private val drawnDiagrams = LruCache<DiagramKey, DiagramState.Drawn>(DRAWN_DIAGRAMS_KEPT)

/** Puts [drawn] where a card's thumbnail looks first, for a preview that has no WebView to draw with. */
internal fun cacheDrawnDiagram(source: String, theme: MermaidTheme, drawn: DiagramState.Drawn) {
    drawnDiagrams.put(DiagramKey(source, theme, DEFAULT_DIAGRAM_WIDTH), drawn)
}

private const val DRAWN_DIAGRAMS_KEPT = 8

// A card's miniature draws a diagram at half the size its Document shows it.
private const val THUMBNAIL_SCALE = 0.5f
private const val MERMAID_INFO = "mermaid"
