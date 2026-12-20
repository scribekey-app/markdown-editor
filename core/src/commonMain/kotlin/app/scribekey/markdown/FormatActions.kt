// The editor's formatting controls and their arrangement: what each press writes, whether it reads
// as on, and how a customised row is stored. Shared so the phone and the Mac offer one toolbar.

package app.scribekey.markdown

/**
 * Every control the formatting toolbar can carry.
 *
 * Declaration order is the default order of the row, and it is also the order the customise sheet
 * opens in. Adding one is a value here plus a branch in [directEdit] and [isActive], and an icon in
 * each platform's toolbar mapping; the row itself has no list of controls to keep in step.
 */
enum class FormatAction(val label: String) {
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
fun FormatAction.directEdit(source: String, selection: SourceRange): TextEdit? = when (this) {
    FormatAction.Heading, FormatAction.Link -> null
    FormatAction.Bold -> toggleEmphasis(source, selection, Emphasis.Bold)
    FormatAction.Italic -> toggleEmphasis(source, selection, Emphasis.Italic)
    FormatAction.Highlight -> toggleEmphasis(source, selection, Emphasis.Highlight)
    FormatAction.Strikethrough -> toggleEmphasis(source, selection, Emphasis.Strikethrough)
    FormatAction.InlineCode -> toggleEmphasis(source, selection, Emphasis.Code)
    FormatAction.Bullet -> toggleBlock(source, selection, BlockKind.Bullet)
    FormatAction.Numbered -> toggleBlock(source, selection, BlockKind.Numbered)
    FormatAction.Checklist -> toggleBlock(source, selection, BlockKind.Task)
    FormatAction.CodeBlock -> toggleCodeBlock(source, selection)
    FormatAction.Quote -> toggleBlock(source, selection, BlockKind.Quote)
    FormatAction.Indent -> indentLines(source, selection, increase = true)
    FormatAction.Outdent -> indentLines(source, selection, increase = false)
}

/**
 * Whether the control reads as on where the cursor is.
 *
 * Indent and outdent are never on: they do a thing rather than describe a state, so a lit
 * segment would be claiming the text is "indented" the way it claims text is bold.
 */
fun FormatAction.isActive(active: ActiveFormats): Boolean = when (this) {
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
    FormatAction.Link -> active.link
    FormatAction.Indent, FormatAction.Outdent -> false
}

/**
 * The heading menu's pick: [level] written on the cursor's lines, or no heading for null. Picking
 * the level a line already has writes it again rather than toggling: the menu ticks the level set.
 */
fun pickHeading(source: String, selection: SourceRange, level: Int?): TextEdit =
    if (level == null) clearBlock(source, selection) else setHeading(source, selection, level)

/**
 * Heading sizes, as multiples of the editor's own body size.
 *
 * Six tiers because the picker offers six. The bottom two land under body size, which is what an
 * H5 and an H6 are for — a labelled sub-point, still bolder and still in the heading colour.
 */
private const val H1_SCALE = 1.5f
private const val H2_SCALE = 1.28f
private const val H3_SCALE = 1.12f
private const val H4_SCALE = 1.0f
private const val H5_SCALE = 0.94f
private const val H6_SCALE = 0.88f
private val HEADING_SCALE = listOf(H1_SCALE, H2_SCALE, H3_SCALE, H4_SCALE, H5_SCALE, H6_SCALE)

/** [level]'s size against body text, as every editor draws it and its menu row shows it. */
fun headingScale(level: Int): Float = HEADING_SCALE[(level - 1).coerceIn(0, HEADING_SCALE.lastIndex)]

/** One control's place in the row: where it sits, and whether it is there at all. */
data class ToolbarItem(val action: FormatAction, val visible: Boolean)

/** Every control, in declaration order, all shown. What a device that has never been told otherwise gets. */
val DefaultToolbar: List<ToolbarItem> = FormatAction.entries.map { ToolbarItem(it, visible = true) }

private const val HIDDEN_PREFIX = "-"

/**
 * The stored row as one line: names in order, hidden ones prefixed with `-`.
 *
 * Order and visibility travel together because they are one arrangement, and every action is
 * written whether or not it is shown — so hiding the lot is a real state rather than being confused
 * with never having customised anything. A control added in a later version is not in the string at
 * all and [decodeToolbar] appends it, visible, at the end.
 */
fun encodeToolbar(items: List<ToolbarItem>): String = items.joinToString(",") {
    if (it.visible) it.action.name else HIDDEN_PREFIX + it.action.name
}

fun decodeToolbar(stored: String?): List<ToolbarItem> {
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
fun moved(items: List<ToolbarItem>, index: Int, up: Boolean): List<ToolbarItem> {
    val target = if (up) index - 1 else index + 1
    if (index !in items.indices || target !in items.indices) return items
    return items.toMutableList().apply { add(target, removeAt(index)) }
}

/** [items] with the one at [index] shown or hidden. */
fun toggledVisibility(items: List<ToolbarItem>, index: Int): List<ToolbarItem> =
    items.mapIndexed { position, item ->
        if (position == index) item.copy(visible = !item.visible) else item
    }
