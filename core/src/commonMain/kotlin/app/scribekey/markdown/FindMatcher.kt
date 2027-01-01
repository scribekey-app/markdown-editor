package app.scribekey.markdown

/**
 * Pure multiplatform finder that locates case-insensitive, non-overlapping occurrences of [query]
 * in [source] without mutating the underlying text.
 */
fun findMatches(source: String, query: String): List<SourceRange> {
    if (query.isEmpty() || source.isEmpty()) return emptyList()
    val matches = mutableListOf<SourceRange>()
    var cursor = 0
    while (cursor <= source.length - query.length) {
        val found = source.indexOf(query, startIndex = cursor, ignoreCase = true)
        if (found < 0) break
        val end = found + query.length
        matches += SourceRange(found, end)
        cursor = end
    }
    return matches
}
