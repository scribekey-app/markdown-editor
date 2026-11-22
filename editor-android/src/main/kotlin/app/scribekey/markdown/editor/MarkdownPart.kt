// A read-only Markdown view that draws its fenced blocks through the adapters it is given.
// Presentation only: the source string, its offsets and everything copied, shared or exported from
// it stay exactly as written (ADR 0007).

package app.scribekey.markdown.editor

import app.scribekey.markdown.BlockKind
import app.scribekey.markdown.parseMarkdown
import app.scribekey.markdown.TextEdit
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle

/** A stretch of the source: Markdown as presented today, or one closed fence an adapter draws. */
internal sealed interface MarkdownPart {
    /** Source offsets, end exclusive; the parts cover the whole source in order. */
    val start: Int
    val end: Int

    data class Markdown(override val start: Int, override val end: Int) : MarkdownPart

    /** [key] is the fence's info string; [source] is the text between the fence lines, which is what gets drawn. */
    data class Block(override val start: Int, override val end: Int, val key: String, val source: String) : MarkdownPart
}

/**
 * [source] split at its closed fences whose info string is one of [keys] (matched without case),
 * read from the editor's own parser so a fence is found exactly where the editor finds one. An
 * unclosed fence, or one with no key here, stays Markdown.
 */
internal fun markdownParts(source: String, keys: Set<String>): List<MarkdownPart> {
    val fences = parseMarkdown(source).lines.filter { it.kind == BlockKind.Code && it.level > 0 }
    val parts = mutableListOf<MarkdownPart>()
    var cursor = 0
    fences.chunked(2).filter { it.size == 2 }.forEach { (open, close) ->
        val info = source.substring(open.start, open.end).trim().trimStart('`').trim()
        if (keys.none { it.equals(info, ignoreCase = true) }) return@forEach
        val end = minOf(close.end + 1, source.length)
        if (open.start > cursor) parts += MarkdownPart.Markdown(cursor, open.start)
        val body = source.substring(minOf(open.end + 1, close.start), close.start).removeSuffix("\n")
        parts += MarkdownPart.Block(open.start, end, info, body)
        cursor = end
    }
    if (cursor < source.length || parts.isEmpty()) parts += MarkdownPart.Markdown(cursor, source.length)
    return parts
}

/**
 * [source] as the read-only views present Markdown, with each fence one of [adapters] reads drawn
 * by it once it is on screen. Until then, and whenever it cannot be drawn, the fence shows as text.
 */
@Composable
internal fun MarkdownWithBlocks(
    source: String,
    style: TextStyle,
    adapters: List<BlockAdapter<*>>,
    editorStyle: EditorStyle,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    /** Applies a tick or a move to [source]. Null leaves the text read-only. */
    onEdit: ((TextEdit) -> Unit)? = null,
) {
    val parts = remember(source, adapters) { markdownParts(source, adapters.mapTo(HashSet()) { it.key }) }
    if (parts.none { it is MarkdownPart.Block }) {
        ReaderPartText(source, 0, source, style, color, onEdit, editorStyle, modifier)
        return
    }
    BoxWithConstraints(modifier) {
        val width = maxWidth.value
        Column {
            parts.forEach { part ->
                val text = source.substring(part.start, part.end)
                val fallback: @Composable () -> Unit = {
                    val shown = markdownPresentationThemed(AnnotatedString(text.removeSuffix("\n")))
                    Text(shown, color = color, style = style)
                }
                when (part) {
                    is MarkdownPart.Markdown ->
                        ReaderPartText(source, part.start, text.removeSuffix("\n"), style, color, onEdit, editorStyle)
                    is MarkdownPart.Block -> {
                        val adapter = adapters.first { it.key.equals(part.key, ignoreCase = true) }
                        MarkdownBlock(adapter, part.source, width, fallback)
                    }
                }
            }
        }
    }
}

/** One block: [adapter]'s drawing once it has one, and [fallback], the source, until then or instead. */
@Composable
private fun <T : Any> MarkdownBlock(
    adapter: BlockAdapter<T>,
    body: String,
    widthDp: Float,
    fallback: @Composable () -> Unit,
) {
    var onScreen by remember(body) { mutableStateOf(false) }
    val value = remember(adapter, body) { readBlock(adapter, body) }
    val watch = Modifier.onGloballyPositioned { if (!onScreen) onScreen = it.boundsInWindow().height > 0f }
    Column(watch) {
        val drawn = value != null && adapter.Draw(value, widthDp, onScreen)
        if (!drawn) fallback()
    }
}

/** [adapter]'s reading of [body], or null when it has none: a block it cannot read shows its source. */
private fun <T : Any> readBlock(adapter: BlockAdapter<T>, body: String): T? =
    runCatching { adapter.read(body) }.getOrNull()
