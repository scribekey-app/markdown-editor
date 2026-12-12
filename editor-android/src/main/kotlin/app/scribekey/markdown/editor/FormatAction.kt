package app.scribekey.markdown.editor

import app.scribekey.markdown.toggleEmphasis
import app.scribekey.markdown.BlockKind
import app.scribekey.markdown.Emphasis
import app.scribekey.markdown.TextEdit
import app.scribekey.markdown.toggleBlock
import app.scribekey.markdown.indentLines
import app.scribekey.markdown.toggleCodeBlock
import app.scribekey.markdown.ActiveFormats
import androidx.compose.ui.text.TextRange

/**
 * Every control the formatting toolbar can carry.
 *
 * Declaration order is the default order of the row, and it is also the order the customise sheet
 * opens in. Adding one is a value here plus a branch in [directEdit] and [isActive], and an icon in
 * the toolbar's mapping; the row itself has no list of controls to keep in step.
 */
internal enum class FormatAction(val label: String) {
    Heading("Heading"),
    Bold("Bold"),
    Italic("Italic"),
    Bullet("Bulleted list"),
    Numbered("Numbered list"),
    Checklist("Checklist"),
    Highlight("Highlight"),
    Strikethrough("Strikethrough"),
    InlineCode("Code"),
    CodeBlock("Code block"),
    Quote("Quote"),
    Link("Link"),
    Indent("Indent"),
    Outdent("Outdent"),
}

/**
 * The splice one press produces, or null for the two that have to ask something first.
 *
 * Heading opens its size menu and Link opens a dialog for the address, so neither can answer from
 * the text and the cursor alone. Null rather than a thrown branch: the row has to know which two
 * open something anyway, and this is where that fact lives.
 */
internal fun FormatAction.directEdit(source: String, selection: TextRange): TextEdit? = when (this) {
    FormatAction.Heading, FormatAction.Link -> null
    FormatAction.Bold -> toggleEmphasis(source, selection.toSourceRange(), Emphasis.Bold)
    FormatAction.Italic -> toggleEmphasis(source, selection.toSourceRange(), Emphasis.Italic)
    FormatAction.Highlight -> toggleEmphasis(source, selection.toSourceRange(), Emphasis.Highlight)
    FormatAction.Strikethrough -> toggleEmphasis(source, selection.toSourceRange(), Emphasis.Strikethrough)
    FormatAction.InlineCode -> toggleEmphasis(source, selection.toSourceRange(), Emphasis.Code)
    FormatAction.Bullet -> toggleBlock(source, selection.toSourceRange(), BlockKind.Bullet)
    FormatAction.Numbered -> toggleBlock(source, selection.toSourceRange(), BlockKind.Numbered)
    FormatAction.Checklist -> toggleBlock(source, selection.toSourceRange(), BlockKind.Task)
    FormatAction.CodeBlock -> toggleCodeBlock(source, selection.toSourceRange())
    FormatAction.Quote -> toggleBlock(source, selection.toSourceRange(), BlockKind.Quote)
    FormatAction.Indent -> indentLines(source, selection.toSourceRange(), increase = true)
    FormatAction.Outdent -> indentLines(source, selection.toSourceRange(), increase = false)
}

/**
 * Whether the control reads as on where the cursor is.
 *
 * Indent, outdent and link are never on: they do a thing rather than describe a state, so a lit
 * segment would be claiming the text is "indented" the way it claims text is bold.
 */
internal fun FormatAction.isActive(active: ActiveFormats): Boolean = when (this) {
    FormatAction.Heading -> active.headingLevel != null
    FormatAction.Bold -> Emphasis.Bold in active.emphasis
    FormatAction.Italic -> Emphasis.Italic in active.emphasis
    FormatAction.Highlight -> Emphasis.Highlight in active.emphasis
    FormatAction.Strikethrough -> Emphasis.Strikethrough in active.emphasis
    FormatAction.InlineCode -> Emphasis.Code in active.emphasis
    FormatAction.Bullet -> active.bullet
    FormatAction.Numbered -> active.numbered
    FormatAction.Checklist -> active.task
    FormatAction.CodeBlock -> active.codeBlock
    FormatAction.Quote -> active.quote
    FormatAction.Link, FormatAction.Indent, FormatAction.Outdent -> false
}

/** One control's place in the row: where it sits, and whether it is there at all. */
internal data class ToolbarItem(val action: FormatAction, val visible: Boolean)

/**
 * [items] without Quote unless [quotes]: the Quotes toggle's gate on the row (#2090). A row
 * rearranged while it is off is stored without Quote, which comes back at the row's end once the
 * toggle is on, as a control new to the build does ([decodeToolbar]).
 */
internal fun offeredToolbar(items: List<ToolbarItem>, quotes: Boolean): List<ToolbarItem> =
    if (quotes) items else items.filterNot { it.action == FormatAction.Quote }

/** Every control, in declaration order, all shown. What a device that has never been told otherwise gets. */
internal val DefaultToolbar: List<ToolbarItem> = FormatAction.entries.map { ToolbarItem(it, visible = true) }

private const val HIDDEN_PREFIX = "-"

/**
 * The stored row as one line: names in order, hidden ones prefixed with `-`.
 *
 * Order and visibility travel together because they are one arrangement, and every action is
 * written whether or not it is shown — so hiding the lot is a real state rather than being confused
 * with never having customised anything. A control added in a later version is not in the string at
 * all and [decodeToolbar] appends it, visible, at the end.
 */
internal fun encodeToolbar(items: List<ToolbarItem>): String = items.joinToString(",") {
    if (it.visible) it.action.name else HIDDEN_PREFIX + it.action.name
}

internal fun decodeToolbar(stored: String?): List<ToolbarItem> {
    if (stored.isNullOrBlank()) return DefaultToolbar
    val parsed = stored.split(",").mapNotNull { entry ->
        val hidden = entry.startsWith(HIDDEN_PREFIX)
        val name = entry.removePrefix(HIDDEN_PREFIX)
        // An unknown name is a control that has since been removed. Dropping it is what keeps a
        // stored arrangement from outliving the code that could act on it.
        FormatAction.entries.firstOrNull { it.name == name }?.let { ToolbarItem(it, visible = !hidden) }
    }.distinctBy { it.action }
    val missing = DefaultToolbar.filter { default -> parsed.none { it.action == default.action } }
    return parsed + missing
}

/** [items] with the one at [index] swapped with its neighbour, or unchanged at either end. */
internal fun moved(items: List<ToolbarItem>, index: Int, up: Boolean): List<ToolbarItem> {
    val target = if (up) index - 1 else index + 1
    if (index !in items.indices || target !in items.indices) return items
    return items.toMutableList().apply { add(target, removeAt(index)) }
}

/** [items] with the one at [index] shown or hidden. */
internal fun toggledVisibility(items: List<ToolbarItem>, index: Int): List<ToolbarItem> =
    items.mapIndexed { position, item ->
        if (position == index) item.copy(visible = !item.visible) else item
    }
