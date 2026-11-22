package app.scribekey.markdown

/**
 * The empty delimiter pair a collapsed cursor is sitting inside, delimiters included.
 *
 * The caller passes one marker at a time and [Emphasis] is walked in declaration order, which
 * matters for `**|**`: the two characters either side of the cursor are asterisks, and italic is
 * `_`, so the italic check cannot claim the same pair.
 */
fun emptyEmphasisAt(source: CharSequence, selection: SourceRange, marker: String): SourceRange? {
    val start = selection.min - marker.length
    val end = selection.min + marker.length
    val wrapped = selection.collapsed &&
        start >= 0 &&
        end <= source.length &&
        source.startsWith(marker, start) &&
        source.startsWith(marker, selection.min)
    return if (wrapped) SourceRange(start, end) else null
}
