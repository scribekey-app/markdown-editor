// The Compose selection and Shared code's, converted at each call into app.scribekey.markdown.

package app.scribekey.markdown.editor

import androidx.compose.ui.text.TextRange
import app.scribekey.markdown.MarkerRewrite
import app.scribekey.markdown.SourceRange

internal fun TextRange.toSourceRange(): SourceRange = SourceRange(start, end)

internal fun SourceRange.toTextRange(): TextRange = TextRange(start, end)

/** Each drawn block as the one [BLOCK_SLOT] the field shows in place of its fence. */
internal fun List<BlockSlot>.asRewrites(): List<MarkerRewrite> = map { MarkerRewrite(it.start, it.end, BLOCK_SLOT) }
