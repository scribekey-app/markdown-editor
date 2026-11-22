// What TalkBack offers in place of the gestures a list takes: a tap on a box, and (next) a drag.

package app.scribekey.ui.home.editor

import app.scribekey.markdown.isListItemLine
import app.scribekey.markdown.moveListItem
import app.scribekey.markdown.BlockKind
import app.scribekey.markdown.MarkdownLine
import app.scribekey.markdown.parseMarkdown
import app.scribekey.markdown.parseMarkdownLines
import app.scribekey.markdown.TextEdit
import app.scribekey.markdown.taskToggleAtSourceOffset
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import app.scribekey.R

/** One action a node offers: what TalkBack reads, and the one edit it applies. */
internal data class ListItemAction(val label: String, val edit: TextEdit)

/** The action labels, injected so the builders stay pure. Named ones take the item's text. */
internal class ListItemLabels(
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

@Composable
internal fun rememberListItemLabels(): ListItemLabels {
    val res = LocalResources.current
    return remember(res) {
        ListItemLabels(
            check = { res.getString(R.string.editor_check_item, it) },
            uncheck = { res.getString(R.string.editor_uncheck_item, it) },
            moveUp = { res.getString(R.string.editor_move_named_item_up, it) },
            moveDown = { res.getString(R.string.editor_move_named_item_down, it) },
            caretCheck = res.getString(R.string.editor_check_task),
            caretUncheck = res.getString(R.string.editor_uncheck_task),
            caretUp = res.getString(R.string.editor_move_item_up),
            caretDown = res.getString(R.string.editor_move_item_down),
        )
    }
}

/**
 * Every list item whose first line starts in [start] until [end]: Check or Uncheck for a task, then
 * Move up and Move down where the item can go that way. Edits are in [source]'s own coordinates.
 * A line with no text of its own is left out, since its label would name nothing.
 */
internal fun listItemActions(
    source: String,
    start: Int,
    end: Int,
    selection: TextRange,
    labels: ListItemLabels,
): List<ListItemAction> = parseMarkdown(source).lines
    .filter { it.start in start until end && isListItemLine(source, it) }
    .map { it to itemText(source, it) }
    .filter { (_, text) -> text.isNotEmpty() }
    // shortcut: only the first items get actions, so a very long checklist cannot bury the rest of
    // the menu; page this, or give each paragraph its own node, if people use longer lists by action.
    .take(MAX_ITEMS_WITH_ACTIONS)
    .flatMap { (line, text) ->
        val range = selection.toSourceRange()
        listOfNotNull(
            taskToggleAtSourceOffset(source, line.start, selection.toSourceRange())?.let {
                ListItemAction(if (line.checked) labels.uncheck(text) else labels.check(text), it)
            },
            moveListItem(source, range, line.start, -1)?.let { ListItemAction(labels.moveUp(text), it) },
            moveListItem(source, range, line.start, 1)?.let { ListItemAction(labels.moveDown(text), it) },
        )
    }

/** A field's actions: the [caret]'s item, or else every item in the text. */
internal fun fieldItemActions(
    source: CharSequence,
    selection: TextRange,
    caret: Boolean,
    labels: ListItemLabels,
): List<ListItemAction> = if (caret) {
    caretItemActions(source, selection, labels)
} else {
    source.toString().let { listItemActions(it, 0, it.length, selection, labels) }
}

/** The caret's item: the tick for a task, then Move up and Move down where it can go that way. */
internal fun caretItemActions(
    source: CharSequence,
    selection: TextRange,
    labels: ListItemLabels,
): List<ListItemAction> {
    val at = selection.min
    val line = parseMarkdownLines(source, at, at).lineAt(at)
    val toggle = taskToggleAtSourceOffset(source, at, selection.toSourceRange())?.let {
        ListItemAction(if (line.checked) labels.caretUncheck else labels.caretCheck, it)
    }
    // Read on every caret move: the whole text is parsed only on a line that can be an item.
    val numberedBody = line.kind == BlockKind.Body && source.getOrNull(line.start + line.indent)?.isDigit() == true
    if (line.kind !in LIST_KINDS && !numberedBody) return listOfNotNull(toggle)
    val text = source.toString()
    return listOfNotNull(
        toggle,
        moveListItem(text, selection.toSourceRange(), at, -1)?.let { ListItemAction(labels.caretUp, it) },
        moveListItem(text, selection.toSourceRange(), at, 1)?.let { ListItemAction(labels.caretDown, it) },
    )
}

/** [actions] as TalkBack's, each applying its edit through [onEdit]. */
internal fun List<ListItemAction>.toCustomActions(onEdit: (TextEdit) -> Unit): List<CustomAccessibilityAction> =
    map { action ->
        CustomAccessibilityAction(action.label) {
            onEdit(action.edit)
            true
        }
    }

/** The node's one custom-action list. Never stack a second on a node that sets its own. */
internal fun Modifier.listItemActions(actions: List<ListItemAction>, onEdit: (TextEdit) -> Unit): Modifier =
    if (actions.isEmpty()) this else semantics { customActions = actions.toCustomActions(onEdit) }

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
// Room for a long checklist (up to three actions each) while TalkBack's actions menu stays scannable.
private const val MAX_ITEMS_WITH_ACTIONS = 40
