package app.scribekey.markdown.editor

import app.scribekey.markdown.MarkdownDocument
import app.scribekey.markdown.MarkdownLine
import app.scribekey.markdown.MarkerOffsets
import app.scribekey.markdown.MarkerRewrite
import app.scribekey.markdown.SourceRange
import app.scribekey.markdown.TextEdit
import app.scribekey.markdown.collapsedLinkUrlAtDrawnOffset
import app.scribekey.markdown.listGlyphLineAt
import app.scribekey.markdown.markerRewrites
import app.scribekey.markdown.parseMarkdown
import app.scribekey.markdown.sourceOffsetAtDrawn
import app.scribekey.markdown.taskToggleAtDrawnOffset

/**
 * Immutable per-gesture snapshot of the parsed document and rewrites computed once on pointer down
 * and reused across hit tests, drag coordinate mapping, and release revalidation.
 */
internal class EditorGestureSnapshot(
    val source: String,
    val selection: SourceRange,
    val editing: Boolean,
    val document: MarkdownDocument,
    val rewrites: List<MarkerRewrite>,
) {
    private val offsets: MarkerOffsets? by lazy(LazyThreadSafetyMode.NONE) {
        if (document.links.isEmpty()) null else MarkerOffsets(rewrites)
    }

    fun taskToggleAt(drawnOffset: Int): TextEdit? =
        taskToggleAtDrawnOffset(source, document, rewrites, selection, drawnOffset)

    fun listGlyphLineAt(drawnOffset: Int): MarkdownLine? =
        listGlyphLineAt(source, document, rewrites, drawnOffset)

    fun lineAt(sourceOffset: Int): MarkdownLine = document.lineAt(sourceOffset)

    fun collapsedLinkUrlAt(drawnOffset: Int): String? {
        val linkOffsets = offsets ?: return null
        return collapsedLinkUrlAtDrawnOffset(
            document = document,
            rewrites = rewrites,
            selection = selection,
            drawnOffset = drawnOffset,
            editing = editing,
            offsets = linkOffsets,
        )
    }

    fun toSource(drawnOffset: Int, slots: List<Pair<Int, InlineMark>>): Int =
        sourceOffsetAtDrawn(rewrites, withoutSlots(drawnOffset, slots))

    companion object {
        fun create(
            source: String,
            selection: SourceRange,
            editing: Boolean,
            diagrams: List<MarkerRewrite>,
            parse: (CharSequence) -> MarkdownDocument = ::parseMarkdown,
            computeRewrites: (
                CharSequence,
                MarkdownDocument,
                SourceRange,
                Boolean,
                List<MarkerRewrite>,
            ) -> List<MarkerRewrite> = { src, doc, sel, isEditing, diags ->
                markerRewrites(src, doc, sel, isEditing, diags)
            },
        ): EditorGestureSnapshot {
            val document = parse(source)
            val rewrites = computeRewrites(source, document, selection, editing, diagrams)
            return EditorGestureSnapshot(source, selection, editing, document, rewrites)
        }
    }
}

/**
 * Immutable per-part snapshot of the parsed document and rewrites computed once per unchanged
 * [partText] and reused across every reader touch gesture.
 */
internal class ReaderGestureSnapshot(
    val partText: String,
    val partStart: Int,
    val document: MarkdownDocument,
    val rewrites: List<MarkerRewrite>,
) {
    fun taskToggleAt(drawnOffset: Int): TextEdit? =
        readerTaskToggle(partText, document, rewrites, partStart, drawnOffset)

    fun listGlyphLineAt(drawnOffset: Int): MarkdownLine? =
        listGlyphLineAt(partText, document, rewrites, drawnOffset)

    fun toSource(drawnOffset: Int): Int = sourceOffsetAtDrawn(rewrites, drawnOffset)

    companion object {
        fun create(
            partText: String,
            partStart: Int,
            startsNote: Boolean,
            parse: (CharSequence, Boolean) -> MarkdownDocument = ::parseMarkdown,
            computeRewrites: (CharSequence, MarkdownDocument) -> List<MarkerRewrite> = { text, doc ->
                markerRewrites(text, doc, SourceRange(0), editing = false)
            },
        ): ReaderGestureSnapshot {
            val document = parse(partText, startsNote)
            val rewrites = computeRewrites(partText, document)
            return ReaderGestureSnapshot(partText, partStart, document, rewrites)
        }
    }
}
