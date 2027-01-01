// A read-only Markdown view that draws its fenced blocks through the adapters it is given.
// Presentation only: the source string, its offsets and everything copied, shared or exported from
// it stay exactly as written (ADR 0007).

package app.scribekey.markdown.editor

import app.scribekey.markdown.BlockKind
import app.scribekey.markdown.parseMarkdown
import app.scribekey.markdown.SourceRange
import app.scribekey.markdown.TextEdit
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle

/** A stretch of the source: Markdown as presented today, or one closed fence an adapter draws. */
sealed interface MarkdownPart {
    /** Source offsets, end exclusive; the parts cover the whole source in order. */
    val start: Int
    val end: Int

    data class Markdown(override val start: Int, override val end: Int) : MarkdownPart

    /**
     * [key] is the fence's info string, or [FRONTMATTER_BLOCK]; [source] is the text between the
     * delimiter lines, which is what gets drawn, and starts at [bodyStart] in the whole text.
     */
    data class Block(
        override val start: Int,
        override val end: Int,
        val key: String,
        val source: String,
        val bodyStart: Int,
    ) : MarkdownPart
}

/**
 * [source] split at its closed fences whose info string is one of [keys] (matched without case),
 * read from the editor's own parser so a fence is found exactly where the editor finds one. An
 * unclosed fence, or one with no key here, stays Markdown. With [FRONTMATTER_BLOCK] among [keys],
 * the frontmatter block the parser reports is the first part; [startsNote] false says [source] is not
 * a note's start, so it has none.
 */
fun markdownParts(source: String, keys: Set<String>, startsNote: Boolean = true): List<MarkdownPart> {
    val document = parseMarkdown(source, startsNote)
    val fences = document.lines.filter { it.kind == BlockKind.Code && it.level > 0 }
    val parts = mutableListOf<MarkdownPart>()
    var cursor = 0
    val frontmatter = document.frontmatter
    if (frontmatter != null && FRONTMATTER_BLOCK in keys) {
        val body = source.substring(frontmatter.bodyStart, frontmatter.bodyEnd).removeSuffix("\n")
        cursor = minOf(frontmatter.end + 1, source.length)
        parts += MarkdownPart.Block(0, cursor, FRONTMATTER_BLOCK, body, frontmatter.bodyStart)
    }
    fences.chunked(2).filter { it.size == 2 }.forEach { (open, close) ->
        val info = source.substring(open.start, open.end).trim().trimStart('`').trim()
        val keyed = !info.equals(FRONTMATTER_BLOCK, ignoreCase = true) &&
            keys.any { it.equals(info, ignoreCase = true) }
        if (!keyed) return@forEach
        val end = minOf(close.end + 1, source.length)
        if (open.start > cursor) parts += MarkdownPart.Markdown(cursor, open.start)
        val bodyStart = minOf(open.end + 1, close.start)
        val body = source.substring(bodyStart, close.start).removeSuffix("\n")
        parts += MarkdownPart.Block(open.start, end, info, body, bodyStart)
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
fun MarkdownWithBlocks(
    source: String,
    style: TextStyle,
    adapters: List<BlockAdapter<*>>,
    editorStyle: EditorStyle,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    /** Applies a tick or a move to [source]. Null leaves the text read-only. */
    onEdit: ((TextEdit) -> Unit)? = null,
    /** False when [source] is a piece of a note that does not start it, such as one speaker's block. */
    startsNote: Boolean = true,
    findHighlights: FindHighlightLayer? = null,
    /** Reports the active match's top Y offset in px relative to this composable for auto-scrolling. */
    onActiveMatchTop: ((Float) -> Unit)? = null,
) {
    val parts = remember(source, adapters, startsNote) {
        markdownParts(source, adapters.mapTo(HashSet()) { it.key }, startsNote)
    }
    if (parts.none { it is MarkdownPart.Block }) {
        ReaderPartText(
            source, 0, source, startsNote, style, color, onEdit, editorStyle, modifier,
            findHighlights = findHighlights,
            onActiveMatchTop = onActiveMatchTop,
        )
        return
    }
    BoxWithConstraints(modifier) {
        val width = maxWidth.value
        Column {
            parts.forEach { part ->
                MarkdownPartItem(
                    source = source,
                    part = part,
                    startsNote = startsNote,
                    width = width,
                    style = style,
                    color = color,
                    adapters = adapters,
                    editorStyle = editorStyle,
                    onEdit = onEdit,
                    findHighlights = findHighlights,
                    onActiveMatchTop = onActiveMatchTop,
                )
            }
        }
    }
}

@Composable
private fun MarkdownPartItem(
    source: String,
    part: MarkdownPart,
    startsNote: Boolean,
    width: Float,
    style: TextStyle,
    color: Color,
    adapters: List<BlockAdapter<*>>,
    editorStyle: EditorStyle,
    onEdit: ((TextEdit) -> Unit)?,
    findHighlights: FindHighlightLayer?,
    onActiveMatchTop: ((Float) -> Unit)?,
) {
    val text = source.substring(part.start, part.end)
    // Only the part at the note's start can hold frontmatter; text after a block never does.
    val partStartsNote = startsNote && part.start == 0
    var partTop by remember(part.start) { mutableFloatStateOf(0f) }
    val trimmed = text.removeSuffix("\n")
    val partFind = remember(findHighlights, part.start, trimmed.length) {
        findHighlights?.slice(part.start, part.start + trimmed.length)
    }
    val fallback: @Composable () -> Unit = {
        val shown = markdownPresentationThemed(AnnotatedString(trimmed), partStartsNote, findHighlights = partFind)
        Text(shown, color = color, style = style)
    }
    when (part) {
        is MarkdownPart.Markdown -> ReaderPartText(
            source, part.start, trimmed, partStartsNote, style, color, onEdit, editorStyle,
            modifier = Modifier.onGloballyPositioned { partTop = it.positionInParent().y },
            findHighlights = findHighlights,
            onActiveMatchTop = onActiveMatchTop?.let { report -> { lineTop -> report(partTop + lineTop) } },
        )
        is MarkdownPart.Block -> {
            val blockFind = remember(findHighlights, part.start, part.end) {
                findHighlights?.slice(part.start, part.end)
            }
            if (onActiveMatchTop != null && blockFind != null && blockFind.activeIndex >= 0) {
                LaunchedEffect(blockFind.activeIndex, blockFind.matches, partTop) { onActiveMatchTop(partTop) }
            }
            val adapter = adapters.first { it.key.equals(part.key, ignoreCase = true) }
            val edit = onEdit?.let { apply -> { edit: TextEdit -> apply(edit.shiftedBy(part.bodyStart)) } }
            Box(Modifier.onGloballyPositioned { partTop = it.positionInParent().y }) {
                MarkdownBlock(adapter, part.source, width, edit, fallback)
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
    edit: ((TextEdit) -> Unit)?,
    fallback: @Composable () -> Unit,
) {
    var onScreen by remember(body) { mutableStateOf(false) }
    val value = remember(adapter, body) { readBlock(adapter, body) }
    val watch = Modifier.onGloballyPositioned { if (!onScreen) onScreen = it.boundsInWindow().height > 0f }
    Column(watch) {
        val drawn = value != null && adapter.draw(value, widthDp, onScreen, edit)
        if (!drawn) fallback()
    }
}

/** [this] in the whole text's offsets, for a block whose body starts at [bodyStart]. */
private fun TextEdit.shiftedBy(bodyStart: Int): TextEdit = TextEdit(
    start = start + bodyStart,
    end = end + bodyStart,
    replacement = replacement,
    selection = SourceRange(selection.start + bodyStart, selection.end + bodyStart),
)

/** [adapter]'s reading of [body], or null when it has none: a block it cannot read shows its source. */
private fun <T : Any> readBlock(adapter: BlockAdapter<T>, body: String): T? =
    runCatching { adapter.read(body) }.getOrNull()
