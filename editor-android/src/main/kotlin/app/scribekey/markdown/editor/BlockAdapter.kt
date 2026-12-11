// The block adapters seam (#2091, ADR 0056 decision 8): the parser finds a fenced block, and an
// adapter the host registers gives it its meaning. A fence with no adapter stays code.

package app.scribekey.markdown.editor

import androidx.compose.runtime.Composable
import app.scribekey.markdown.TextEdit

/**
 * Draws the fences whose info string is [key] (matched without case), or with [FRONTMATTER_BLOCK] as
 * its key, the text's frontmatter block.
 *
 * [read] runs outside composition: null or a throw shows the block as its source. [draw] draws the
 * value [widthDp] wide and returns whether it drew; until it does, the source is shown. [visible] is
 * false until the block has come on screen, so an adapter can wait to do expensive work. A drawing
 * never writes the text: it hands a change to [edit], in offsets into the body [read] was given, and
 * the host applies it like any other edit. [edit] is null where the text is read-only.
 */
internal interface BlockAdapter<T : Any> {
    val key: String

    fun read(body: String): T?

    @Composable
    fun draw(value: T, widthDp: Float, visible: Boolean, edit: ((TextEdit) -> Unit)?): Boolean
}

/**
 * The key an adapter registers to draw the text's YAML frontmatter (ADR 0056 decision 8). No fence
 * matches it: only the block the parser reports at the start of the text.
 */
internal const val FRONTMATTER_BLOCK = "frontmatter"


/**
 * A drawn block in the field: the source it stands in for, end exclusive, and the height of the line
 * the host draws it over, in ems of the body size. Editing shows the source again.
 */
internal data class BlockSlot(val start: Int, val end: Int, val heightEm: Float)

/**
 * The line a drawn block covers; never stored. Like a mark's slot, a zero-width space with a
 * paragraph of its own as tall as the drawing, so screen readers hear the drawing's description
 * rather than its source.
 */
internal const val BLOCK_SLOT = "​"

/** Newlines ending the line just before a block's slot: its paragraph already breaks the line there. */
internal fun blockNewlines(source: String, blocks: List<BlockSlot>): List<Int> =
    blocks.map { it.start - 1 }.filter { it >= 0 && source[it] == '\n' }
