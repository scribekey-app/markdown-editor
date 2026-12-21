// TalkBack's side of the Shared list-item actions (`ListItemActions.kt` in :shared): a tap on a box, and a drag.

package app.scribekey.markdown.editor

import app.scribekey.markdown.ListItemAction
import app.scribekey.markdown.ListItemActionDescriptor
import app.scribekey.markdown.ListItemLabels
import app.scribekey.markdown.TextEdit
import app.scribekey.markdown.caretItemActions
import app.scribekey.markdown.fieldItemActions
import app.scribekey.markdown.listItemActions
import app.scribekey.markdown.resolveListItemAction
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange

/** The field's actions at Compose's selection: see the Shared `fieldItemActions`. */
fun fieldItemActions(
    source: CharSequence,
    selection: TextRange,
    caret: Boolean,
    labels: ListItemLabels,
): List<ListItemAction> = fieldItemActions(source, selection.toSourceRange(), caret, labels)

/** Every list item from [start] until [end] at Compose's selection: see the Shared `listItemActions`. */
fun listItemActions(
    source: String,
    start: Int,
    end: Int,
    selection: TextRange,
    labels: ListItemLabels,
): List<ListItemAction> = listItemActions(source, start, end, selection.toSourceRange(), labels)

/** The caret's item at Compose's selection: see the Shared `caretItemActions`. */
fun caretItemActions(
    source: CharSequence,
    selection: TextRange,
    labels: ListItemLabels,
): List<ListItemAction> = caretItemActions(source, selection.toSourceRange(), labels)

/** [actions] as TalkBack's, each applying its edit through [onEdit]. */
fun List<ListItemAction>.toCustomActions(onEdit: (TextEdit) -> Unit): List<CustomAccessibilityAction> =
    map { action ->
        CustomAccessibilityAction(action.label) {
            onEdit(action.edit)
            true
        }
    }

/**
 * Selection-free [ListItemActionDescriptor]s as TalkBack custom actions, resolving the live
 * [TextEdit] from [source] and [selection] only when invoked.
 */
fun List<ListItemActionDescriptor>.toCustomActions(
    source: () -> CharSequence,
    selection: () -> TextRange,
    onEdit: (TextEdit) -> Unit,
): List<CustomAccessibilityAction> = map { descriptor ->
    CustomAccessibilityAction(descriptor.label) {
        val edit = resolveListItemAction(source(), selection().toSourceRange(), descriptor)
        if (edit != null) {
            onEdit(edit)
            true
        } else {
            false
        }
    }
}

/** The node's one custom-action list. Never stack a second on a node that sets its own. */
fun Modifier.listItemActions(actions: List<ListItemAction>, onEdit: (TextEdit) -> Unit): Modifier =
    if (actions.isEmpty()) this else semantics { customActions = actions.toCustomActions(onEdit) }

/**
 * The node's one custom-action list, read inside [Modifier.semantics] so changes to [descriptors]
 * do not recompose the field and edits are computed only when an action runs. Never stack a second
 * on a node that sets its own.
 */
fun Modifier.listItemActions(
    descriptors: () -> List<ListItemActionDescriptor>,
    source: () -> CharSequence,
    selection: () -> TextRange,
    onEdit: (TextEdit) -> Unit,
): Modifier = semantics {
    descriptors().takeIf { it.isNotEmpty() }?.let { list ->
        customActions = list.toCustomActions(source, selection, onEdit)
    }
}
