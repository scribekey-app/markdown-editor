// The Compose selection and Shared code's, converted at each call into app.scribekey.markdown.

package app.scribekey.ui.home.editor

import androidx.compose.ui.text.TextRange
import app.scribekey.markdown.MarkerRewrite
import app.scribekey.markdown.SourceRange

internal fun TextRange.toSourceRange(): SourceRange = SourceRange(start, end)

internal fun SourceRange.toTextRange(): TextRange = TextRange(start, end)

/** Each drawn diagram as the one [DIAGRAM_SLOT] the field shows in place of its fence. */
internal fun List<DiagramSlot>.asRewrites(): List<MarkerRewrite> = map { MarkerRewrite(it.start, it.end, DIAGRAM_SLOT) }
