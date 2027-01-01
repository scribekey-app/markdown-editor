package app.scribekey.markdown

import app.scribekey.enhancement.PhoneUnicode

/**
 * The list item whose first line holds [at], moved [by] sibling positions: -1 is up one, +2 is down
 * two. One [TextEdit] whatever the distance, so a drag release is one undo step.
 *
 * An item is a bullet, task or numbered line plus every following non-blank line indented deeper
 * than it, so it moves with its children and jumps a sibling's whole block. Siblings share its
 * indent and its parent, and a run of them ends at a blank line, a heading, a code line or a line
 * no deeper than the item that is not an item. Numbers stay where they are, so a numbered list
 * still counts 1, 2, 3 after a move, and each position keeps its own `.` or `)`.
 *
 * Null when [by] is 0, when the line at [at] is not a list item, or when the move would run past
 * either end of the run. The selection follows the text it was on, the moved item included.
 */
fun moveListItem(source: String, selection: SourceRange, at: Int, by: Int, startsNote: Boolean = true): TextEdit? {
    val list = ListLines(source, parseMarkdown(source, startsNote).lines)
    val item = list.indexAt(at.coerceIn(0, source.length)).takeIf { by != 0 && list.isItem(it) }
        ?: return null
    val siblings = list.siblingsOf(item)
    val from = siblings.indexOf(item)
    // Checked as a range rather than by adding, so an extreme `by` cannot overflow into a valid index.
    return if (by in -from..(siblings.lastIndex - from)) list.reordered(siblings, from, from + by, selection) else null
}

/** Whether the list item at the cursor can move [up] or [down] by one sibling position. */
data class ListItemMoveAvailability(val up: Boolean, val down: Boolean)

private val NO_LIST_ITEM_MOVE = ListItemMoveAvailability(up = false, down = false)

/**
 * Whether the list item whose first line holds [at] can move up or down by one sibling position.
 *
 * Reads only the cursor's line first so non-list lines return without parsing the whole document.
 */
fun canMoveListItem(source: String, at: Int, startsNote: Boolean = true): ListItemMoveAvailability {
    val offset = at.coerceIn(0, source.length)
    val cursorLine = parseMarkdownLines(source, offset, offset).lineAt(offset)
    if (!isListItemLine(source, cursorLine)) return NO_LIST_ITEM_MOVE
    val list = ListLines(source, parseMarkdown(source, startsNote).lines)
    val item = list.indexAt(offset)
    return ListItemMoveAvailability(
        up = list.previousSibling(item) != null,
        down = list.nextSibling(item) != null,
    )
}

/**
 * Where a dragged item lands when it is dropped on [target]: [by] for [moveListItem], and the
 * sibling block it lands beside, as source offsets, so the surface can draw where it goes.
 */
data class ListItemDrop(val by: Int, val start: Int, val end: Int)

/**
 * A drop of the item whose first line holds [at] on the line holding [target]. A sibling's child
 * counts as that sibling. Null on the item's own block, outside its run, or on another parent's child.
 */
fun listItemDrop(source: String, at: Int, target: Int, startsNote: Boolean = true): ListItemDrop? {
    val list = ListLines(source, parseMarkdown(source, startsNote).lines)
    val item = list.indexAt(at.coerceIn(0, source.length)).takeIf { list.isItem(it) } ?: return null
    val line = list.indexAt(target.coerceIn(0, source.length))
    val siblings = list.siblingsOf(item)
    val slot = siblings.indexOfFirst { line in it until list.blockEnd(it) }
    val by = slot - siblings.indexOf(item)
    return siblings.getOrNull(slot)?.takeIf { by != 0 }?.let(list::block)?.let { ListItemDrop(by, it.start, it.end) }
}

/** Whether [line] is an item [moveListItem] moves: a bullet, task or numbered line, `1)` included. */
fun isListItemLine(source: String, line: MarkdownLine): Boolean = ListLines(source, listOf(line)).isItem(0)

/**
 * The numbered item whose `1.` or `1)` holds source offset [at], up to just past its delimiter,
 * where a tap on the delimiter's right half lands. Null anywhere else.
 */
fun listNumberLineAt(source: String, at: Int, startsNote: Boolean = true): MarkdownLine? =
    listNumberLineAt(source, parseMarkdown(source, startsNote), at)

/** [listNumberLineAt] over a pre-parsed [document], avoiding a second parse. */
fun listNumberLineAt(source: String, document: MarkdownDocument, at: Int): MarkdownLine? {
    val list = ListLines(source, document.lines)
    val index = list.indexAt(at.coerceIn(0, source.length))
    val number = list.numberAt(index) ?: return null
    return list.lines[index].takeIf { at in it.start..number.last + 1 }
}

/**
 * The digits and delimiter of a `1.` or `1)` marker after the indentation at [from] in [source], when
 * at least one space or tab follows and the marker ends by [end]; else null. The parser only reads `.`,
 * and a move must keep either. What `[ \t]*(\d{1,9}[.)])[ \t]+` found on the phone, whose `\d` is any
 * decimal digit (a surrogate pair read whole); the JDK's and Kotlin/Native's are ASCII (#2086).
 */
fun listNumberMarker(source: String, from: Int, end: Int): IntRange? {
    val first = pastSpacesAndTabs(source, from)
    var at = first
    var digits = 0
    while (at < source.length && digits <= MAX_LIST_NUMBER_DIGITS) {
        val cp = PhoneUnicode.codePointAt(source, at)
        if (!PhoneUnicode.isDecimalDigit(cp)) break
        at += PhoneUnicode.charCount(cp)
        digits++
    }
    val delimiter = source.getOrNull(at)
    if (digits !in 1..MAX_LIST_NUMBER_DIGITS || (delimiter != '.' && delimiter != ')')) return null
    val past = pastSpacesAndTabs(source, at + 1)
    return (first..at).takeIf { past > at + 1 && past <= end }
}

private fun pastSpacesAndTabs(source: String, from: Int): Int {
    var at = from
    while (at < source.length && (source[at] == ' ' || source[at] == '\t')) at++
    return at
}

private const val MAX_LIST_NUMBER_DIGITS = 9

private val ITEM_KINDS = setOf(BlockKind.Bullet, BlockKind.Task, BlockKind.Numbered)

/**
 * One item's lines, as source offsets.
 *
 * @param end past its last character, excluding the newline after it.
 * @param number the digits and delimiter of a numbered first line, or null.
 */
internal data class ItemBlock(val start: Int, val end: Int, val number: IntRange?)

/** An item where it lands: its new [start] offset, its [text], and how much its number grew. */
private data class PlacedBlock(val block: ItemBlock, val start: Int, val text: String, val numberDelta: Int)

internal class ListLines(val source: String, val lines: List<MarkdownLine>) {

    fun indexAt(offset: Int): Int = lines.indexOfLast { offset >= it.start }.coerceAtLeast(0)

    fun isItem(index: Int): Boolean = lines[index].kind in ITEM_KINDS || numberAt(index) != null

    fun numberAt(index: Int): IntRange? {
        val line = lines[index]
        if (line.kind != BlockKind.Body && line.kind != BlockKind.Numbered) return null
        return listNumberMarker(source, line.start, line.end)
    }

    private fun isBreak(index: Int): Boolean {
        val line = lines[index]
        return line.kind == BlockKind.Heading || line.kind == BlockKind.Code ||
            (line.start until line.end).all { PhoneUnicode.isWhitespace(source[it]) }
    }

    /** The line index past [item]'s block: the item and every deeper line under it. */
    fun blockEnd(item: Int): Int {
        var next = item + 1
        while (next < lines.size && !isBreak(next) && lines[next].indent > lines[item].indent) next++
        return next
    }

    private fun isSiblingOf(candidate: Int, item: Int): Boolean =
        !isBreak(candidate) && isItem(candidate) && lines[candidate].indent == lines[item].indent

    fun nextSibling(item: Int): Int? =
        blockEnd(item).takeIf { it < lines.size && isSiblingOf(it, item) }

    // The nearest line above at the item's depth or shallower decides; a sibling's block must also
    // end exactly here, which is what keeps a child from being read as its parent's sibling.
    fun previousSibling(item: Int): Int? {
        val above = (item - 1 downTo 0).firstOrNull { isBreak(it) || lines[it].indent <= lines[item].indent }
        return above?.takeIf { isSiblingOf(it, item) && blockEnd(it) == item }
    }

    fun siblingsOf(item: Int): List<Int> {
        val before = generateSequence(previousSibling(item)) { previousSibling(it) }.toList().asReversed()
        val after = generateSequence(nextSibling(item)) { nextSibling(it) }.toList()
        return before + item + after
    }

    fun block(item: Int): ItemBlock =
        ItemBlock(lines[item].start, lines[blockEnd(item) - 1].end, numberAt(item))

    fun reordered(siblings: List<Int>, from: Int, to: Int, selection: SourceRange): TextEdit {
        val low = minOf(from, to)
        val blocks = siblings.subList(low, maxOf(from, to) + 1).map(::block)
        val order = blocks.toMutableList().apply { add(to - low, removeAt(from - low)) }
        var cursor = blocks.first().start
        val placed = order.mapIndexed { position, block ->
            // Each position keeps the number it had, so only the lines in this span are renumbered.
            val slot = blocks[position].number
            val number = block.number
            val text = if (number != null && slot != null) {
                source.substring(block.start, number.first) + source.substring(slot) +
                    source.substring(number.last + 1, block.end)
            } else {
                source.substring(block.start, block.end)
            }
            val delta = if (number != null && slot != null) slot.count() - number.count() else 0
            PlacedBlock(block, cursor, text, delta).also { cursor += text.length + 1 }
        }
        val replacement = placed.joinToString("\n") { it.text }
        return TextEdit(
            blocks.first().start,
            blocks.last().end,
            replacement,
            movedSelection(selection, placed, placed[to - low], replacement.length),
        )
    }
}

/**
 * [selection] once [placed] are rewritten as one [replacementLength] span: each end follows the text
 * it was on. Ends in two different swapped items would come back reversed over other text, so such a
 * selection rests at the start of the [moved] item instead.
 */
private fun movedSelection(
    selection: SourceRange,
    placed: List<PlacedBlock>,
    moved: PlacedBlock,
    replacementLength: Int,
): SourceRange {
    val start = placed.minOf { it.block.start }
    val end = placed.maxOf { it.block.end }
    fun homeOf(offset: Int) = placed.firstOrNull { offset in it.block.start..it.block.end }
    fun map(offset: Int): Int {
        val home = homeOf(offset)
        return when {
            offset < start -> offset
            home == null -> offset + replacementLength - (end - start)
            else -> {
                val pastNumber = home.block.number?.let { offset > it.last } ?: false
                val relative = offset - home.block.start + if (pastNumber) home.numberDelta else 0
                home.start + relative.coerceIn(0, home.text.length)
            }
        }
    }
    val homes = listOf(homeOf(selection.start), homeOf(selection.end))
    return if (homes.none { it == null } && homes[0] !== homes[1]) {
        SourceRange(moved.start)
    } else {
        SourceRange(map(selection.start), map(selection.end))
    }
}
