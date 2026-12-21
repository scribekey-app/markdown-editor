// What a screen reader offers in place of the gestures a list takes: a tap on a box, and a drag.
// Each platform hands these to its own accessibility API (TalkBack's custom actions, VoiceOver's).

package app.scribekey.markdown

/** One action a list item offers: what the screen reader reads, and the one edit it applies. */
data class ListItemAction(val label: String, val edit: TextEdit)

/** What a list-item action does when invoked, without embedding a [TextEdit] or selection. */
enum class ListItemActionKind {
    ToggleTask,
    MoveUp,
    MoveDown,
}

/**
 * A selection-free descriptor for a list-item action: what the screen reader reads, which edit it
 * applies when invoked, and the item's line start offset for document-scoped actions (null for
 * caret-scoped actions, which resolve against the live caret).
 */
data class ListItemActionDescriptor(
    val label: String,
    val kind: ListItemActionKind,
    val lineStart: Int? = null,
)

/** The action labels, injected so the builders stay pure. Named ones take the item's text. */
class ListItemLabels(
    val check: (String) -> String,
    val uncheck: (String) -> String,
    val moveUp: (String) -> String,
    val moveDown: (String) -> String,
    /** The caret's own actions, which need no item named: the caret says which it is. */
    val caretCheck: String,
    val caretUncheck: String,
    val caretUp: String,
    val caretDown: String,
)

/**
 * Every list item whose first line starts in [start] until [end]: Check or Uncheck for a task, then
 * Move up and Move down where the item can go that way. Edits are in [source]'s own coordinates.
 * A line with no text of its own is left out, since its label would name nothing.
 */
fun listItemActions(
    source: String,
    start: Int,
    end: Int,
    selection: SourceRange,
    labels: ListItemLabels,
): List<ListItemAction> = parseMarkdown(source).lines
    .filter { it.start in start until end && isListItemLine(source, it) }
    .map { it to itemText(source, it) }
    .filter { (_, text) -> text.isNotEmpty() }
    // shortcut: only the first items get actions, so a very long checklist cannot bury the rest of
    // the menu; page this, or give each paragraph its own node, if people use longer lists by action.
    .take(MAX_ITEMS_WITH_ACTIONS)
    .flatMap { (line, text) ->
        listOfNotNull(
            taskToggleAtSourceOffset(source, line.start, selection)?.let {
                ListItemAction(if (line.checked) labels.uncheck(text) else labels.check(text), it)
            },
            moveListItem(source, selection, line.start, -1)?.let { ListItemAction(labels.moveUp(text), it) },
            moveListItem(source, selection, line.start, 1)?.let { ListItemAction(labels.moveDown(text), it) },
        )
    }

/**
 * Selection-free descriptors for every list item whose first line starts in [start] until [end]:
 * Check or Uncheck for a task, then Move up and Move down where the item can go that way.
 * Parses [source] once and checks adjacent siblings on one [ListLines] instance without building
 * edits. A line with no text of its own is left out, since its label would name nothing.
 */
fun listItemActionDescriptors(
    source: String,
    start: Int,
    end: Int,
    labels: ListItemLabels,
): List<ListItemActionDescriptor> {
    val lines = parseMarkdown(source).lines
    val list = ListLines(source, lines)
    val descriptors = mutableListOf<ListItemActionDescriptor>()
    var items = 0
    for (index in lines.indices) {
        if (items >= MAX_ITEMS_WITH_ACTIONS) break
        val line = lines[index]
        val text = if (line.start in start until end && list.isItem(index)) itemText(source, line) else ""
        if (text.isNotEmpty()) {
            if (hasTaskBox(source, line)) {
                val label = if (line.checked) labels.uncheck(text) else labels.check(text)
                descriptors.add(ListItemActionDescriptor(label, ListItemActionKind.ToggleTask, line.start))
            }
            if (list.previousSibling(index) != null) {
                descriptors.add(ListItemActionDescriptor(labels.moveUp(text), ListItemActionKind.MoveUp, line.start))
            }
            if (list.nextSibling(index) != null) {
                descriptors.add(
                    ListItemActionDescriptor(labels.moveDown(text), ListItemActionKind.MoveDown, line.start),
                )
            }
            items++
        }
    }
    return descriptors
}

/** A field's actions: the [caret]'s item, or else every item in the text. */
fun fieldItemActions(
    source: CharSequence,
    selection: SourceRange,
    caret: Boolean,
    labels: ListItemLabels,
): List<ListItemAction> = if (caret) {
    caretItemActions(source, selection, labels)
} else {
    source.toString().let { listItemActions(it, 0, it.length, selection, labels) }
}

/**
 * Selection-free descriptors for a field: the [caret]'s item when editing, or every item in the
 * text when reading. [caretOffset] is read only when [caret] is true, so read-mode callers never
 * subscribe to selection changes.
 */
fun fieldItemActionDescriptors(
    source: CharSequence,
    caret: Boolean,
    caretOffset: () -> Int,
    labels: ListItemLabels,
): List<ListItemActionDescriptor> = if (caret) {
    caretItemActionDescriptors(source, caretOffset(), labels)
} else {
    source.toString().let { listItemActionDescriptors(it, 0, it.length, labels) }
}

/** The caret's item: the tick for a task, then Move up and Move down where it can go that way. */
fun caretItemActions(
    source: CharSequence,
    selection: SourceRange,
    labels: ListItemLabels,
): List<ListItemAction> {
    val at = selection.min
    val line = parseMarkdownLines(source, at, at).lineAt(at)
    val toggle = taskToggleAtSourceOffset(source, at, selection)?.let {
        ListItemAction(if (line.checked) labels.caretUncheck else labels.caretCheck, it)
    }
    // Read on every caret move: the whole text is parsed only on a line that can be an item.
    val numberedBody = line.kind == BlockKind.Body && source.getOrNull(line.start + line.indent)?.isDigit() == true
    if (line.kind !in LIST_KINDS && !numberedBody) return listOfNotNull(toggle)
    val text = source.toString()
    return listOfNotNull(
        toggle,
        moveListItem(text, selection, at, -1)?.let { ListItemAction(labels.caretUp, it) },
        moveListItem(text, selection, at, 1)?.let { ListItemAction(labels.caretDown, it) },
    )
}

/**
 * Selection-free descriptors for the caret's item: the tick for a task, then Move up and Move down
 * where it can go that way. Parses the caret line once and checks adjacent siblings with
 * [canMoveListItem] without building a [TextEdit].
 */
fun caretItemActionDescriptors(
    source: CharSequence,
    caretOffset: Int,
    labels: ListItemLabels,
): List<ListItemActionDescriptor> {
    val at = caretOffset.coerceIn(0, source.length)
    val line = parseMarkdownLines(source, at, at).lineAt(at)
    val toggle = if (hasTaskBox(source, line)) {
        ListItemActionDescriptor(
            if (line.checked) labels.caretUncheck else labels.caretCheck,
            ListItemActionKind.ToggleTask,
        )
    } else {
        null
    }
    // Read on every caret move: the whole text is parsed only on a line that can be an item.
    val numberedBody = line.kind == BlockKind.Body && source.getOrNull(line.start + line.indent)?.isDigit() == true
    if (line.kind !in LIST_KINDS && !numberedBody) return listOfNotNull(toggle)
    val move = canMoveListItem(source.toString(), at)
    return listOfNotNull(
        toggle,
        if (move.up) ListItemActionDescriptor(labels.caretUp, ListItemActionKind.MoveUp) else null,
        if (move.down) ListItemActionDescriptor(labels.caretDown, ListItemActionKind.MoveDown) else null,
    )
}

/**
 * Computes the live [TextEdit] for [descriptor] against [source] and [selection] at invocation
 * time, returning null if the item can no longer be toggled or moved.
 */
fun resolveListItemAction(
    source: CharSequence,
    selection: SourceRange,
    descriptor: ListItemActionDescriptor,
): TextEdit? {
    val at = (descriptor.lineStart ?: selection.min).coerceIn(0, source.length)
    return when (descriptor.kind) {
        ListItemActionKind.ToggleTask -> taskToggleAtSourceOffset(source, at, selection)
        ListItemActionKind.MoveUp -> moveListItem(source.toString(), selection, at, -1)
        ListItemActionKind.MoveDown -> moveListItem(source.toString(), selection, at, 1)
    }
}

private fun hasTaskBox(source: CharSequence, line: MarkdownLine): Boolean =
    line.kind == BlockKind.Task && source.indexOf('[', startIndex = line.start) in line.start until line.markerEnd

/**
 * The line's words after its marker as they read, without emphasis delimiters or a link's address,
 * cut short enough to read as a label. A `1)` line is read as Body, so its number is taken off here.
 */
private fun itemText(source: String, line: MarkdownLine): String {
    val text = source.substring(line.markerEnd.coerceAtMost(line.end), line.end)
        .let { if (line.kind == BlockKind.Body) it.replaceFirst(NUMBER_PREFIX, "") else it }
        .replace(LINK, "$1")
        .replace(DELIMITERS, "")
        .trim()
    return if (text.length <= MAX_ITEM_TEXT) text else text.take(MAX_ITEM_TEXT).trimEnd() + "…"
}

private val LIST_KINDS = setOf(BlockKind.Bullet, BlockKind.Task, BlockKind.Numbered)
private val LINK = Regex("""\[([^\]]*)]\([^)]*\)""")
private val DELIMITERS = Regex("""\*\*|==|~~|`|(?<!\w)_|_(?!\w)""")
private val NUMBER_PREFIX = Regex("""^\s*\d+\)\s+""")

private const val MAX_ITEM_TEXT = 40

// Room for a long checklist (up to three actions each) while the actions menu stays scannable.
private const val MAX_ITEMS_WITH_ACTIONS = 40
