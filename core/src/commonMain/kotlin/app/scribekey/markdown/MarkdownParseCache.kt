package app.scribekey.markdown

import kotlin.concurrent.Volatile

/**
 * Bounded MRU-first cache of recently parsed strings and their results. Multi-part notes, speaker
 * bubbles, and study cards reuse cached parses across recomposition and re-entry; entries are
 * compared by content so they can never be stale, and the backing list is swapped as an immutable
 * snapshot via [Volatile] so concurrent callers stay lock-free and KMP-safe using only the Kotlin
 * standard library.
 */
internal object MarkdownParseCache {
    const val CAPACITY = 32
    const val MAX_SOURCE_LENGTH = 32_768

    @Volatile
    private var entries: List<Entry> = emptyList()

    private class Entry(val source: String, val startsNote: Boolean, val document: MarkdownDocument)

    fun get(source: String, startsNote: Boolean): MarkdownDocument? {
        val snapshot = entries
        val hitIndex = snapshot.indexOfFirst { it.startsNote == startsNote && it.source == source }
        if (hitIndex < 0) return null
        val entry = snapshot[hitIndex]
        if (hitIndex > 0) {
            entries = moveToFront(snapshot, hitIndex)
        }
        return entry.document
    }

    fun put(source: String, startsNote: Boolean, document: MarkdownDocument) {
        val current = entries
        val existingIndex = current.indexOfFirst {
            it.startsNote == startsNote && it.source == source
        }
        val nextSize = when {
            existingIndex >= 0 -> current.size
            current.size < CAPACITY -> current.size + 1
            else -> CAPACITY
        }
        val updated = ArrayList<Entry>(nextSize)
        updated.add(Entry(source, startsNote, document))
        var index = 0
        while (index < current.size && updated.size < CAPACITY) {
            if (index != existingIndex) {
                updated.add(current[index])
            }
            index++
        }
        entries = updated
    }

    fun clear() {
        entries = emptyList()
    }

    private fun moveToFront(snapshot: List<Entry>, hitIndex: Int): List<Entry> {
        val updated = ArrayList<Entry>(snapshot.size)
        updated.add(snapshot[hitIndex])
        for (index in snapshot.indices) {
            if (index != hitIndex) updated.add(snapshot[index])
        }
        return updated
    }
}
