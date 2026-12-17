package app.scribekey.markdown.editor

import androidx.compose.ui.text.TextRange
import app.scribekey.markdown.FormatAction
import app.scribekey.markdown.TextEdit
import app.scribekey.markdown.directEdit

/**
 * The splice one press produces at Compose's selection. The controls, their edits, their on state
 * and the stored arrangement are Shared code (`FormatActions.kt`), so the Mac offers the same row.
 */
fun FormatAction.directEdit(source: String, selection: TextRange): TextEdit? =
    directEdit(source, selection.toSourceRange())
