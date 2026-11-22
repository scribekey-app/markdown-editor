package app.scribekey.markdown

/**
 * A selection in source offsets: [start] is where it was anchored and [end] where it was extended
 * to, so either may be the larger. Shared code's own selection type; each platform converts its
 * editor's selection at the call (Compose's `TextRange` on Android).
 */
data class SourceRange(val start: Int, val end: Int) {
    constructor(offset: Int) : this(offset, offset)

    init {
        require(start >= 0 && end >= 0) { "start and end cannot be negative. [start: $start, end: $end]" }
    }

    val min: Int get() = minOf(start, end)
    val max: Int get() = maxOf(start, end)
    val collapsed: Boolean get() = start == end
}
