// The inline marks seam (#2091): something the host draws in the text at a source offset. The field
// inserts a slot for it that is never stored, and the host draws over where the slot was laid out.

package app.scribekey.markdown.editor

import app.scribekey.markdown.MarkerOffsets
import app.scribekey.markdown.SourceRange

/**
 * One mark at [offset] in the stored text. An [inline] mark widens a slot in its line; any other
 * takes a line of its own, as tall as the host says. [glyph] is the slot's text, which is drawn
 * and never stored; [key] names the mark when the host is asked its height.
 */
interface InlineMark {
    val offset: Int
    val inline: Boolean
    val key: Long
    val glyph: String
}

/** What the host marks in one text: ranges it highlights, and marks it draws. */
data class InlineMarks(val highlights: List<SourceRange>, val marks: List<InlineMark>) {
    companion object {
        val None = InlineMarks(emptyList(), emptyList())
    }
}

/**
 * The host's marks for a field. [place] is read on every pass, so a mark follows its words through
 * edits; [heightEm] is a line mark's height in ems of the body size; [widthDp] is what an inline
 * mark reserves; [highlight] and [onHighlight] (ARGB) fill and ink a highlighted range.
 */
class InlineMarkLayer(
    val place: (String) -> InlineMarks,
    val heightEm: (Long) -> Float,
    val widthDp: Float,
    val highlight: Int,
    val onHighlight: Int,
)

/** Each mark's slot, at the offset it is inserted at in the rewritten text, in order. */
fun <M : InlineMark> markInserts(marks: List<M>, offsets: MarkerOffsets): List<Pair<Int, M>> =
    marks.map { offsets.map(it.offset) to it }.sortedBy { it.first }

/**
 * How much the slots lengthen the text before [offset]. A slot inserted at [offset] itself counts only
 * when [atOffset] says so: a style starting there takes the slot in, but the character stored there
 * is drawn after it.
 */
fun List<Pair<Int, InlineMark>>.insertedBefore(offset: Int, atOffset: Boolean = false): Int =
    sumOf { (at, mark) -> if (at < offset || atOffset && at == offset) mark.glyph.length else 0 }

/**
 * Prefix-sum index over the sorted list returned by [markInserts], answering [insertedBefore] in
 * O(log M) time per lookup.
 */
internal class MarkInsertOffsets(inserts: List<Pair<Int, InlineMark>>) {
    private val positions: IntArray = IntArray(inserts.size)
    private val prefixLengths: IntArray = IntArray(inserts.size + 1)

    init {
        for (i in inserts.indices) {
            val (at, mark) = inserts[i]
            positions[i] = at
            prefixLengths[i + 1] = prefixLengths[i] + mark.glyph.length
        }
    }

    fun insertedBefore(offset: Int, atOffset: Boolean = false): Int {
        var lo = 0
        var hi = positions.size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            val at = positions[mid]
            if (at < offset || (atOffset && at == offset)) {
                lo = mid + 1
            } else {
                hi = mid
            }
        }
        return prefixLengths[lo]
    }
}

/** Where each slot starts once every slot before it is in: its first character in the drawn text. */
fun <M : InlineMark> markSlotStarts(inserts: List<Pair<Int, M>>): List<Pair<Int, M>> {
    var shift = 0
    return inserts.map { (at, mark) -> (at + shift to mark).also { shift += mark.glyph.length } }
}

/**
 * Newlines that end the line just before a line mark's slot. The slot's paragraph already breaks the
 * line there, and a newline drawn too would leave an empty line above the mark.
 */
internal fun markNewlines(source: String, marks: List<InlineMark>): List<Int> =
    marks.filterNot { it.inline }.map { it.offset - 1 }.filter { it >= 0 && source[it] == '\n' }
