package app.scribekey.markdown

/**
 * A seed to one Markdown case: the same text, selection and window on every platform.
 *
 * Not `kotlin.random`: Kotlin promises one sequence per seed only within one runtime version, so
 * the JVM, Kotlin/Native and a later Kotlin could disagree. This is a 64-bit linear congruential
 * generator on `Long` arithmetic, which wraps the same everywhere, so a seed printed by a failure on
 * Linux reproduces on the Mac, the simulator and the JVM (#2088).
 */
internal class SeededRandom(seed: Long) {
    private var state = seed * MULTIPLIER + INCREMENT

    /** A number in `0 until bound`, from the high bits (the low bits of an LCG cycle quickly). */
    fun next(bound: Int): Int {
        state = state * MULTIPLIER + INCREMENT
        return ((state ushr HIGH_BITS_SHIFT) % bound).toInt()
    }

    fun <T> pick(items: List<T>): T = items[next(items.size)]

    private companion object {
        const val MULTIPLIER = 6364136223846793005L
        const val INCREMENT = 1442695040888963407L
        const val HIGH_BITS_SHIFT = 33
    }
}

/** What the editor sees: the source, where the selection sits and the window the cursor reads. */
internal class MarkdownCase(val seed: Long) {
    private val random = SeededRandom(seed)

    val text: String = buildText()
    val selection: SourceRange = randomSelection()
    val window: SourceRange = randomSelection()

    /** Whether the field is being edited, which decides which markers stay raw. */
    val editing: Boolean = random.next(EDITING_ONE_IN) != 0

    /** Every part of a failure a person needs to reproduce it. */
    fun describe(extra: String = ""): String =
        "seed=$seed text=${show(text)} selection=$selection window=$window editing=$editing" +
            if (extra.isEmpty()) "" else " $extra"

    private fun buildText(): String {
        val pieces = 1 + random.next(MAX_PIECES)
        val body = buildString { repeat(pieces) { append(random.pick(FRAGMENTS)) } }
        return frontmatterPrefix() + quoted(body)
    }

    /**
     * One case in [QUOTES_ONE_IN] has quote markers at the start of some of its lines (#2090). Drawn
     * from a generator of its own, so the cases without them are the ones they were before.
     */
    private fun quoted(body: String): String {
        val own = SeededRandom(seed xor QUOTES_SALT)
        if (own.next(QUOTES_ONE_IN) != 0) return body
        return body.split('\n').joinToString("\n") { line ->
            if (own.next(2) == 0) own.pick(QUOTES) + line else line
        }
    }

    /**
     * One case in [FRONTMATTER_ONE_IN] opens with frontmatter (#2094). Drawn from a generator of its
     * own, so the cases without it are the ones they were before frontmatter was added.
     */
    private fun frontmatterPrefix(): String {
        val own = SeededRandom(seed xor FRONTMATTER_SALT)
        return if (own.next(FRONTMATTER_ONE_IN) == 0) own.pick(FRONTMATTER) else ""
    }

    private fun randomSelection(): SourceRange {
        val first = random.next(text.length + 1)
        val second = random.next(text.length + 1)
        return if (random.next(COLLAPSED_ONE_IN) == 0) SourceRange(first) else SourceRange(first, second)
    }

    companion object {
        private const val MAX_PIECES = 24
        private const val COLLAPSED_ONE_IN = 3
        private const val EDITING_ONE_IN = 8
        private const val FRONTMATTER_ONE_IN = 4
        private const val FRONTMATTER_SALT = 0x2094L
        private const val QUOTES_ONE_IN = 4
        private const val QUOTES_SALT = 0x2090L

        // Spaced and unspaced, nested, indented, and a marker followed by more than one space.
        private val QUOTES = listOf("> ", ">", "> > ", ">>", ">>> ", "  > ", ">  ", "> - ", "> # ")

        // Readable properties, an empty block, a block whose lines would be Markdown anywhere else,
        // and openings that are not frontmatter at all (no closing line, or text after it).
        private val FRONTMATTER = listOf(
            "---\ntitle: Plan\ntags:\n  - a\n---\n",
            "---\ndone: true\nflow: [a, \"b\"]\n---\n",
            "---\n---\n",
            "---\n# not: heading\n- [ ] x\n**b**\n```\n---\n",
            "---\na: b\n---",
            "---\na: b\n",
        )

        // Ordinary words, line breaks, every marker the parser knows, half-typed markers, tabs,
        // characters above U+FFFF (written as surrogate pairs) and right-to-left text.
        private val FRAGMENTS = listOf(
            "hello", "world", "snake_case", "na\u00EFve", "caf\u00E9", "a", "x", " ", "  ", "\t", "    ",
            "\n", "\n", "\n", "\n\n", " \n", "\t\n",
            "# ", "## ", "###### ", "####### ", "#", "#tag",
            "- ", "* ", "+ ", "-", "*", "+",
            "- [ ] ", "- [x] ", "- [X] ", "- [", "- [ ]", "- [ ", "[ ] ", "[x]",
            "1. ", "12. ", "007. ", "1.", "1.5", "\u0663. ", "\uD835\uDFD9. ", "9999999999. ",
            "```", "```kotlin\n", "````", "``` \n", "``", "`", "`code`",
            "**", "**bold**", "**half", "*", "_", "_it_", "_half", "==", "==mark==", "~~", "~~gone~~", "~", "=",
            "\uD83D\uDE00", "\uD835\uDCB3", "\uD800\uDF48", "e\u0301",
            "\u05E9\u05DC\u05D5\u05DD", "\u0645\u0631\u062D\u0628\u0627", "\u202E", "\u200F",
        )

        /** An edit with its replacement escaped, so a bidi override in it cannot reorder a log line. */
        fun show(edit: TextEdit): String =
            "TextEdit(${edit.start}..${edit.end}, ${show(edit.replacement)}, selection=${edit.selection})"

        fun show(rewrites: List<MarkerRewrite>): String =
            rewrites.joinToString(prefix = "[", postfix = "]") { "(${it.start}..${it.end} -> ${show(it.replacement)})" }

        /** [text] on one line with every character a person could not read as itself written as `\uXXXX`. */
        fun show(text: String): String = buildString {
            append('"')
            for (char in text) {
                when {
                    char == '\n' -> append("\\n")
                    char == '\t' -> append("\\t")
                    char == '"' -> append("\\\"")
                    char == '\\' -> append("\\\\")
                    char.code in PRINTABLE_ASCII -> append(char)
                    else -> append("\\u").append(char.code.toString(HEX).padStart(HEX_DIGITS, '0').uppercase())
                }
            }
            append('"')
        }

        private val PRINTABLE_ASCII = 0x20..0x7E
        private const val HEX = 16
        private const val HEX_DIGITS = 4
    }
}
