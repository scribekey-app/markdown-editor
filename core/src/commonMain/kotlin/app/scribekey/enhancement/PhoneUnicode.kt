package app.scribekey.enhancement

// Code point classes, case folds and the word boundary as the API 36 phone reads them (ICU 76.1,
// Unicode 16.0), generated from a dump of that phone (#1773). Every engine reads these rather than
// its own tables, so the Dictionary and the cleanup rules give the phone's answer on every Client:
// one table everywhere (#1464). Regenerate the data only from a device run, never from the JVM or
// Kotlin/Native (ADR 0041). The script and Sentence_Break tables are from a 22 Nov 2026 dump of
// that phone (#2110); ParagraphBreaksDeviceTest checks them there at every code point.
// The upper-case map is from a 23 Nov 2026 dump (#2173); FallbackLayoutDeviceTest checks it there.
// The lower-case map and the two paths' cased and case-ignorable sets are from a 29 Nov 2026 dump (#2299);
// MarketplaceDeviceTest checks lowercase() against the phone's there.

/** The phone's Unicode, read the same way on every engine. */
// One function per question a caller asks of the tables; splitting the object would split the tables.
@Suppress("TooManyFunctions")
object PhoneUnicode {
    /** General category L (Lu, Ll, Lt, Lm, Lo). */
    fun isLetter(cp: Int): Boolean = cp in LETTERS

    /** General category Nd. */
    fun isDecimalDigit(cp: Int): Boolean = cp in DECIMAL_DIGITS

    /** General category N (Nd, Nl, No). */
    fun isNumber(cp: Int): Boolean = cp in DECIMAL_DIGITS || cp in OTHER_NUMBERS

    /** General category Lu: the phone's `\p{Lu}`. */
    fun isUppercaseLetter(cp: Int): Boolean = cp in UPPERCASE_LETTERS

    /** General category Ll: the phone's `\p{Ll}`, and what its `Char.isLowerCase()` reads (#2110). */
    fun isLowercaseLetter(cp: Int): Boolean = cp in LOWERCASE_LETTERS

    /**
     * The phone's `Character.toUpperCase(cp)`, which its `Char.uppercaseChar()` reads: one code point
     * for one, so ß stays ß. The JDK and Kotlin/Native lack some of its Unicode 16 pairs (#2173).
     */
    fun uppercase(cp: Int): Int = cp + UPPERCASES.delta(cp)

    /**
     * The phone's `\w` (alphabetic, a mark, a decimal digit, a connector, ZWNJ or ZWJ), dumped from
     * the API 36 emulator on 17 Nov 2026 (#1773). Not [isWordBoundary]'s set, which passes over
     * extending marks.
     */
    fun isWordChar(cp: Int): Boolean = cp in WORD

    /**
     * The phone's `Char.isWhitespace()`, what its `trim()` and `isBlank()` read: Java's white space and
     * the space separators. U+001C to U+001F and U+180E are white space; U+0085 is not.
     */
    fun isWhitespace(c: Char): Boolean = c.code in WHITESPACE

    /**
     * The phone's regex `\s`, Unicode White_Space: U+0085 is one; U+001C to U+001F and U+180E are not.
     * The JDK and Kotlin/Native read `\s` as ASCII only.
     */
    fun isRegexWhitespace(c: Char): Boolean = c.code in REGEX_WHITESPACE

    /** Script Han, Hiragana, Katakana, Hangul, Thai, Lao, Khmer or Myanmar: written without spaces between words. */
    fun isNoSpaceScript(cp: Int): Boolean = cp in NO_SPACE_SCRIPTS

    /**
     * Script Han, Hiragana or Katakana, read per UTF-16 unit as the phone's
     * `Character.UnicodeScript.of(c.code)` does, so a surrogate is neither.
     */
    fun isHanOrKana(c: Char): Boolean = c.code in HAN_OR_KANA

    /** [cp]'s Sentence_Break value, numbered as ICU's `UCharacter.SentenceBreak`: 0 is Other. */
    fun sentenceBreak(cp: Int): Int = SENTENCE_BREAKS.delta(cp)

    /** [cp]'s full case fold, ICU's default (not Turkic): one code point, or several (ß is ss). */
    fun caseFold(cp: Int): IntArray = MULTI_FOLDS[cp] ?: intArrayOf(singleFold(cp))

    /** The first code point of [cp]'s full case fold, without building the fold: what a matcher indexes by. */
    fun firstFold(cp: Int): Int = MULTI_FOLDS[cp]?.first() ?: singleFold(cp)

    /** [text]'s full case fold, code point by code point. */
    fun caseFold(text: String): IntArray {
        // A fold is at most three code points, so a buffer of three per UTF-16 unit always holds it.
        val out = IntArray(text.length * MAX_FOLD_LENGTH)
        var size = 0
        var at = 0
        while (at < text.length) {
            val cp = codePointAt(text, at)
            val multi = MULTI_FOLDS[cp]
            if (multi == null) {
                out[size++] = singleFold(cp)
            } else {
                multi.copyInto(out, size)
                size += multi.size
            }
            at += charCount(cp)
        }
        return out.copyOf(size)
    }

    /**
     * Where [text] from [start], case folded in full, reads [folded], or -1: what the phone's
     * case-insensitive literal and back reference match. The match ends on a whole input character:
     * `xs` does not read the start of `xß`.
     */
    fun foldedMatchEnd(text: String, start: Int, folded: IntArray): Int {
        var at = start
        var matched = 0
        while (matched >= 0 && matched < folded.size && at < text.length) {
            val cp = codePointAt(text, at)
            at += charCount(cp)
            matched = matchedPast(cp, folded, matched)
        }
        return if (matched == folded.size) at else -1
    }

    private fun singleFold(cp: Int): Int = cp + SINGLE_FOLDS.delta(cp)

    /**
     * How much of [folded] matches once [cp]'s fold is read on from [from], or -1 where it differs or runs past.
     * Most code points fold to one, which is compared without building an array for it.
     */
    private fun matchedPast(cp: Int, folded: IntArray, from: Int): Int {
        val multi = MULTI_FOLDS[cp]
        if (multi == null) return if (singleFold(cp) == folded[from]) from + 1 else -1
        val end = from + multi.size
        return if (end <= folded.size && multi.indices.all { multi[it] == folded[from + it] }) end else -1
    }

    /**
     * The phone's `\b` at [index], ICU's rule: a word character is alphabetic, a mark, a decimal
     * digit, a connector, ZWNJ or ZWJ. Looking back, a mark that extends a grapheme or a format
     * character is passed over, and there is never a boundary just before one.
     */
    fun isWordBoundary(text: String, index: Int): Boolean {
        val here = if (index < text.length) codePointAt(text, index) else NONE
        if (here in BOUNDARY_PASSED_OVER) return false
        var at = index
        var before = NONE
        while (at > 0 && before == NONE) {
            val cp = codePointBefore(text, at)
            at -= charCount(cp)
            if (cp !in BOUNDARY_PASSED_OVER) before = cp
        }
        return (here in BOUNDARY_WORD) != (before in BOUNDARY_WORD)
    }

    /** The code point starting at [index]: a surrogate pair read whole, a lone surrogate as itself. */
    fun codePointAt(text: String, index: Int): Int {
        val high = text[index]
        val low = text.getOrNull(index + 1)
        return if (high.isHighSurrogate() && low != null && low.isLowSurrogate()) {
            SUPPLEMENTARY_START + ((high.code - Char.MIN_HIGH_SURROGATE.code) shl SURROGATE_BITS) +
                (low.code - Char.MIN_LOW_SURROGATE.code)
        } else {
            high.code
        }
    }

    /** The code point ending just before [index]. */
    fun codePointBefore(text: String, index: Int): Int {
        val pair = index >= 2 && text[index - 1].isLowSurrogate() && text[index - 2].isHighSurrogate()
        return codePointAt(text, if (pair) index - 2 else index - 1)
    }

    /** How many UTF-16 units [cp] takes. */
    fun charCount(cp: Int): Int = if (cp >= SUPPLEMENTARY_START) 2 else 1

    /**
     * The phone's `lowercase()`, `toLowerCase(Locale.ROOT)`, which the JDK and Kotlin/Native read otherwise (#2299).
     * Its `CaseMapper` lowers a text with no İ and no surrogate unit by unit, and writes Σ as ς when the unit before
     * it is a cased letter and the unit after it is not. Any other text goes to ICU: İ becomes i̇, and Σ is ς when a
     * cased letter comes before it and none after, case-ignorable characters passed over both ways.
     */
    fun lowercase(text: String): String {
        val icu = text.any { it == CAPITAL_I_WITH_DOT || it.isHighSurrogate() }
        val out = StringBuilder(text.length)
        var at = 0
        while (at < text.length) {
            val cp = if (icu) codePointAt(text, at) else text[at].code
            when {
                cp == CAPITAL_SIGMA.code -> out.append(if (isFinalSigma(text, at, icu)) FINAL_SIGMA else SMALL_SIGMA)
                cp == CAPITAL_I_WITH_DOT.code -> out.append("i\u0307")
                else -> appendCodePoint(out, cp + LOWERCASES.delta(cp))
            }
            at += if (icu) charCount(cp) else 1
        }
        return out.toString()
    }

    private fun isFinalSigma(text: String, at: Int, icu: Boolean): Boolean {
        if (!icu) {
            val next = text.getOrNull(at + 1)?.code ?: NONE
            return at > 0 && text[at - 1].code in SIMPLE_CASED && next !in SIMPLE_CASED
        }
        return casedBefore(text, at) && !casedAfter(text, at + 1)
    }

    private fun casedBefore(text: String, index: Int): Boolean {
        var at = index
        while (at > 0) {
            val cp = codePointBefore(text, at)
            at -= charCount(cp)
            if (cp !in ICU_CASE_IGNORABLE) return cp in ICU_CASED
        }
        return false
    }

    private fun casedAfter(text: String, index: Int): Boolean {
        var at = index
        while (at < text.length) {
            val cp = codePointAt(text, at)
            at += charCount(cp)
            if (cp !in ICU_CASE_IGNORABLE) return cp in ICU_CASED
        }
        return false
    }

    private fun appendCodePoint(out: StringBuilder, cp: Int) {
        if (cp < SUPPLEMENTARY_START) {
            out.append(cp.toChar())
        } else {
            val offset = cp - SUPPLEMENTARY_START
            out.append((Char.MIN_HIGH_SURROGATE.code + (offset shr SURROGATE_BITS)).toChar())
            out.append((Char.MIN_LOW_SURROGATE.code + (offset and LOW_BITS)).toChar())
        }
    }
}

private const val NONE = -1
private const val CAPITAL_SIGMA = '\u03A3'
private const val SMALL_SIGMA = '\u03C3'
private const val FINAL_SIGMA = '\u03C2'
private const val CAPITAL_I_WITH_DOT = '\u0130'
private const val LOW_BITS = 0x3FF
private const val SUPPLEMENTARY_START = 0x10000
private const val SURROGATE_BITS = 10
private const val HEX = 16

// The longest full case fold in MULTI_FOLD_DATA: ΐ folds to three code points.
private const val MAX_FOLD_LENGTH = 3

private val LETTERS by lazy { RangeTable(LETTER_DATA) }
private val DECIMAL_DIGITS by lazy { RangeTable(DECIMAL_DIGIT_DATA) }
private val OTHER_NUMBERS by lazy { RangeTable(OTHER_NUMBER_DATA) }
private val UPPERCASE_LETTERS by lazy { RangeTable(UPPERCASE_LETTER_DATA) }
private val LOWERCASE_LETTERS by lazy { RangeTable(LOWERCASE_LETTER_DATA) }
private val UPPERCASES by lazy { RangeTable(UPPERCASE_DATA) }
private val LOWERCASES by lazy { RangeTable(LOWERCASE_DATA) }
private val SIMPLE_CASED by lazy { RangeTable(SIMPLE_CASED_DATA) }
private val ICU_CASED by lazy { RangeTable(ICU_CASED_DATA) }
private val ICU_CASE_IGNORABLE by lazy { RangeTable(ICU_CASE_IGNORABLE_DATA) }
private val NO_SPACE_SCRIPTS by lazy { RangeTable(NO_SPACE_SCRIPT_DATA) }
private val WHITESPACE by lazy { RangeTable("9-d 1c-20 a0 1680 180e 2000-200a 2028-2029 202f 205f 3000") }
private val REGEX_WHITESPACE by lazy { RangeTable("9-d 20 85 a0 1680 2000-200a 2028-2029 202f 205f 3000") }
private val HAN_OR_KANA by lazy {
    RangeTable(
        "2e80-2e99 2e9b-2ef3 2f00-2fd5 3005 3007 3021-3029 3038-303b 3041-3096 309d-309f 30a1-30fa 30fd-30ff " +
            "31f0-31ff 32d0-32fe 3300-3357 3400-4dbf 4e00-9fff f900-fa6d fa70-fad9 ff66-ff6f ff71-ff9d",
    )
}
private val SENTENCE_BREAKS by lazy { RangeTable(SENTENCE_BREAK_DATA) }
private val WORD by lazy { RangeTable(WORD_DATA) }
private val BOUNDARY_WORD by lazy { RangeTable(BOUNDARY_WORD_DATA) }
private val BOUNDARY_PASSED_OVER by lazy { RangeTable(BOUNDARY_PASSED_OVER_DATA) }
private val SINGLE_FOLDS by lazy { RangeTable(SINGLE_FOLD_DATA) }
private val MULTI_FOLDS: Map<Int, IntArray> by lazy {
    MULTI_FOLD_DATA.split(' ').associate { entry ->
        entry.substringBefore(':').toInt(HEX) to entry.substringAfter(':').split('.').map { it.toInt(HEX) }.toIntArray()
    }
}

/**
 * Sorted, disjoint runs of code points, each `start[-end[/2]][:delta]` in hex with a signed decimal
 * delta: `/2` takes every other code point, and the delta is what [delta] adds to each.
 */
private class RangeTable(data: String) {
    private val starts: IntArray
    private val ends: IntArray
    private val strides: IntArray
    private val deltas: IntArray

    init {
        val entries = data.split(' ')
        starts = IntArray(entries.size)
        ends = IntArray(entries.size)
        strides = IntArray(entries.size) { 1 }
        deltas = IntArray(entries.size)
        entries.forEachIndexed { i, entry ->
            val span = entry.substringBefore(':')
            if (':' in entry) deltas[i] = entry.substringAfter(':').toInt()
            if (span.endsWith("/2")) strides[i] = 2
            val range = span.removeSuffix("/2")
            starts[i] = range.substringBefore('-').toInt(HEX)
            ends[i] = range.substringAfter('-').toInt(HEX)
        }
    }

    operator fun contains(cp: Int): Boolean = indexOf(cp) >= 0

    /** What this table adds to [cp]: its run's delta, or 0 outside every run. */
    fun delta(cp: Int): Int = indexOf(cp).let { if (it < 0) 0 else deltas[it] }

    private fun indexOf(cp: Int): Int {
        var low = 0
        var high = starts.size - 1
        while (low <= high) {
            val mid = (low + high) ushr 1
            when {
                cp < starts[mid] -> high = mid - 1
                cp > ends[mid] -> low = mid + 1
                else -> return if ((cp - starts[mid]) % strides[mid] == 0) mid else -1
            }
        }
        return -1
    }
}

private const val LETTER_DATA =
    "41-5a 61-7a aa b5 ba c0-d6 d8-f6 f8-2c1 2c6-2d1 2e0-2e4 2ec 2ee 370-374 376-377 37a-37d 37f 386 388-38a " +
    "38c 38e-3a1 3a3-3f5 3f7-481 48a-52f 531-556 559 560-588 5d0-5ea 5ef-5f2 620-64a 66e-66f 671-6d3 6d5 " +
    "6e5-6e6 6ee-6ef 6fa-6fc 6ff 710 712-72f 74d-7a5 7b1 7ca-7ea 7f4-7f5 7fa 800-815 81a 824 828 840-858 " +
    "860-86a 870-887 889-88e 8a0-8c9 904-939 93d 950 958-961 971-980 985-98c 98f-990 993-9a8 9aa-9b0 9b2 " +
    "9b6-9b9 9bd 9ce 9dc-9dd 9df-9e1 9f0-9f1 9fc a05-a0a a0f-a10 a13-a28 a2a-a30 a32-a33 a35-a36 a38-a39 " +
    "a59-a5c a5e a72-a74 a85-a8d a8f-a91 a93-aa8 aaa-ab0 ab2-ab3 ab5-ab9 abd ad0 ae0-ae1 af9 b05-b0c b0f-b10 " +
    "b13-b28 b2a-b30 b32-b33 b35-b39 b3d b5c-b5d b5f-b61 b71 b83 b85-b8a b8e-b90 b92-b95 b99-b9a b9c b9e-b9f " +
    "ba3-ba4 ba8-baa bae-bb9 bd0 c05-c0c c0e-c10 c12-c28 c2a-c39 c3d c58-c5a c5d c60-c61 c80 c85-c8c c8e-c90 " +
    "c92-ca8 caa-cb3 cb5-cb9 cbd cdd-cde ce0-ce1 cf1-cf2 d04-d0c d0e-d10 d12-d3a d3d d4e d54-d56 d5f-d61 " +
    "d7a-d7f d85-d96 d9a-db1 db3-dbb dbd dc0-dc6 e01-e30 e32-e33 e40-e46 e81-e82 e84 e86-e8a e8c-ea3 ea5 " +
    "ea7-eb0 eb2-eb3 ebd ec0-ec4 ec6 edc-edf f00 f40-f47 f49-f6c f88-f8c 1000-102a 103f 1050-1055 105a-105d " +
    "1061 1065-1066 106e-1070 1075-1081 108e 10a0-10c5 10c7 10cd 10d0-10fa 10fc-1248 124a-124d 1250-1256 1258 " +
    "125a-125d 1260-1288 128a-128d 1290-12b0 12b2-12b5 12b8-12be 12c0 12c2-12c5 12c8-12d6 12d8-1310 1312-1315 " +
    "1318-135a 1380-138f 13a0-13f5 13f8-13fd 1401-166c 166f-167f 1681-169a 16a0-16ea 16f1-16f8 1700-1711 " +
    "171f-1731 1740-1751 1760-176c 176e-1770 1780-17b3 17d7 17dc 1820-1878 1880-1884 1887-18a8 18aa 18b0-18f5 " +
    "1900-191e 1950-196d 1970-1974 1980-19ab 19b0-19c9 1a00-1a16 1a20-1a54 1aa7 1b05-1b33 1b45-1b4c 1b83-1ba0 " +
    "1bae-1baf 1bba-1be5 1c00-1c23 1c4d-1c4f 1c5a-1c7d 1c80-1c8a 1c90-1cba 1cbd-1cbf 1ce9-1cec 1cee-1cf3 " +
    "1cf5-1cf6 1cfa 1d00-1dbf 1e00-1f15 1f18-1f1d 1f20-1f45 1f48-1f4d 1f50-1f57 1f59 1f5b 1f5d 1f5f-1f7d " +
    "1f80-1fb4 1fb6-1fbc 1fbe 1fc2-1fc4 1fc6-1fcc 1fd0-1fd3 1fd6-1fdb 1fe0-1fec 1ff2-1ff4 1ff6-1ffc 2071 207f " +
    "2090-209c 2102 2107 210a-2113 2115 2119-211d 2124 2126 2128 212a-212d 212f-2139 213c-213f 2145-2149 214e " +
    "2183-2184 2c00-2ce4 2ceb-2cee 2cf2-2cf3 2d00-2d25 2d27 2d2d 2d30-2d67 2d6f 2d80-2d96 2da0-2da6 2da8-2dae " +
    "2db0-2db6 2db8-2dbe 2dc0-2dc6 2dc8-2dce 2dd0-2dd6 2dd8-2dde 2e2f 3005-3006 3031-3035 303b-303c 3041-3096 " +
    "309d-309f 30a1-30fa 30fc-30ff 3105-312f 3131-318e 31a0-31bf 31f0-31ff 3400-4dbf 4e00-a48c a4d0-a4fd " +
    "a500-a60c a610-a61f a62a-a62b a640-a66e a67f-a69d a6a0-a6e5 a717-a71f a722-a788 a78b-a7cd a7d0-a7d1 a7d3 " +
    "a7d5-a7dc a7f2-a801 a803-a805 a807-a80a a80c-a822 a840-a873 a882-a8b3 a8f2-a8f7 a8fb a8fd-a8fe a90a-a925 " +
    "a930-a946 a960-a97c a984-a9b2 a9cf a9e0-a9e4 a9e6-a9ef a9fa-a9fe aa00-aa28 aa40-aa42 aa44-aa4b aa60-aa76 " +
    "aa7a aa7e-aaaf aab1 aab5-aab6 aab9-aabd aac0 aac2 aadb-aadd aae0-aaea aaf2-aaf4 ab01-ab06 ab09-ab0e " +
    "ab11-ab16 ab20-ab26 ab28-ab2e ab30-ab5a ab5c-ab69 ab70-abe2 ac00-d7a3 d7b0-d7c6 d7cb-d7fb f900-fa6d " +
    "fa70-fad9 fb00-fb06 fb13-fb17 fb1d fb1f-fb28 fb2a-fb36 fb38-fb3c fb3e fb40-fb41 fb43-fb44 fb46-fbb1 " +
    "fbd3-fd3d fd50-fd8f fd92-fdc7 fdf0-fdfb fe70-fe74 fe76-fefc ff21-ff3a ff41-ff5a ff66-ffbe ffc2-ffc7 " +
    "ffca-ffcf ffd2-ffd7 ffda-ffdc 10000-1000b 1000d-10026 10028-1003a 1003c-1003d 1003f-1004d 10050-1005d " +
    "10080-100fa 10280-1029c 102a0-102d0 10300-1031f 1032d-10340 10342-10349 10350-10375 10380-1039d " +
    "103a0-103c3 103c8-103cf 10400-1049d 104b0-104d3 104d8-104fb 10500-10527 10530-10563 10570-1057a " +
    "1057c-1058a 1058c-10592 10594-10595 10597-105a1 105a3-105b1 105b3-105b9 105bb-105bc 105c0-105f3 " +
    "10600-10736 10740-10755 10760-10767 10780-10785 10787-107b0 107b2-107ba 10800-10805 10808 1080a-10835 " +
    "10837-10838 1083c 1083f-10855 10860-10876 10880-1089e 108e0-108f2 108f4-108f5 10900-10915 10920-10939 " +
    "10980-109b7 109be-109bf 10a00 10a10-10a13 10a15-10a17 10a19-10a35 10a60-10a7c 10a80-10a9c 10ac0-10ac7 " +
    "10ac9-10ae4 10b00-10b35 10b40-10b55 10b60-10b72 10b80-10b91 10c00-10c48 10c80-10cb2 10cc0-10cf2 " +
    "10d00-10d23 10d4a-10d65 10d6f-10d85 10e80-10ea9 10eb0-10eb1 10ec2-10ec4 10f00-10f1c 10f27 10f30-10f45 " +
    "10f70-10f81 10fb0-10fc4 10fe0-10ff6 11003-11037 11071-11072 11075 11083-110af 110d0-110e8 11103-11126 " +
    "11144 11147 11150-11172 11176 11183-111b2 111c1-111c4 111da 111dc 11200-11211 11213-1122b 1123f-11240 " +
    "11280-11286 11288 1128a-1128d 1128f-1129d 1129f-112a8 112b0-112de 11305-1130c 1130f-11310 11313-11328 " +
    "1132a-11330 11332-11333 11335-11339 1133d 11350 1135d-11361 11380-11389 1138b 1138e 11390-113b5 113b7 " +
    "113d1 113d3 11400-11434 11447-1144a 1145f-11461 11480-114af 114c4-114c5 114c7 11580-115ae 115d8-115db " +
    "11600-1162f 11644 11680-116aa 116b8 11700-1171a 11740-11746 11800-1182b 118a0-118df 118ff-11906 11909 " +
    "1190c-11913 11915-11916 11918-1192f 1193f 11941 119a0-119a7 119aa-119d0 119e1 119e3 11a00 11a0b-11a32 " +
    "11a3a 11a50 11a5c-11a89 11a9d 11ab0-11af8 11bc0-11be0 11c00-11c08 11c0a-11c2e 11c40 11c72-11c8f " +
    "11d00-11d06 11d08-11d09 11d0b-11d30 11d46 11d60-11d65 11d67-11d68 11d6a-11d89 11d98 11ee0-11ef2 11f02 " +
    "11f04-11f10 11f12-11f33 11fb0 12000-12399 12480-12543 12f90-12ff0 13000-1342f 13441-13446 13460-143fa " +
    "14400-14646 16100-1611d 16800-16a38 16a40-16a5e 16a70-16abe 16ad0-16aed 16b00-16b2f 16b40-16b43 " +
    "16b63-16b77 16b7d-16b8f 16d40-16d6c 16e40-16e7f 16f00-16f4a 16f50 16f93-16f9f 16fe0-16fe1 16fe3 " +
    "17000-187f7 18800-18cd5 18cff-18d08 1aff0-1aff3 1aff5-1affb 1affd-1affe 1b000-1b122 1b132 1b150-1b152 " +
    "1b155 1b164-1b167 1b170-1b2fb 1bc00-1bc6a 1bc70-1bc7c 1bc80-1bc88 1bc90-1bc99 1d400-1d454 1d456-1d49c " +
    "1d49e-1d49f 1d4a2 1d4a5-1d4a6 1d4a9-1d4ac 1d4ae-1d4b9 1d4bb 1d4bd-1d4c3 1d4c5-1d505 1d507-1d50a " +
    "1d50d-1d514 1d516-1d51c 1d51e-1d539 1d53b-1d53e 1d540-1d544 1d546 1d54a-1d550 1d552-1d6a5 1d6a8-1d6c0 " +
    "1d6c2-1d6da 1d6dc-1d6fa 1d6fc-1d714 1d716-1d734 1d736-1d74e 1d750-1d76e 1d770-1d788 1d78a-1d7a8 " +
    "1d7aa-1d7c2 1d7c4-1d7cb 1df00-1df1e 1df25-1df2a 1e030-1e06d 1e100-1e12c 1e137-1e13d 1e14e 1e290-1e2ad " +
    "1e2c0-1e2eb 1e4d0-1e4eb 1e5d0-1e5ed 1e5f0 1e7e0-1e7e6 1e7e8-1e7eb 1e7ed-1e7ee 1e7f0-1e7fe 1e800-1e8c4 " +
    "1e900-1e943 1e94b 1ee00-1ee03 1ee05-1ee1f 1ee21-1ee22 1ee24 1ee27 1ee29-1ee32 1ee34-1ee37 1ee39 1ee3b " +
    "1ee42 1ee47 1ee49 1ee4b 1ee4d-1ee4f 1ee51-1ee52 1ee54 1ee57 1ee59 1ee5b 1ee5d 1ee5f 1ee61-1ee62 1ee64 " +
    "1ee67-1ee6a 1ee6c-1ee72 1ee74-1ee77 1ee79-1ee7c 1ee7e 1ee80-1ee89 1ee8b-1ee9b 1eea1-1eea3 1eea5-1eea9 " +
    "1eeab-1eebb 20000-2a6df 2a700-2b739 2b740-2b81d 2b820-2cea1 2ceb0-2ebe0 2ebf0-2ee5d 2f800-2fa1d " +
    "30000-3134a 31350-323af"

private const val DECIMAL_DIGIT_DATA =
    "30-39 660-669 6f0-6f9 7c0-7c9 966-96f 9e6-9ef a66-a6f ae6-aef b66-b6f be6-bef c66-c6f ce6-cef d66-d6f " +
    "de6-def e50-e59 ed0-ed9 f20-f29 1040-1049 1090-1099 17e0-17e9 1810-1819 1946-194f 19d0-19d9 1a80-1a89 " +
    "1a90-1a99 1b50-1b59 1bb0-1bb9 1c40-1c49 1c50-1c59 a620-a629 a8d0-a8d9 a900-a909 a9d0-a9d9 a9f0-a9f9 " +
    "aa50-aa59 abf0-abf9 ff10-ff19 104a0-104a9 10d30-10d39 10d40-10d49 11066-1106f 110f0-110f9 11136-1113f " +
    "111d0-111d9 112f0-112f9 11450-11459 114d0-114d9 11650-11659 116c0-116c9 116d0-116e3 11730-11739 " +
    "118e0-118e9 11950-11959 11bf0-11bf9 11c50-11c59 11d50-11d59 11da0-11da9 11f50-11f59 16130-16139 " +
    "16a60-16a69 16ac0-16ac9 16b50-16b59 16d70-16d79 1ccf0-1ccf9 1d7ce-1d7ff 1e140-1e149 1e2f0-1e2f9 " +
    "1e4f0-1e4f9 1e5f1-1e5fa 1e950-1e959 1fbf0-1fbf9"

private const val OTHER_NUMBER_DATA =
    "b2-b3 b9 bc-be 9f4-9f9 b72-b77 bf0-bf2 c78-c7e d58-d5e d70-d78 f2a-f33 1369-137c 16ee-16f0 17f0-17f9 " +
    "19da 2070 2074-2079 2080-2089 2150-2182 2185-2189 2460-249b 24ea-24ff 2776-2793 2cfd 3007 3021-3029 " +
    "3038-303a 3192-3195 3220-3229 3248-324f 3251-325f 3280-3289 32b1-32bf a6e6-a6ef a830-a835 10107-10133 " +
    "10140-10178 1018a-1018b 102e1-102fb 10320-10323 10341 1034a 103d1-103d5 10858-1085f 10879-1087f " +
    "108a7-108af 108fb-108ff 10916-1091b 109bc-109bd 109c0-109cf 109d2-109ff 10a40-10a48 10a7d-10a7e " +
    "10a9d-10a9f 10aeb-10aef 10b58-10b5f 10b78-10b7f 10ba9-10baf 10cfa-10cff 10e60-10e7e 10f1d-10f26 " +
    "10f51-10f54 10fc5-10fcb 11052-11065 111e1-111f4 1173a-1173b 118ea-118f2 11c5a-11c6c 11fc0-11fd4 " +
    "12400-1246e 16b5b-16b61 16e80-16e96 1d2c0-1d2d3 1d2e0-1d2f3 1d360-1d378 1e8c7-1e8cf 1ec71-1ecab " +
    "1ecad-1ecaf 1ecb1-1ecb4 1ed01-1ed2d 1ed2f-1ed3d 1f100-1f10c"

// `\p{Lu}` and `\p{Ll}` matched one code point at a time by the regex engine on the API 36 emulator
// (`dalvikvm64`, 0..10FFFF, #2059), for the Dictionary's case-boundary split.
private const val UPPERCASE_LETTER_DATA =
    "41-5a c0-d6 d8-de 100-136/2 139-147/2 14a-176/2 178-179 17b-17d/2 181-182 184 186-187 189-18b 18e-191 " +
    "193-194 196-198 19c-19d 19f-1a0 1a2-1a4/2 1a6-1a7 1a9 1ac 1ae-1af 1b1-1b3 1b5 1b7-1b8 1bc 1c4 1c7 1ca " +
    "1cd-1db/2 1de-1ee/2 1f1 1f4 1f6-1f8 1fa-232/2 23a-23b 23d-23e 241 243-246 248-24e/2 370-372/2 376 37f " +
    "386 388-38a 38c 38e-38f 391-3a1 3a3-3ab 3cf 3d2-3d4 3d8-3ee/2 3f4 3f7 3f9-3fa 3fd-42f 460-480/2 " +
    "48a-4be/2 4c0-4c1 4c3-4cd/2 4d0-52e/2 531-556 10a0-10c5 10c7 10cd 13a0-13f5 1c89 1c90-1cba 1cbd-1cbf " +
    "1e00-1e94/2 1e9e-1efe/2 1f08-1f0f 1f18-1f1d 1f28-1f2f 1f38-1f3f 1f48-1f4d 1f59-1f5f/2 1f68-1f6f " +
    "1fb8-1fbb 1fc8-1fcb 1fd8-1fdb 1fe8-1fec 1ff8-1ffb 2102 2107 210b-210d 2110-2112 2115 2119-211d " +
    "2124-2128/2 212a-212d 2130-2133 213e-213f 2145 2183 2c00-2c2f 2c60 2c62-2c64 2c67-2c6b/2 2c6d-2c70 2c72 " +
    "2c75 2c7e-2c80 2c82-2ce2/2 2ceb-2ced/2 2cf2 a640-a66c/2 a680-a69a/2 a722-a72e/2 a732-a76e/2 a779-a77b/2 " +
    "a77d-a77e a780-a786/2 a78b-a78d/2 a790-a792/2 a796-a7a8/2 a7aa-a7ae a7b0-a7b4 a7b6-a7c2/2 a7c4-a7c7 " +
    "a7c9 a7cb-a7cc a7d0 a7d6-a7dc/2 a7f5 ff21-ff3a 10400-10427 104b0-104d3 10570-1057a 1057c-1058a " +
    "1058c-10592 10594-10595 10c80-10cb2 10d50-10d65 118a0-118bf 16e40-16e5f 1d400-1d419 1d434-1d44d " +
    "1d468-1d481 1d49c 1d49e-1d49f 1d4a2 1d4a5-1d4a6 1d4a9-1d4ac 1d4ae-1d4b5 1d4d0-1d4e9 1d504-1d505 " +
    "1d507-1d50a 1d50d-1d514 1d516-1d51c 1d538-1d539 1d53b-1d53e 1d540-1d544 1d546 1d54a-1d550 1d56c-1d585 " +
    "1d5a0-1d5b9 1d5d4-1d5ed 1d608-1d621 1d63c-1d655 1d670-1d689 1d6a8-1d6c0 1d6e2-1d6fa 1d71c-1d734 " +
    "1d756-1d76e 1d790-1d7a8 1d7ca 1e900-1e921"

private const val LOWERCASE_LETTER_DATA =
    "61-7a b5 df-f6 f8-ff 101-135/2 137-138 13a-146/2 148-149 14b-177/2 17a-17c/2 17e-180 183-185/2 188 " +
    "18c-18d 192 195 199-19b 19e 1a1-1a5/2 1a8 1aa-1ab 1ad 1b0 1b4-1b6/2 1b9-1ba 1bd-1bf 1c6 1c9 1cc-1da/2 " +
    "1dc-1dd 1df-1ed/2 1ef-1f0 1f3-1f5/2 1f9-231/2 233-239 23c 23f-240 242 247-24d/2 24f-293 295-2af " +
    "371-373/2 377 37b-37d 390 3ac-3ce 3d0-3d1 3d5-3d7 3d9-3ed/2 3ef-3f3 3f5 3f8 3fb-3fc 430-45f 461-481/2 " +
    "48b-4bf/2 4c2-4cc/2 4ce-4cf 4d1-52f/2 560-588 10d0-10fa 10fd-10ff 13f8-13fd 1c80-1c88 1c8a 1d00-1d2b " +
    "1d6b-1d77 1d79-1d9a 1e01-1e93/2 1e95-1e9d 1e9f-1efd/2 1eff-1f07 1f10-1f15 1f20-1f27 1f30-1f37 1f40-1f45 " +
    "1f50-1f57 1f60-1f67 1f70-1f7d 1f80-1f87 1f90-1f97 1fa0-1fa7 1fb0-1fb4 1fb6-1fb7 1fbe 1fc2-1fc4 " +
    "1fc6-1fc7 1fd0-1fd3 1fd6-1fd7 1fe0-1fe7 1ff2-1ff4 1ff6-1ff7 210a 210e-210f 2113 212f 2134 2139 " +
    "213c-213d 2146-2149 214e 2184 2c30-2c5f 2c61 2c65-2c66 2c68-2c6c/2 2c71 2c73-2c74 2c76-2c7b 2c81-2ce1/2 " +
    "2ce3-2ce4 2cec-2cee/2 2cf3 2d00-2d25 2d27 2d2d a641-a66d/2 a681-a69b/2 a723-a72d/2 a72f-a731 " +
    "a733-a76f/2 a771-a778 a77a-a77c/2 a77f-a787/2 a78c-a78e/2 a791 a793-a795 a797-a7a9/2 a7af a7b5-a7c3/2 " +
    "a7c8-a7ca/2 a7cd a7d1-a7db/2 a7f6 a7fa ab30-ab5a ab60-ab68 ab70-abbf fb00-fb06 fb13-fb17 ff41-ff5a " +
    "10428-1044f 104d8-104fb 10597-105a1 105a3-105b1 105b3-105b9 105bb-105bc 10cc0-10cf2 10d70-10d85 " +
    "118c0-118df 16e60-16e7f 1d41a-1d433 1d44e-1d454 1d456-1d467 1d482-1d49b 1d4b6-1d4b9 1d4bb 1d4bd-1d4c3 " +
    "1d4c5-1d4cf 1d4ea-1d503 1d51e-1d537 1d552-1d56b 1d586-1d59f 1d5ba-1d5d3 1d5ee-1d607 1d622-1d63b " +
    "1d656-1d66f 1d68a-1d6a5 1d6c2-1d6da 1d6dc-1d6e1 1d6fc-1d714 1d716-1d71b 1d736-1d74e 1d750-1d755 " +
    "1d770-1d788 1d78a-1d78f 1d7aa-1d7c2 1d7c4-1d7c9 1d7cb 1df00-1df09 1df0b-1df1e 1df25-1df2a 1e922-1e943"

private const val UPPERCASE_DATA =
    "61-7a:-32 b5:743 e0-f6:-32 f8-fe:-32 ff:121 101-12f/2:-1 131:-232 133-137/2:-1 13a-148/2:-1 14b-177/2:-1 " +
    "17a-17e/2:-1 17f:-300 180:195 183-185/2:-1 188:-1 18c:-1 192:-1 195:97 199:-1 19a:163 19b:42561 19e:130 " +
    "1a1-1a5/2:-1 1a8:-1 1ad:-1 1b0:-1 1b4-1b6/2:-1 1b9:-1 1bd:-1 1bf:56 1c5:-1 1c6:-2 1c8:-1 1c9:-2 1cb:-1 " +
    "1cc:-2 1ce-1dc/2:-1 1dd:-79 1df-1ef/2:-1 1f2:-1 1f3:-2 1f5:-1 1f9-21f/2:-1 223-233/2:-1 23c:-1 " +
    "23f-240:10815 242:-1 247-24f/2:-1 250:10783 251:10780 252:10782 253:-210 254:-206 256-257:-205 259:-202 " +
    "25b:-203 25c:42319 260:-205 261:42315 263:-207 264:42343 265:42280 266:42308 268:-209 269:-211 26a:42308 " +
    "26b:10743 26c:42305 26f:-211 271:10749 272:-213 275:-214 27d:10727 280:-218 282:42307 283:-218 287:42282 " +
    "288:-218 289:-69 28a-28b:-217 28c:-71 292:-219 29d:42261 29e:42258 345:84 371-373/2:-1 377:-1 " +
    "37b-37d:130 3ac:-38 3ad-3af:-37 3b1-3c1:-32 3c2:-31 3c3-3cb:-32 3cc:-64 3cd-3ce:-63 3d0:-62 3d1:-57 " +
    "3d5:-47 3d6:-54 3d7:-8 3d9-3ef/2:-1 3f0:-86 3f1:-80 3f2:7 3f3:-116 3f5:-96 3f8:-1 3fb:-1 430-44f:-32 " +
    "450-45f:-80 461-481/2:-1 48b-4bf/2:-1 4c2-4ce/2:-1 4cf:-15 4d1-52f/2:-1 561-586:-48 10d0-10fa:3008 " +
    "10fd-10ff:3008 13f8-13fd:-8 1c80:-6254 1c81:-6253 1c82:-6244 1c83-1c84:-6242 1c85:-6243 1c86:-6236 " +
    "1c87:-6181 1c88:35266 1c8a:-1 1d79:35332 1d7d:3814 1d8e:35384 1e01-1e95/2:-1 1e9b:-59 1ea1-1eff/2:-1 " +
    "1f00-1f07:8 1f10-1f15:8 1f20-1f27:8 1f30-1f37:8 1f40-1f45:8 1f51-1f57/2:8 1f60-1f67:8 1f70-1f71:74 " +
    "1f72-1f75:86 1f76-1f77:100 1f78-1f79:128 1f7a-1f7b:112 1f7c-1f7d:126 1f80-1f87:8 1f90-1f97:8 1fa0-1fa7:8 " +
    "1fb0-1fb1:8 1fb3:9 1fbe:-7205 1fc3:9 1fd0-1fd1:8 1fe0-1fe1:8 1fe5:7 1ff3:9 214e:-28 2170-217f:-16 " +
    "2184:-1 24d0-24e9:-26 2c30-2c5f:-48 2c61:-1 2c65:-10795 2c66:-10792 2c68-2c6c/2:-1 2c73:-1 2c76:-1 " +
    "2c81-2ce3/2:-1 2cec-2cee/2:-1 2cf3:-1 2d00-2d25:-7264 2d27:-7264 2d2d:-7264 a641-a66d/2:-1 " +
    "a681-a69b/2:-1 a723-a72f/2:-1 a733-a76f/2:-1 a77a-a77c/2:-1 a77f-a787/2:-1 a78c:-1 a791-a793/2:-1 " +
    "a794:48 a797-a7a9/2:-1 a7b5-a7c3/2:-1 a7c8-a7ca/2:-1 a7cd:-1 a7d1:-1 a7d7-a7db/2:-1 a7f6:-1 ab53:-928 " +
    "ab70-abbf:-38864 ff41-ff5a:-32 10428-1044f:-40 104d8-104fb:-40 10597-105a1:-39 105a3-105b1:-39 " +
    "105b3-105b9:-39 105bb-105bc:-39 10cc0-10cf2:-64 10d70-10d85:-32 118c0-118df:-32 16e60-16e7f:-32 " +
    "1e922-1e943:-34"

private const val NO_SPACE_SCRIPT_DATA =
    "e01-e3a e40-e5b e81-e82 e84 e86-e8a e8c-ea3 ea5 ea7-ebd ec0-ec4 ec6 ec8-ece ed0-ed9 edc-edf 1000-109f " +
    "1100-11ff 1780-17dd 17e0-17e9 17f0-17f9 19e0-19ff 2e80-2e99 2e9b-2ef3 2f00-2fd5 3005 3007 3021-3029 " +
    "302e-302f 3038-303b 3041-3096 309d-309f 30a1-30fa 30fd-30ff 3131-318e 31f0-321e 3260-327e 32d0-32fe " +
    "3300-3357 3400-4dbf 4e00-9fff a960-a97c a9e0-a9fe aa60-aa7f ac00-d7a3 d7b0-d7c6 d7cb-d7fb f900-fa6d " +
    "fa70-fad9 ff66-ff6f ff71-ff9d ffa0-ffbe ffc2-ffc7 ffca-ffcf ffd2-ffd7 ffda-ffdc 116d0-116e3 16fe2-16fe3 " +
    "16ff0-16ff1 1aff0-1aff3 1aff5-1affb 1affd-1affe 1b000-1b122 1b132 1b150-1b152 1b155 1b164-1b167 1f200 " +
    "20000-2a6df 2a700-2b739 2b740-2b81d 2b820-2cea1 2ceb0-2ebe0 2ebf0-2ee5d 2f800-2fa1d 30000-3134a " +
    "31350-323af"

private const val WORD_DATA =
    "30-39 41-5a 5f 61-7a aa b5 ba c0-d6 d8-f6 f8-2c1 2c6-2d1 2e0-2e4 2ec 2ee 300-374 376-377 37a-37d 37f " +
    "386 388-38a 38c 38e-3a1 3a3-3f5 3f7-481 483-52f 531-556 559 560-588 591-5bd 5bf 5c1-5c2 5c4-5c5 5c7 " +
    "5d0-5ea 5ef-5f2 610-61a 620-669 66e-6d3 6d5-6dc 6df-6e8 6ea-6fc 6ff 710-74a 74d-7b1 7c0-7f5 7fa 7fd " +
    "800-82d 840-85b 860-86a 870-887 889-88e 897-8e1 8e3-963 966-96f 971-983 985-98c 98f-990 993-9a8 9aa-9b0 " +
    "9b2 9b6-9b9 9bc-9c4 9c7-9c8 9cb-9ce 9d7 9dc-9dd 9df-9e3 9e6-9f1 9fc 9fe a01-a03 a05-a0a a0f-a10 a13-a28 " +
    "a2a-a30 a32-a33 a35-a36 a38-a39 a3c a3e-a42 a47-a48 a4b-a4d a51 a59-a5c a5e a66-a75 a81-a83 a85-a8d " +
    "a8f-a91 a93-aa8 aaa-ab0 ab2-ab3 ab5-ab9 abc-ac5 ac7-ac9 acb-acd ad0 ae0-ae3 ae6-aef af9-aff b01-b03 " +
    "b05-b0c b0f-b10 b13-b28 b2a-b30 b32-b33 b35-b39 b3c-b44 b47-b48 b4b-b4d b55-b57 b5c-b5d b5f-b63 b66-b6f " +
    "b71 b82-b83 b85-b8a b8e-b90 b92-b95 b99-b9a b9c b9e-b9f ba3-ba4 ba8-baa bae-bb9 bbe-bc2 bc6-bc8 bca-bcd " +
    "bd0 bd7 be6-bef c00-c0c c0e-c10 c12-c28 c2a-c39 c3c-c44 c46-c48 c4a-c4d c55-c56 c58-c5a c5d c60-c63 " +
    "c66-c6f c80-c83 c85-c8c c8e-c90 c92-ca8 caa-cb3 cb5-cb9 cbc-cc4 cc6-cc8 cca-ccd cd5-cd6 cdd-cde ce0-ce3 " +
    "ce6-cef cf1-cf3 d00-d0c d0e-d10 d12-d44 d46-d48 d4a-d4e d54-d57 d5f-d63 d66-d6f d7a-d7f d81-d83 d85-d96 " +
    "d9a-db1 db3-dbb dbd dc0-dc6 dca dcf-dd4 dd6 dd8-ddf de6-def df2-df3 e01-e3a e40-e4e e50-e59 e81-e82 e84 " +
    "e86-e8a e8c-ea3 ea5 ea7-ebd ec0-ec4 ec6 ec8-ece ed0-ed9 edc-edf f00 f18-f19 f20-f29 f35 f37 f39 f3e-f47 " +
    "f49-f6c f71-f84 f86-f97 f99-fbc fc6 1000-1049 1050-109d 10a0-10c5 10c7 10cd 10d0-10fa 10fc-1248 " +
    "124a-124d 1250-1256 1258 125a-125d 1260-1288 128a-128d 1290-12b0 12b2-12b5 12b8-12be 12c0 12c2-12c5 " +
    "12c8-12d6 12d8-1310 1312-1315 1318-135a 135d-135f 1380-138f 13a0-13f5 13f8-13fd 1401-166c 166f-167f " +
    "1681-169a 16a0-16ea 16ee-16f8 1700-1715 171f-1734 1740-1753 1760-176c 176e-1770 1772-1773 1780-17d3 " +
    "17d7 17dc-17dd 17e0-17e9 180b-180d 180f-1819 1820-1878 1880-18aa 18b0-18f5 1900-191e 1920-192b " +
    "1930-193b 1946-196d 1970-1974 1980-19ab 19b0-19c9 19d0-19d9 1a00-1a1b 1a20-1a5e 1a60-1a7c 1a7f-1a89 " +
    "1a90-1a99 1aa7 1ab0-1ace 1b00-1b4c 1b50-1b59 1b6b-1b73 1b80-1bf3 1c00-1c37 1c40-1c49 1c4d-1c7d " +
    "1c80-1c8a 1c90-1cba 1cbd-1cbf 1cd0-1cd2 1cd4-1cfa 1d00-1f15 1f18-1f1d 1f20-1f45 1f48-1f4d 1f50-1f57 " +
    "1f59 1f5b 1f5d 1f5f-1f7d 1f80-1fb4 1fb6-1fbc 1fbe 1fc2-1fc4 1fc6-1fcc 1fd0-1fd3 1fd6-1fdb 1fe0-1fec " +
    "1ff2-1ff4 1ff6-1ffc 200c-200d 203f-2040 2054 2071 207f 2090-209c 20d0-20f0 2102 2107 210a-2113 2115 " +
    "2119-211d 2124 2126 2128 212a-212d 212f-2139 213c-213f 2145-2149 214e 2160-2188 24b6-24e9 2c00-2ce4 " +
    "2ceb-2cf3 2d00-2d25 2d27 2d2d 2d30-2d67 2d6f 2d7f-2d96 2da0-2da6 2da8-2dae 2db0-2db6 2db8-2dbe " +
    "2dc0-2dc6 2dc8-2dce 2dd0-2dd6 2dd8-2dde 2de0-2dff 2e2f 3005-3007 3021-302f 3031-3035 3038-303c " +
    "3041-3096 3099-309a 309d-309f 30a1-30fa 30fc-30ff 3105-312f 3131-318e 31a0-31bf 31f0-31ff 3400-4dbf " +
    "4e00-a48c a4d0-a4fd a500-a60c a610-a62b a640-a672 a674-a67d a67f-a6f1 a717-a71f a722-a788 a78b-a7cd " +
    "a7d0-a7d1 a7d3 a7d5-a7dc a7f2-a827 a82c a840-a873 a880-a8c5 a8d0-a8d9 a8e0-a8f7 a8fb a8fd-a92d " +
    "a930-a953 a960-a97c a980-a9c0 a9cf-a9d9 a9e0-a9fe aa00-aa36 aa40-aa4d aa50-aa59 aa60-aa76 aa7a-aac2 " +
    "aadb-aadd aae0-aaef aaf2-aaf6 ab01-ab06 ab09-ab0e ab11-ab16 ab20-ab26 ab28-ab2e ab30-ab5a ab5c-ab69 " +
    "ab70-abea abec-abed abf0-abf9 ac00-d7a3 d7b0-d7c6 d7cb-d7fb f900-fa6d fa70-fad9 fb00-fb06 fb13-fb17 " +
    "fb1d-fb28 fb2a-fb36 fb38-fb3c fb3e fb40-fb41 fb43-fb44 fb46-fbb1 fbd3-fd3d fd50-fd8f fd92-fdc7 " +
    "fdf0-fdfb fe00-fe0f fe20-fe2f fe33-fe34 fe4d-fe4f fe70-fe74 fe76-fefc ff10-ff19 ff21-ff3a ff3f " +
    "ff41-ff5a ff66-ffbe ffc2-ffc7 ffca-ffcf ffd2-ffd7 ffda-ffdc 10000-1000b 1000d-10026 10028-1003a " +
    "1003c-1003d 1003f-1004d 10050-1005d 10080-100fa 10140-10174 101fd 10280-1029c 102a0-102d0 102e0 " +
    "10300-1031f 1032d-1034a 10350-1037a 10380-1039d 103a0-103c3 103c8-103cf 103d1-103d5 10400-1049d " +
    "104a0-104a9 104b0-104d3 104d8-104fb 10500-10527 10530-10563 10570-1057a 1057c-1058a 1058c-10592 " +
    "10594-10595 10597-105a1 105a3-105b1 105b3-105b9 105bb-105bc 105c0-105f3 10600-10736 10740-10755 " +
    "10760-10767 10780-10785 10787-107b0 107b2-107ba 10800-10805 10808 1080a-10835 10837-10838 1083c " +
    "1083f-10855 10860-10876 10880-1089e 108e0-108f2 108f4-108f5 10900-10915 10920-10939 10980-109b7 " +
    "109be-109bf 10a00-10a03 10a05-10a06 10a0c-10a13 10a15-10a17 10a19-10a35 10a38-10a3a 10a3f 10a60-10a7c " +
    "10a80-10a9c 10ac0-10ac7 10ac9-10ae6 10b00-10b35 10b40-10b55 10b60-10b72 10b80-10b91 10c00-10c48 " +
    "10c80-10cb2 10cc0-10cf2 10d00-10d27 10d30-10d39 10d40-10d65 10d69-10d6d 10d6f-10d85 10e80-10ea9 " +
    "10eab-10eac 10eb0-10eb1 10ec2-10ec4 10efc-10f1c 10f27 10f30-10f50 10f70-10f85 10fb0-10fc4 10fe0-10ff6 " +
    "11000-11046 11066-11075 1107f-110ba 110c2 110d0-110e8 110f0-110f9 11100-11134 11136-1113f 11144-11147 " +
    "11150-11173 11176 11180-111c4 111c9-111cc 111ce-111da 111dc 11200-11211 11213-11237 1123e-11241 " +
    "11280-11286 11288 1128a-1128d 1128f-1129d 1129f-112a8 112b0-112ea 112f0-112f9 11300-11303 11305-1130c " +
    "1130f-11310 11313-11328 1132a-11330 11332-11333 11335-11339 1133b-11344 11347-11348 1134b-1134d 11350 " +
    "11357 1135d-11363 11366-1136c 11370-11374 11380-11389 1138b 1138e 11390-113b5 113b7-113c0 113c2 113c5 " +
    "113c7-113ca 113cc-113d3 113e1-113e2 11400-1144a 11450-11459 1145e-11461 11480-114c5 114c7 114d0-114d9 " +
    "11580-115b5 115b8-115c0 115d8-115dd 11600-11640 11644 11650-11659 11680-116b8 116c0-116c9 116d0-116e3 " +
    "11700-1171a 1171d-1172b 11730-11739 11740-11746 11800-1183a 118a0-118e9 118ff-11906 11909 1190c-11913 " +
    "11915-11916 11918-11935 11937-11938 1193b-11943 11950-11959 119a0-119a7 119aa-119d7 119da-119e1 " +
    "119e3-119e4 11a00-11a3e 11a47 11a50-11a99 11a9d 11ab0-11af8 11bc0-11be0 11bf0-11bf9 11c00-11c08 " +
    "11c0a-11c36 11c38-11c40 11c50-11c59 11c72-11c8f 11c92-11ca7 11ca9-11cb6 11d00-11d06 11d08-11d09 " +
    "11d0b-11d36 11d3a 11d3c-11d3d 11d3f-11d47 11d50-11d59 11d60-11d65 11d67-11d68 11d6a-11d8e 11d90-11d91 " +
    "11d93-11d98 11da0-11da9 11ee0-11ef6 11f00-11f10 11f12-11f3a 11f3e-11f42 11f50-11f5a 11fb0 12000-12399 " +
    "12400-1246e 12480-12543 12f90-12ff0 13000-1342f 13440-13455 13460-143fa 14400-14646 16100-16139 " +
    "16800-16a38 16a40-16a5e 16a60-16a69 16a70-16abe 16ac0-16ac9 16ad0-16aed 16af0-16af4 16b00-16b36 " +
    "16b40-16b43 16b50-16b59 16b63-16b77 16b7d-16b8f 16d40-16d6c 16d70-16d79 16e40-16e7f 16f00-16f4a " +
    "16f4f-16f87 16f8f-16f9f 16fe0-16fe1 16fe3-16fe4 16ff0-16ff1 17000-187f7 18800-18cd5 18cff-18d08 " +
    "1aff0-1aff3 1aff5-1affb 1affd-1affe 1b000-1b122 1b132 1b150-1b152 1b155 1b164-1b167 1b170-1b2fb " +
    "1bc00-1bc6a 1bc70-1bc7c 1bc80-1bc88 1bc90-1bc99 1bc9d-1bc9e 1ccf0-1ccf9 1cf00-1cf2d 1cf30-1cf46 " +
    "1d165-1d169 1d16d-1d172 1d17b-1d182 1d185-1d18b 1d1aa-1d1ad 1d242-1d244 1d400-1d454 1d456-1d49c " +
    "1d49e-1d49f 1d4a2 1d4a5-1d4a6 1d4a9-1d4ac 1d4ae-1d4b9 1d4bb 1d4bd-1d4c3 1d4c5-1d505 1d507-1d50a " +
    "1d50d-1d514 1d516-1d51c 1d51e-1d539 1d53b-1d53e 1d540-1d544 1d546 1d54a-1d550 1d552-1d6a5 1d6a8-1d6c0 " +
    "1d6c2-1d6da 1d6dc-1d6fa 1d6fc-1d714 1d716-1d734 1d736-1d74e 1d750-1d76e 1d770-1d788 1d78a-1d7a8 " +
    "1d7aa-1d7c2 1d7c4-1d7cb 1d7ce-1d7ff 1da00-1da36 1da3b-1da6c 1da75 1da84 1da9b-1da9f 1daa1-1daaf " +
    "1df00-1df1e 1df25-1df2a 1e000-1e006 1e008-1e018 1e01b-1e021 1e023-1e024 1e026-1e02a 1e030-1e06d 1e08f " +
    "1e100-1e12c 1e130-1e13d 1e140-1e149 1e14e 1e290-1e2ae 1e2c0-1e2f9 1e4d0-1e4f9 1e5d0-1e5fa 1e7e0-1e7e6 " +
    "1e7e8-1e7eb 1e7ed-1e7ee 1e7f0-1e7fe 1e800-1e8c4 1e8d0-1e8d6 1e900-1e94b 1e950-1e959 1ee00-1ee03 " +
    "1ee05-1ee1f 1ee21-1ee22 1ee24 1ee27 1ee29-1ee32 1ee34-1ee37 1ee39 1ee3b 1ee42 1ee47 1ee49 1ee4b " +
    "1ee4d-1ee4f 1ee51-1ee52 1ee54 1ee57 1ee59 1ee5b 1ee5d 1ee5f 1ee61-1ee62 1ee64 1ee67-1ee6a 1ee6c-1ee72 " +
    "1ee74-1ee77 1ee79-1ee7c 1ee7e 1ee80-1ee89 1ee8b-1ee9b 1eea1-1eea3 1eea5-1eea9 1eeab-1eebb 1f130-1f149 " +
    "1f150-1f169 1f170-1f189 1fbf0-1fbf9 20000-2a6df 2a700-2b739 2b740-2b81d 2b820-2cea1 2ceb0-2ebe0 " +
    "2ebf0-2ee5d 2f800-2fa1d 30000-3134a 31350-323af e0100-e01ef"

private const val BOUNDARY_WORD_DATA =
    "30-39 41-5a 5f 61-7a aa b5 ba c0-d6 d8-f6 f8-2c1 2c6-2d1 2e0-2e4 2ec 2ee 370-374 376-377 37a-37d 37f 386 " +
    "388-38a 38c 38e-3a1 3a3-3f5 3f7-481 48a-52f 531-556 559 560-588 5d0-5ea 5ef-5f2 620-64a 660-669 66e-66f " +
    "671-6d3 6d5 6e5-6e6 6ee-6fc 6ff 710 712-72f 74d-7a5 7b1 7c0-7ea 7f4-7f5 7fa 800-815 81a 824 828 840-858 " +
    "860-86a 870-887 889-88e 8a0-8c9 903-939 93b 93d-940 949-94c 94e-950 958-961 966-96f 971-980 982-983 " +
    "985-98c 98f-990 993-9a8 9aa-9b0 9b2 9b6-9b9 9bd 9bf-9c0 9c7-9c8 9cb-9cc 9ce 9dc-9dd 9df-9e1 9e6-9f1 9fc " +
    "a03 a05-a0a a0f-a10 a13-a28 a2a-a30 a32-a33 a35-a36 a38-a39 a3e-a40 a59-a5c a5e a66-a6f a72-a74 a83 " +
    "a85-a8d a8f-a91 a93-aa8 aaa-ab0 ab2-ab3 ab5-ab9 abd-ac0 ac9 acb-acc ad0 ae0-ae1 ae6-aef af9 b02-b03 " +
    "b05-b0c b0f-b10 b13-b28 b2a-b30 b32-b33 b35-b39 b3d b40 b47-b48 b4b-b4c b5c-b5d b5f-b61 b66-b6f b71 b83 " +
    "b85-b8a b8e-b90 b92-b95 b99-b9a b9c b9e-b9f ba3-ba4 ba8-baa bae-bb9 bbf bc1-bc2 bc6-bc8 bca-bcc bd0 " +
    "be6-bef c01-c03 c05-c0c c0e-c10 c12-c28 c2a-c39 c3d c41-c44 c58-c5a c5d c60-c61 c66-c6f c80 c82-c83 " +
    "c85-c8c c8e-c90 c92-ca8 caa-cb3 cb5-cb9 cbd-cbe cc1 cc3-cc4 cdd-cde ce0-ce1 ce6-cef cf1-cf3 d02-d0c " +
    "d0e-d10 d12-d3a d3d d3f-d40 d46-d48 d4a-d4c d4e d54-d56 d5f-d61 d66-d6f d7a-d7f d82-d83 d85-d96 d9a-db1 " +
    "db3-dbb dbd dc0-dc6 dd0-dd1 dd8-dde de6-def df2-df3 e01-e30 e32-e33 e40-e46 e50-e59 e81-e82 e84 e86-e8a " +
    "e8c-ea3 ea5 ea7-eb0 eb2-eb3 ebd ec0-ec4 ec6 ed0-ed9 edc-edf f00 f20-f29 f3e-f47 f49-f6c f7f f88-f8c " +
    "1000-102c 1031 1038 103b-103c 103f-1049 1050-1057 105a-105d 1061-1070 1075-1081 1083-1084 1087-108c " +
    "108e-109c 10a0-10c5 10c7 10cd 10d0-10fa 10fc-1248 124a-124d 1250-1256 1258 125a-125d 1260-1288 128a-128d " +
    "1290-12b0 12b2-12b5 12b8-12be 12c0 12c2-12c5 12c8-12d6 12d8-1310 1312-1315 1318-135a 1380-138f 13a0-13f5 " +
    "13f8-13fd 1401-166c 166f-167f 1681-169a 16a0-16ea 16ee-16f8 1700-1711 171f-1731 1740-1751 1760-176c " +
    "176e-1770 1780-17b3 17b6 17be-17c5 17c7-17c8 17d7 17dc 17e0-17e9 1810-1819 1820-1878 1880-1884 1887-18a8 " +
    "18aa 18b0-18f5 1900-191e 1923-1926 1929-192b 1930-1931 1933-1938 1946-196d 1970-1974 1980-19ab 19b0-19c9 " +
    "19d0-19d9 1a00-1a16 1a19-1a1a 1a20-1a55 1a57 1a61 1a63-1a64 1a6d-1a72 1a80-1a89 1a90-1a99 1aa7 1b04-1b33 " +
    "1b3e-1b41 1b45-1b4c 1b50-1b59 1b82-1ba1 1ba6-1ba7 1bae-1be5 1be7 1bea-1bec 1bee 1c00-1c2b 1c34-1c35 " +
    "1c40-1c49 1c4d-1c7d 1c80-1c8a 1c90-1cba 1cbd-1cbf 1ce1 1ce9-1cec 1cee-1cf3 1cf5-1cf7 1cfa 1d00-1dbf " +
    "1e00-1f15 1f18-1f1d 1f20-1f45 1f48-1f4d 1f50-1f57 1f59 1f5b 1f5d 1f5f-1f7d 1f80-1fb4 1fb6-1fbc 1fbe " +
    "1fc2-1fc4 1fc6-1fcc 1fd0-1fd3 1fd6-1fdb 1fe0-1fec 1ff2-1ff4 1ff6-1ffc 203f-2040 2054 2071 207f 2090-209c " +
    "2102 2107 210a-2113 2115 2119-211d 2124 2126 2128 212a-212d 212f-2139 213c-213f 2145-2149 214e 2160-2188 " +
    "24b6-24e9 2c00-2ce4 2ceb-2cee 2cf2-2cf3 2d00-2d25 2d27 2d2d 2d30-2d67 2d6f 2d80-2d96 2da0-2da6 2da8-2dae " +
    "2db0-2db6 2db8-2dbe 2dc0-2dc6 2dc8-2dce 2dd0-2dd6 2dd8-2dde 2e2f 3005-3007 3021-3029 3031-3035 3038-303c " +
    "3041-3096 309d-309f 30a1-30fa 30fc-30ff 3105-312f 3131-318e 31a0-31bf 31f0-31ff 3400-4dbf 4e00-a48c " +
    "a4d0-a4fd a500-a60c a610-a62b a640-a66e a67f-a69d a6a0-a6ef a717-a71f a722-a788 a78b-a7cd a7d0-a7d1 a7d3 " +
    "a7d5-a7dc a7f2-a801 a803-a805 a807-a80a a80c-a824 a827 a840-a873 a880-a8c3 a8d0-a8d9 a8f2-a8f7 a8fb " +
    "a8fd-a8fe a900-a925 a930-a946 a952 a960-a97c a983-a9b2 a9b4-a9b5 a9ba-a9bb a9be-a9bf a9cf-a9d9 a9e0-a9e4 " +
    "a9e6-a9fe aa00-aa28 aa2f-aa30 aa33-aa34 aa40-aa42 aa44-aa4b aa4d aa50-aa59 aa60-aa76 aa7a-aa7b aa7d-aaaf " +
    "aab1 aab5-aab6 aab9-aabd aac0 aac2 aadb-aadd aae0-aaeb aaee-aaef aaf2-aaf5 ab01-ab06 ab09-ab0e ab11-ab16 " +
    "ab20-ab26 ab28-ab2e ab30-ab5a ab5c-ab69 ab70-abe4 abe6-abe7 abe9-abea abec abf0-abf9 ac00-d7a3 d7b0-d7c6 " +
    "d7cb-d7fb f900-fa6d fa70-fad9 fb00-fb06 fb13-fb17 fb1d fb1f-fb28 fb2a-fb36 fb38-fb3c fb3e fb40-fb41 " +
    "fb43-fb44 fb46-fbb1 fbd3-fd3d fd50-fd8f fd92-fdc7 fdf0-fdfb fe33-fe34 fe4d-fe4f fe70-fe74 fe76-fefc " +
    "ff10-ff19 ff21-ff3a ff3f ff41-ff5a ff66-ff9d ffa0-ffbe ffc2-ffc7 ffca-ffcf ffd2-ffd7 ffda-ffdc " +
    "10000-1000b 1000d-10026 10028-1003a 1003c-1003d 1003f-1004d 10050-1005d 10080-100fa 10140-10174 " +
    "10280-1029c 102a0-102d0 10300-1031f 1032d-1034a 10350-10375 10380-1039d 103a0-103c3 103c8-103cf " +
    "103d1-103d5 10400-1049d 104a0-104a9 104b0-104d3 104d8-104fb 10500-10527 10530-10563 10570-1057a " +
    "1057c-1058a 1058c-10592 10594-10595 10597-105a1 105a3-105b1 105b3-105b9 105bb-105bc 105c0-105f3 " +
    "10600-10736 10740-10755 10760-10767 10780-10785 10787-107b0 107b2-107ba 10800-10805 10808 1080a-10835 " +
    "10837-10838 1083c 1083f-10855 10860-10876 10880-1089e 108e0-108f2 108f4-108f5 10900-10915 10920-10939 " +
    "10980-109b7 109be-109bf 10a00 10a10-10a13 10a15-10a17 10a19-10a35 10a60-10a7c 10a80-10a9c 10ac0-10ac7 " +
    "10ac9-10ae4 10b00-10b35 10b40-10b55 10b60-10b72 10b80-10b91 10c00-10c48 10c80-10cb2 10cc0-10cf2 " +
    "10d00-10d23 10d30-10d39 10d40-10d65 10d6f-10d85 10e80-10ea9 10eb0-10eb1 10ec2-10ec4 10f00-10f1c 10f27 " +
    "10f30-10f45 10f70-10f81 10fb0-10fc4 10fe0-10ff6 11000 11002-11037 11066-1106f 11071-11072 11075 " +
    "11082-110b2 110b7-110b8 110d0-110e8 110f0-110f9 11103-11126 1112c 11136-1113f 11144-11147 11150-11172 " +
    "11176 11182-111b5 111bf 111c1-111c4 111ce 111d0-111da 111dc 11200-11211 11213-1122e 11232-11233 " +
    "1123f-11240 11280-11286 11288 1128a-1128d 1128f-1129d 1129f-112a8 112b0-112de 112e0-112e2 112f0-112f9 " +
    "11302-11303 11305-1130c 1130f-11310 11313-11328 1132a-11330 11332-11333 11335-11339 1133d 1133f " +
    "11341-11344 11347-11348 1134b-1134c 11350 1135d-11363 11380-11389 1138b 1138e 11390-113b5 113b7 " +
    "113b9-113ba 113ca 113cc-113cd 113d1 113d3 11400-11437 11440-11441 11445 11447-1144a 11450-11459 " +
    "1145f-11461 11480-114af 114b1-114b2 114b9 114bb-114bc 114be 114c1 114c4-114c5 114c7 114d0-114d9 " +
    "11580-115ae 115b0-115b1 115b8-115bb 115be 115d8-115db 11600-11632 1163b-1163c 1163e 11644 11650-11659 " +
    "11680-116aa 116ac 116ae-116af 116b8 116c0-116c9 116d0-116e3 11700-1171a 1171e 11720-11721 11726 " +
    "11730-11739 11740-11746 11800-1182e 11838 118a0-118e9 118ff-11906 11909 1190c-11913 11915-11916 " +
    "11918-1192f 11931-11935 11937-11938 1193f-11942 11950-11959 119a0-119a7 119aa-119d3 119dc-119df 119e1 " +
    "119e3-119e4 11a00 11a0b-11a32 11a39-11a3a 11a50 11a57-11a58 11a5c-11a89 11a97 11a9d 11ab0-11af8 " +
    "11bc0-11be0 11bf0-11bf9 11c00-11c08 11c0a-11c2f 11c3e 11c40 11c50-11c59 11c72-11c8f 11ca9 11cb1 11cb4 " +
    "11d00-11d06 11d08-11d09 11d0b-11d30 11d46 11d50-11d59 11d60-11d65 11d67-11d68 11d6a-11d8e 11d93-11d94 " +
    "11d96 11d98 11da0-11da9 11ee0-11ef2 11ef5-11ef6 11f02-11f10 11f12-11f35 11f3e-11f3f 11f50-11f59 11fb0 " +
    "12000-12399 12400-1246e 12480-12543 12f90-12ff0 13000-1342f 13441-13446 13460-143fa 14400-14646 " +
    "16100-1611d 1612a-1612c 16130-16139 16800-16a38 16a40-16a5e 16a60-16a69 16a70-16abe 16ac0-16ac9 " +
    "16ad0-16aed 16b00-16b2f 16b40-16b43 16b50-16b59 16b63-16b77 16b7d-16b8f 16d40-16d6c 16d70-16d79 " +
    "16e40-16e7f 16f00-16f4a 16f50-16f87 16f93-16f9f 16fe0-16fe1 16fe3 17000-187f7 18800-18cd5 18cff-18d08 " +
    "1aff0-1aff3 1aff5-1affb 1affd-1affe 1b000-1b122 1b132 1b150-1b152 1b155 1b164-1b167 1b170-1b2fb " +
    "1bc00-1bc6a 1bc70-1bc7c 1bc80-1bc88 1bc90-1bc99 1ccf0-1ccf9 1d400-1d454 1d456-1d49c 1d49e-1d49f 1d4a2 " +
    "1d4a5-1d4a6 1d4a9-1d4ac 1d4ae-1d4b9 1d4bb 1d4bd-1d4c3 1d4c5-1d505 1d507-1d50a 1d50d-1d514 1d516-1d51c " +
    "1d51e-1d539 1d53b-1d53e 1d540-1d544 1d546 1d54a-1d550 1d552-1d6a5 1d6a8-1d6c0 1d6c2-1d6da 1d6dc-1d6fa " +
    "1d6fc-1d714 1d716-1d734 1d736-1d74e 1d750-1d76e 1d770-1d788 1d78a-1d7a8 1d7aa-1d7c2 1d7c4-1d7cb " +
    "1d7ce-1d7ff 1df00-1df1e 1df25-1df2a 1e030-1e06d 1e100-1e12c 1e137-1e13d 1e140-1e149 1e14e 1e290-1e2ad " +
    "1e2c0-1e2eb 1e2f0-1e2f9 1e4d0-1e4eb 1e4f0-1e4f9 1e5d0-1e5ed 1e5f0-1e5fa 1e7e0-1e7e6 1e7e8-1e7eb " +
    "1e7ed-1e7ee 1e7f0-1e7fe 1e800-1e8c4 1e900-1e943 1e94b 1e950-1e959 1ee00-1ee03 1ee05-1ee1f 1ee21-1ee22 " +
    "1ee24 1ee27 1ee29-1ee32 1ee34-1ee37 1ee39 1ee3b 1ee42 1ee47 1ee49 1ee4b 1ee4d-1ee4f 1ee51-1ee52 1ee54 " +
    "1ee57 1ee59 1ee5b 1ee5d 1ee5f 1ee61-1ee62 1ee64 1ee67-1ee6a 1ee6c-1ee72 1ee74-1ee77 1ee79-1ee7c 1ee7e " +
    "1ee80-1ee89 1ee8b-1ee9b 1eea1-1eea3 1eea5-1eea9 1eeab-1eebb 1f130-1f149 1f150-1f169 1f170-1f189 " +
    "1fbf0-1fbf9 20000-2a6df 2a700-2b739 2b740-2b81d 2b820-2cea1 2ceb0-2ebe0 2ebf0-2ee5d 2f800-2fa1d " +
    "30000-3134a 31350-323af"

private const val BOUNDARY_PASSED_OVER_DATA =
    "ad 300-36f 483-489 591-5bd 5bf 5c1-5c2 5c4-5c5 5c7 600-605 610-61a 61c 64b-65f 670 6d6-6dd 6df-6e4 " +
    "6e7-6e8 6ea-6ed 70f 711 730-74a 7a6-7b0 7eb-7f3 7fd 816-819 81b-823 825-827 829-82d 859-85b 890-891 " +
    "897-89f 8ca-902 93a 93c 941-948 94d 951-957 962-963 981 9bc 9be 9c1-9c4 9cd 9d7 9e2-9e3 9fe a01-a02 a3c " +
    "a41-a42 a47-a48 a4b-a4d a51 a70-a71 a75 a81-a82 abc ac1-ac5 ac7-ac8 acd ae2-ae3 afa-aff b01 b3c b3e-b3f " +
    "b41-b44 b4d b55-b57 b62-b63 b82 bbe bc0 bcd bd7 c00 c04 c3c c3e-c40 c46-c48 c4a-c4d c55-c56 c62-c63 c81 " +
    "cbc cbf-cc0 cc2 cc6-cc8 cca-ccd cd5-cd6 ce2-ce3 d00-d01 d3b-d3c d3e d41-d44 d4d d57 d62-d63 d81 dca dcf " +
    "dd2-dd4 dd6 ddf e31 e34-e3a e47-e4e eb1 eb4-ebc ec8-ece f18-f19 f35 f37 f39 f71-f7e f80-f84 f86-f87 " +
    "f8d-f97 f99-fbc fc6 102d-1030 1032-1037 1039-103a 103d-103e 1058-1059 105e-1060 1071-1074 1082 1085-1086 " +
    "108d 109d 135d-135f 1712-1715 1732-1734 1752-1753 1772-1773 17b4-17b5 17b7-17bd 17c6 17c9-17d3 17dd " +
    "180b-180f 1885-1886 18a9 1920-1922 1927-1928 1932 1939-193b 1a17-1a18 1a1b 1a56 1a58-1a5e 1a60 1a62 " +
    "1a65-1a6c 1a73-1a7c 1a7f 1ab0-1ace 1b00-1b03 1b34-1b3d 1b42-1b44 1b6b-1b73 1b80-1b81 1ba2-1ba5 1ba8-1bad " +
    "1be6 1be8-1be9 1bed 1bef-1bf3 1c2c-1c33 1c36-1c37 1cd0-1cd2 1cd4-1ce0 1ce2-1ce8 1ced 1cf4 1cf8-1cf9 " +
    "1dc0-1dff 200b-200f 202a-202e 2060-2064 2066-206f 20d0-20f0 2cef-2cf1 2d7f 2de0-2dff 302a-302f 3099-309a " +
    "a66f-a672 a674-a67d a69e-a69f a6f0-a6f1 a802 a806 a80b a825-a826 a82c a8c4-a8c5 a8e0-a8f1 a8ff a926-a92d " +
    "a947-a951 a953 a980-a982 a9b3 a9b6-a9b9 a9bc-a9bd a9c0 a9e5 aa29-aa2e aa31-aa32 aa35-aa36 aa43 aa4c aa7c " +
    "aab0 aab2-aab4 aab7-aab8 aabe-aabf aac1 aaec-aaed aaf6 abe5 abe8 abed fb1e fe00-fe0f fe20-fe2f feff " +
    "ff9e-ff9f fff9-fffb 101fd 102e0 10376-1037a 10a01-10a03 10a05-10a06 10a0c-10a0f 10a38-10a3a 10a3f " +
    "10ae5-10ae6 10d24-10d27 10d69-10d6d 10eab-10eac 10efc-10eff 10f46-10f50 10f82-10f85 11001 11038-11046 " +
    "11070 11073-11074 1107f-11081 110b3-110b6 110b9-110ba 110bd 110c2 110cd 11100-11102 11127-1112b " +
    "1112d-11134 11173 11180-11181 111b6-111be 111c0 111c9-111cc 111cf 1122f-11231 11234-11237 1123e 11241 " +
    "112df 112e3-112ea 11300-11301 1133b-1133c 1133e 11340 1134d 11357 11366-1136c 11370-11374 113b8 " +
    "113bb-113c0 113c2 113c5 113c7-113c9 113ce-113d0 113d2 113e1-113e2 11438-1143f 11442-11444 11446 1145e " +
    "114b0 114b3-114b8 114ba 114bd 114bf-114c0 114c2-114c3 115af 115b2-115b5 115bc-115bd 115bf-115c0 " +
    "115dc-115dd 11633-1163a 1163d 1163f-11640 116ab 116ad 116b0-116b7 1171d 1171f 11722-11725 11727-1172b " +
    "1182f-11837 11839-1183a 11930 1193b-1193e 11943 119d4-119d7 119da-119db 119e0 11a01-11a0a 11a33-11a38 " +
    "11a3b-11a3e 11a47 11a51-11a56 11a59-11a5b 11a8a-11a96 11a98-11a99 11c30-11c36 11c38-11c3d 11c3f " +
    "11c92-11ca7 11caa-11cb0 11cb2-11cb3 11cb5-11cb6 11d31-11d36 11d3a 11d3c-11d3d 11d3f-11d45 11d47 " +
    "11d90-11d91 11d95 11d97 11ef3-11ef4 11f00-11f01 11f36-11f3a 11f40-11f42 11f5a 13430-13440 13447-13455 " +
    "1611e-16129 1612d-1612f 16af0-16af4 16b30-16b36 16f4f 16f8f-16f92 16fe4 16ff0-16ff1 1bc9d-1bc9e " +
    "1bca0-1bca3 1cf00-1cf2d 1cf30-1cf46 1d165-1d169 1d16d-1d182 1d185-1d18b 1d1aa-1d1ad 1d242-1d244 " +
    "1da00-1da36 1da3b-1da6c 1da75 1da84 1da9b-1da9f 1daa1-1daaf 1e000-1e006 1e008-1e018 1e01b-1e021 " +
    "1e023-1e024 1e026-1e02a 1e08f 1e130-1e136 1e2ae 1e2ec-1e2ef 1e4ec-1e4ef 1e5ee-1e5ef 1e8d0-1e8d6 " +
    "1e944-1e94a e0001 e0020-e007f e0100-e01ef"

private const val SINGLE_FOLD_DATA =
    "41-5a:+32 b5:+775 c0-d6:+32 d8-de:+32 100-12e/2:+1 132-136/2:+1 139-147/2:+1 14a-176/2:+1 178:-121 " +
    "179-17d/2:+1 17f:-268 181:+210 182-184/2:+1 186:+206 187:+1 189-18a:+205 18b:+1 18e:+79 18f:+202 " +
    "190:+203 191:+1 193:+205 194:+207 196:+211 197:+209 198:+1 19c:+211 19d:+213 19f:+214 1a0-1a4/2:+1 " +
    "1a6:+218 1a7:+1 1a9:+218 1ac:+1 1ae:+218 1af:+1 1b1-1b2:+217 1b3-1b5/2:+1 1b7:+219 1b8:+1 1bc:+1 1c4:+2 " +
    "1c5:+1 1c7:+2 1c8:+1 1ca:+2 1cb-1db/2:+1 1de-1ee/2:+1 1f1:+2 1f2-1f4/2:+1 1f6:-97 1f7:-56 1f8-21e/2:+1 " +
    "220:-130 222-232/2:+1 23a:+10795 23b:+1 23d:-163 23e:+10792 241:+1 243:-195 244:+69 245:+71 246-24e/2:+1 " +
    "345:+116 370-372/2:+1 376:+1 37f:+116 386:+38 388-38a:+37 38c:+64 38e-38f:+63 391-3a1:+32 3a3-3ab:+32 " +
    "3c2:+1 3cf:+8 3d0:-30 3d1:-25 3d5:-15 3d6:-22 3d8-3ee/2:+1 3f0:-54 3f1:-48 3f4:-60 3f5:-64 3f7:+1 3f9:-7 " +
    "3fa:+1 3fd-3ff:-130 400-40f:+80 410-42f:+32 460-480/2:+1 48a-4be/2:+1 4c0:+15 4c1-4cd/2:+1 4d0-52e/2:+1 " +
    "531-556:+48 10a0-10c5:+7264 10c7:+7264 10cd:+7264 13f8-13fd:-8 1c80:-6222 1c81:-6221 1c82:-6212 " +
    "1c83-1c84:-6210 1c85:-6211 1c86:-6204 1c87:-6180 1c88:+35267 1c89:+1 1c90-1cba:-3008 1cbd-1cbf:-3008 " +
    "1e00-1e94/2:+1 1e9b:-58 1ea0-1efe/2:+1 1f08-1f0f:-8 1f18-1f1d:-8 1f28-1f2f:-8 1f38-1f3f:-8 1f48-1f4d:-8 " +
    "1f59-1f5f/2:-8 1f68-1f6f:-8 1fb8-1fb9:-8 1fba-1fbb:-74 1fbe:-7173 1fc8-1fcb:-86 1fd8-1fd9:-8 " +
    "1fda-1fdb:-100 1fe8-1fe9:-8 1fea-1feb:-112 1fec:-7 1ff8-1ff9:-128 1ffa-1ffb:-126 2126:-7517 212a:-8383 " +
    "212b:-8262 2132:+28 2160-216f:+16 2183:+1 24b6-24cf:+26 2c00-2c2f:+48 2c60:+1 2c62:-10743 2c63:-3814 " +
    "2c64:-10727 2c67-2c6b/2:+1 2c6d:-10780 2c6e:-10749 2c6f:-10783 2c70:-10782 2c72:+1 2c75:+1 " +
    "2c7e-2c7f:-10815 2c80-2ce2/2:+1 2ceb-2ced/2:+1 2cf2:+1 a640-a66c/2:+1 a680-a69a/2:+1 a722-a72e/2:+1 " +
    "a732-a76e/2:+1 a779-a77b/2:+1 a77d:-35332 a77e-a786/2:+1 a78b:+1 a78d:-42280 a790-a792/2:+1 " +
    "a796-a7a8/2:+1 a7aa:-42308 a7ab:-42319 a7ac:-42315 a7ad:-42305 a7ae:-42308 a7b0:-42258 a7b1:-42282 " +
    "a7b2:-42261 a7b3:+928 a7b4-a7c2/2:+1 a7c4:-48 a7c5:-42307 a7c6:-35384 a7c7-a7c9/2:+1 a7cb:-42343 a7cc:+1 " +
    "a7d0:+1 a7d6-a7da/2:+1 a7dc:-42561 a7f5:+1 ab70-abbf:-38864 ff21-ff3a:+32 10400-10427:+40 " +
    "104b0-104d3:+40 10570-1057a:+39 1057c-1058a:+39 1058c-10592:+39 10594-10595:+39 10c80-10cb2:+64 " +
    "10d50-10d65:+32 118a0-118bf:+32 16e40-16e5f:+32 1e900-1e921:+34"

private const val MULTI_FOLD_DATA =
    "df:73.73 130:69.307 149:2bc.6e 1f0:6a.30c 390:3b9.308.301 3b0:3c5.308.301 587:565.582 1e96:68.331 " +
    "1e97:74.308 1e98:77.30a 1e99:79.30a 1e9a:61.2be 1e9e:73.73 1f50:3c5.313 1f52:3c5.313.300 " +
    "1f54:3c5.313.301 1f56:3c5.313.342 1f80:1f00.3b9 1f81:1f01.3b9 1f82:1f02.3b9 1f83:1f03.3b9 1f84:1f04.3b9 " +
    "1f85:1f05.3b9 1f86:1f06.3b9 1f87:1f07.3b9 1f88:1f00.3b9 1f89:1f01.3b9 1f8a:1f02.3b9 1f8b:1f03.3b9 " +
    "1f8c:1f04.3b9 1f8d:1f05.3b9 1f8e:1f06.3b9 1f8f:1f07.3b9 1f90:1f20.3b9 1f91:1f21.3b9 1f92:1f22.3b9 " +
    "1f93:1f23.3b9 1f94:1f24.3b9 1f95:1f25.3b9 1f96:1f26.3b9 1f97:1f27.3b9 1f98:1f20.3b9 1f99:1f21.3b9 " +
    "1f9a:1f22.3b9 1f9b:1f23.3b9 1f9c:1f24.3b9 1f9d:1f25.3b9 1f9e:1f26.3b9 1f9f:1f27.3b9 1fa0:1f60.3b9 " +
    "1fa1:1f61.3b9 1fa2:1f62.3b9 1fa3:1f63.3b9 1fa4:1f64.3b9 1fa5:1f65.3b9 1fa6:1f66.3b9 1fa7:1f67.3b9 " +
    "1fa8:1f60.3b9 1fa9:1f61.3b9 1faa:1f62.3b9 1fab:1f63.3b9 1fac:1f64.3b9 1fad:1f65.3b9 1fae:1f66.3b9 " +
    "1faf:1f67.3b9 1fb2:1f70.3b9 1fb3:3b1.3b9 1fb4:3ac.3b9 1fb6:3b1.342 1fb7:3b1.342.3b9 1fbc:3b1.3b9 " +
    "1fc2:1f74.3b9 1fc3:3b7.3b9 1fc4:3ae.3b9 1fc6:3b7.342 1fc7:3b7.342.3b9 1fcc:3b7.3b9 1fd2:3b9.308.300 " +
    "1fd3:3b9.308.301 1fd6:3b9.342 1fd7:3b9.308.342 1fe2:3c5.308.300 1fe3:3c5.308.301 1fe4:3c1.313 " +
    "1fe6:3c5.342 1fe7:3c5.308.342 1ff2:1f7c.3b9 1ff3:3c9.3b9 1ff4:3ce.3b9 1ff6:3c9.342 1ff7:3c9.342.3b9 " +
    "1ffc:3c9.3b9 fb00:66.66 fb01:66.69 fb02:66.6c fb03:66.66.69 fb04:66.66.6c fb05:73.74 fb06:73.74 " +
    "fb13:574.576 fb14:574.565 fb15:574.56b fb16:57e.576 fb17:574.56d"

private const val SENTENCE_BREAK_DATA =
    "9:8 a:13 b-c:8 d:11 20:8 21:9 22:2 27-29:2 2c-2d:14 2e:1 30-39:5 3a-3b:14 3f:9 41-5a:10 5b:2 5d:2 " +
    "61-7a:4 7b:2 7d:2 85:7 a0:8 aa:4 ab:2 ad:3 b5:4 ba:4 bb:2 c0-d6:10 d8-de:10 df-f6:4 f8-ff:4 100:10 " +
    "101:4 102:10 103:4 104:10 105:4 106:10 107:4 108:10 109:4 10a:10 10b:4 10c:10 10d:4 10e:10 10f:4 110:10 " +
    "111:4 112:10 113:4 114:10 115:4 116:10 117:4 118:10 119:4 11a:10 11b:4 11c:10 11d:4 11e:10 11f:4 120:10 " +
    "121:4 122:10 123:4 124:10 125:4 126:10 127:4 128:10 129:4 12a:10 12b:4 12c:10 12d:4 12e:10 12f:4 130:10 " +
    "131:4 132:10 133:4 134:10 135:4 136:10 137-138:4 139:10 13a:4 13b:10 13c:4 13d:10 13e:4 13f:10 140:4 " +
    "141:10 142:4 143:10 144:4 145:10 146:4 147:10 148-149:4 14a:10 14b:4 14c:10 14d:4 14e:10 14f:4 150:10 " +
    "151:4 152:10 153:4 154:10 155:4 156:10 157:4 158:10 159:4 15a:10 15b:4 15c:10 15d:4 15e:10 15f:4 160:10 " +
    "161:4 162:10 163:4 164:10 165:4 166:10 167:4 168:10 169:4 16a:10 16b:4 16c:10 16d:4 16e:10 16f:4 170:10 " +
    "171:4 172:10 173:4 174:10 175:4 176:10 177:4 178-179:10 17a:4 17b:10 17c:4 17d:10 17e-180:4 181-182:10 " +
    "183:4 184:10 185:4 186-187:10 188:4 189-18b:10 18c-18d:4 18e-191:10 192:4 193-194:10 195:4 196-198:10 " +
    "199-19b:4 19c-19d:10 19e:4 19f-1a0:10 1a1:4 1a2:10 1a3:4 1a4:10 1a5:4 1a6-1a7:10 1a8:4 1a9:10 1aa-1ab:4 " +
    "1ac:10 1ad:4 1ae-1af:10 1b0:4 1b1-1b3:10 1b4:4 1b5:10 1b6:4 1b7-1b8:10 1b9-1ba:4 1bb:6 1bc:10 1bd-1bf:4 " +
    "1c0-1c3:6 1c4-1c5:10 1c6:4 1c7-1c8:10 1c9:4 1ca-1cb:10 1cc:4 1cd:10 1ce:4 1cf:10 1d0:4 1d1:10 1d2:4 " +
    "1d3:10 1d4:4 1d5:10 1d6:4 1d7:10 1d8:4 1d9:10 1da:4 1db:10 1dc-1dd:4 1de:10 1df:4 1e0:10 1e1:4 1e2:10 " +
    "1e3:4 1e4:10 1e5:4 1e6:10 1e7:4 1e8:10 1e9:4 1ea:10 1eb:4 1ec:10 1ed:4 1ee:10 1ef-1f0:4 1f1-1f2:10 " +
    "1f3:4 1f4:10 1f5:4 1f6-1f8:10 1f9:4 1fa:10 1fb:4 1fc:10 1fd:4 1fe:10 1ff:4 200:10 201:4 202:10 203:4 " +
    "204:10 205:4 206:10 207:4 208:10 209:4 20a:10 20b:4 20c:10 20d:4 20e:10 20f:4 210:10 211:4 212:10 213:4 " +
    "214:10 215:4 216:10 217:4 218:10 219:4 21a:10 21b:4 21c:10 21d:4 21e:10 21f:4 220:10 221:4 222:10 223:4 " +
    "224:10 225:4 226:10 227:4 228:10 229:4 22a:10 22b:4 22c:10 22d:4 22e:10 22f:4 230:10 231:4 232:10 " +
    "233-239:4 23a-23b:10 23c:4 23d-23e:10 23f-240:4 241:10 242:4 243-246:10 247:4 248:10 249:4 24a:10 24b:4 " +
    "24c:10 24d:4 24e:10 24f-293:4 294:6 295-2b8:4 2b9-2bf:6 2c0-2c1:4 2c6-2d1:6 2e0-2e4:4 2ec:6 2ee:6 " +
    "300-36f:12 370:10 371:4 372:10 373:4 374:6 376:10 377:4 37a-37d:4 37e:14 37f:10 386:10 388-38a:10 " +
    "38c:10 38e-38f:10 390:4 391-3a1:10 3a3-3ab:10 3ac-3ce:4 3cf:10 3d0-3d1:4 3d2-3d4:10 3d5-3d7:4 3d8:10 " +
    "3d9:4 3da:10 3db:4 3dc:10 3dd:4 3de:10 3df:4 3e0:10 3e1:4 3e2:10 3e3:4 3e4:10 3e5:4 3e6:10 3e7:4 3e8:10 " +
    "3e9:4 3ea:10 3eb:4 3ec:10 3ed:4 3ee:10 3ef-3f3:4 3f4:10 3f5:4 3f7:10 3f8:4 3f9-3fa:10 3fb-3fc:4 " +
    "3fd-42f:10 430-45f:4 460:10 461:4 462:10 463:4 464:10 465:4 466:10 467:4 468:10 469:4 46a:10 46b:4 " +
    "46c:10 46d:4 46e:10 46f:4 470:10 471:4 472:10 473:4 474:10 475:4 476:10 477:4 478:10 479:4 47a:10 47b:4 " +
    "47c:10 47d:4 47e:10 47f:4 480:10 481:4 483-489:12 48a:10 48b:4 48c:10 48d:4 48e:10 48f:4 490:10 491:4 " +
    "492:10 493:4 494:10 495:4 496:10 497:4 498:10 499:4 49a:10 49b:4 49c:10 49d:4 49e:10 49f:4 4a0:10 4a1:4 " +
    "4a2:10 4a3:4 4a4:10 4a5:4 4a6:10 4a7:4 4a8:10 4a9:4 4aa:10 4ab:4 4ac:10 4ad:4 4ae:10 4af:4 4b0:10 4b1:4 " +
    "4b2:10 4b3:4 4b4:10 4b5:4 4b6:10 4b7:4 4b8:10 4b9:4 4ba:10 4bb:4 4bc:10 4bd:4 4be:10 4bf:4 4c0-4c1:10 " +
    "4c2:4 4c3:10 4c4:4 4c5:10 4c6:4 4c7:10 4c8:4 4c9:10 4ca:4 4cb:10 4cc:4 4cd:10 4ce-4cf:4 4d0:10 4d1:4 " +
    "4d2:10 4d3:4 4d4:10 4d5:4 4d6:10 4d7:4 4d8:10 4d9:4 4da:10 4db:4 4dc:10 4dd:4 4de:10 4df:4 4e0:10 4e1:4 " +
    "4e2:10 4e3:4 4e4:10 4e5:4 4e6:10 4e7:4 4e8:10 4e9:4 4ea:10 4eb:4 4ec:10 4ed:4 4ee:10 4ef:4 4f0:10 4f1:4 " +
    "4f2:10 4f3:4 4f4:10 4f5:4 4f6:10 4f7:4 4f8:10 4f9:4 4fa:10 4fb:4 4fc:10 4fd:4 4fe:10 4ff:4 500:10 501:4 " +
    "502:10 503:4 504:10 505:4 506:10 507:4 508:10 509:4 50a:10 50b:4 50c:10 50d:4 50e:10 50f:4 510:10 511:4 " +
    "512:10 513:4 514:10 515:4 516:10 517:4 518:10 519:4 51a:10 51b:4 51c:10 51d:4 51e:10 51f:4 520:10 521:4 " +
    "522:10 523:4 524:10 525:4 526:10 527:4 528:10 529:4 52a:10 52b:4 52c:10 52d:4 52e:10 52f:4 531-556:10 " +
    "559:6 55d:14 560-588:4 589:9 591-5bd:12 5bf:12 5c1-5c2:12 5c4-5c5:12 5c7:12 5d0-5ea:6 5ef-5f3:6 " +
    "600-605:5 60c-60d:14 610-61a:12 61c:3 61d-61f:9 620-64a:6 64b-65f:12 660-669:5 66b-66c:5 66e-66f:6 " +
    "670:12 671-6d3:6 6d4:9 6d5:6 6d6-6dc:12 6dd:5 6df-6e4:12 6e5-6e6:6 6e7-6e8:12 6ea-6ed:12 6ee-6ef:6 " +
    "6f0-6f9:5 6fa-6fc:6 6ff:6 700-702:9 70f:3 710:6 711:12 712-72f:6 730-74a:12 74d-7a5:6 7a6-7b0:12 7b1:6 " +
    "7c0-7c9:5 7ca-7ea:6 7eb-7f3:12 7f4-7f5:6 7f8:14 7f9:9 7fa:6 7fd:12 800-815:6 816-819:12 81a:6 " +
    "81b-823:12 824:6 825-827:12 828:6 829-82d:12 837:9 839:9 83d-83e:9 840-858:6 859-85b:12 860-86a:6 " +
    "870-887:6 889-88e:6 890-891:5 897-89f:12 8a0-8c9:6 8ca-8e1:12 8e2:5 8e3-903:12 904-939:6 93a-93c:12 " +
    "93d:6 93e-94f:12 950:6 951-957:12 958-961:6 962-963:12 964-965:9 966-96f:5 971-980:6 981-983:12 " +
    "985-98c:6 98f-990:6 993-9a8:6 9aa-9b0:6 9b2:6 9b6-9b9:6 9bc:12 9bd:6 9be-9c4:12 9c7-9c8:12 9cb-9cd:12 " +
    "9ce:6 9d7:12 9dc-9dd:6 9df-9e1:6 9e2-9e3:12 9e6-9ef:5 9f0-9f1:6 9fc:6 9fe:12 a01-a03:12 a05-a0a:6 " +
    "a0f-a10:6 a13-a28:6 a2a-a30:6 a32-a33:6 a35-a36:6 a38-a39:6 a3c:12 a3e-a42:12 a47-a48:12 a4b-a4d:12 " +
    "a51:12 a59-a5c:6 a5e:6 a66-a6f:5 a70-a71:12 a72-a74:6 a75:12 a81-a83:12 a85-a8d:6 a8f-a91:6 a93-aa8:6 " +
    "aaa-ab0:6 ab2-ab3:6 ab5-ab9:6 abc:12 abd:6 abe-ac5:12 ac7-ac9:12 acb-acd:12 ad0:6 ae0-ae1:6 ae2-ae3:12 " +
    "ae6-aef:5 af9:6 afa-aff:12 b01-b03:12 b05-b0c:6 b0f-b10:6 b13-b28:6 b2a-b30:6 b32-b33:6 b35-b39:6 " +
    "b3c:12 b3d:6 b3e-b44:12 b47-b48:12 b4b-b4d:12 b55-b57:12 b5c-b5d:6 b5f-b61:6 b62-b63:12 b66-b6f:5 b71:6 " +
    "b82:12 b83:6 b85-b8a:6 b8e-b90:6 b92-b95:6 b99-b9a:6 b9c:6 b9e-b9f:6 ba3-ba4:6 ba8-baa:6 bae-bb9:6 " +
    "bbe-bc2:12 bc6-bc8:12 bca-bcd:12 bd0:6 bd7:12 be6-bef:5 c00-c04:12 c05-c0c:6 c0e-c10:6 c12-c28:6 " +
    "c2a-c39:6 c3c:12 c3d:6 c3e-c44:12 c46-c48:12 c4a-c4d:12 c55-c56:12 c58-c5a:6 c5d:6 c60-c61:6 c62-c63:12 " +
    "c66-c6f:5 c80:6 c81-c83:12 c85-c8c:6 c8e-c90:6 c92-ca8:6 caa-cb3:6 cb5-cb9:6 cbc:12 cbd:6 cbe-cc4:12 " +
    "cc6-cc8:12 cca-ccd:12 cd5-cd6:12 cdd-cde:6 ce0-ce1:6 ce2-ce3:12 ce6-cef:5 cf1-cf2:6 cf3:12 d00-d03:12 " +
    "d04-d0c:6 d0e-d10:6 d12-d3a:6 d3b-d3c:12 d3d:6 d3e-d44:12 d46-d48:12 d4a-d4d:12 d4e:6 d54-d56:6 d57:12 " +
    "d5f-d61:6 d62-d63:12 d66-d6f:5 d7a-d7f:6 d81-d83:12 d85-d96:6 d9a-db1:6 db3-dbb:6 dbd:6 dc0-dc6:6 " +
    "dca:12 dcf-dd4:12 dd6:12 dd8-ddf:12 de6-def:5 df2-df3:12 e01-e30:6 e31:12 e32-e33:6 e34-e3a:12 " +
    "e40-e46:6 e47-e4e:12 e50-e59:5 e81-e82:6 e84:6 e86-e8a:6 e8c-ea3:6 ea5:6 ea7-eb0:6 eb1:12 eb2-eb3:6 " +
    "eb4-ebc:12 ebd:6 ec0-ec4:6 ec6:6 ec8-ece:12 ed0-ed9:5 edc-edf:6 f00:6 f18-f19:12 f20-f29:5 f35:12 " +
    "f37:12 f39:12 f3a-f3d:2 f3e-f3f:12 f40-f47:6 f49-f6c:6 f71-f84:12 f86-f87:12 f88-f8c:6 f8d-f97:12 " +
    "f99-fbc:12 fc6:12 1000-102a:6 102b-103e:12 103f:6 1040-1049:5 104a-104b:9 1050-1055:6 1056-1059:12 " +
    "105a-105d:6 105e-1060:12 1061:6 1062-1064:12 1065-1066:6 1067-106d:12 106e-1070:6 1071-1074:12 " +
    "1075-1081:6 1082-108d:12 108e:6 108f:12 1090-1099:5 109a-109d:12 10a0-10c5:10 10c7:10 10cd:10 " +
    "10d0-10fa:6 10fc:4 10fd-1248:6 124a-124d:6 1250-1256:6 1258:6 125a-125d:6 1260-1288:6 128a-128d:6 " +
    "1290-12b0:6 12b2-12b5:6 12b8-12be:6 12c0:6 12c2-12c5:6 12c8-12d6:6 12d8-1310:6 1312-1315:6 1318-135a:6 " +
    "135d-135f:12 1362:9 1367-1368:9 1380-138f:6 13a0-13f5:10 13f8-13fd:4 1401-166c:6 166e:9 166f-167f:6 " +
    "1680:8 1681-169a:6 169b-169c:2 16a0-16ea:6 16ee-16f8:6 1700-1711:6 1712-1715:12 171f-1731:6 " +
    "1732-1734:12 1735-1736:9 1740-1751:6 1752-1753:12 1760-176c:6 176e-1770:6 1772-1773:12 1780-17b3:6 " +
    "17b4-17d3:12 17d4-17d5:9 17d7:6 17dc:6 17dd:12 17e0-17e9:5 1802:14 1803:9 1808:14 1809:9 180b-180d:12 " +
    "180e:3 180f:12 1810-1819:5 1820-1878:6 1880-1884:6 1885-1886:12 1887-18a8:6 18a9:12 18aa:6 18b0-18f5:6 " +
    "1900-191e:6 1920-192b:12 1930-193b:12 1944-1945:9 1946-194f:5 1950-196d:6 1970-1974:6 1980-19ab:6 " +
    "19b0-19c9:6 19d0-19da:5 1a00-1a16:6 1a17-1a1b:12 1a20-1a54:6 1a55-1a5e:12 1a60-1a7c:12 1a7f:12 " +
    "1a80-1a89:5 1a90-1a99:5 1aa7:6 1aa8-1aab:9 1ab0-1ace:12 1b00-1b04:12 1b05-1b33:6 1b34-1b44:12 " +
    "1b45-1b4c:6 1b4e-1b4f:9 1b50-1b59:5 1b5a-1b5b:9 1b5e-1b5f:9 1b6b-1b73:12 1b7d-1b7f:9 1b80-1b82:12 " +
    "1b83-1ba0:6 1ba1-1bad:12 1bae-1baf:6 1bb0-1bb9:5 1bba-1be5:6 1be6-1bf3:12 1c00-1c23:6 1c24-1c37:12 " +
    "1c3b-1c3c:9 1c40-1c49:5 1c4d-1c4f:6 1c50-1c59:5 1c5a-1c7d:6 1c7e-1c7f:9 1c80-1c88:4 1c89:10 1c8a:4 " +
    "1c90-1cba:6 1cbd-1cbf:6 1cd0-1cd2:12 1cd4-1ce8:12 1ce9-1cec:6 1ced:12 1cee-1cf3:6 1cf4:12 1cf5-1cf6:6 " +
    "1cf7-1cf9:12 1cfa:6 1d00-1dbf:4 1dc0-1dff:12 1e00:10 1e01:4 1e02:10 1e03:4 1e04:10 1e05:4 1e06:10 " +
    "1e07:4 1e08:10 1e09:4 1e0a:10 1e0b:4 1e0c:10 1e0d:4 1e0e:10 1e0f:4 1e10:10 1e11:4 1e12:10 1e13:4 " +
    "1e14:10 1e15:4 1e16:10 1e17:4 1e18:10 1e19:4 1e1a:10 1e1b:4 1e1c:10 1e1d:4 1e1e:10 1e1f:4 1e20:10 " +
    "1e21:4 1e22:10 1e23:4 1e24:10 1e25:4 1e26:10 1e27:4 1e28:10 1e29:4 1e2a:10 1e2b:4 1e2c:10 1e2d:4 " +
    "1e2e:10 1e2f:4 1e30:10 1e31:4 1e32:10 1e33:4 1e34:10 1e35:4 1e36:10 1e37:4 1e38:10 1e39:4 1e3a:10 " +
    "1e3b:4 1e3c:10 1e3d:4 1e3e:10 1e3f:4 1e40:10 1e41:4 1e42:10 1e43:4 1e44:10 1e45:4 1e46:10 1e47:4 " +
    "1e48:10 1e49:4 1e4a:10 1e4b:4 1e4c:10 1e4d:4 1e4e:10 1e4f:4 1e50:10 1e51:4 1e52:10 1e53:4 1e54:10 " +
    "1e55:4 1e56:10 1e57:4 1e58:10 1e59:4 1e5a:10 1e5b:4 1e5c:10 1e5d:4 1e5e:10 1e5f:4 1e60:10 1e61:4 " +
    "1e62:10 1e63:4 1e64:10 1e65:4 1e66:10 1e67:4 1e68:10 1e69:4 1e6a:10 1e6b:4 1e6c:10 1e6d:4 1e6e:10 " +
    "1e6f:4 1e70:10 1e71:4 1e72:10 1e73:4 1e74:10 1e75:4 1e76:10 1e77:4 1e78:10 1e79:4 1e7a:10 1e7b:4 " +
    "1e7c:10 1e7d:4 1e7e:10 1e7f:4 1e80:10 1e81:4 1e82:10 1e83:4 1e84:10 1e85:4 1e86:10 1e87:4 1e88:10 " +
    "1e89:4 1e8a:10 1e8b:4 1e8c:10 1e8d:4 1e8e:10 1e8f:4 1e90:10 1e91:4 1e92:10 1e93:4 1e94:10 1e95-1e9d:4 " +
    "1e9e:10 1e9f:4 1ea0:10 1ea1:4 1ea2:10 1ea3:4 1ea4:10 1ea5:4 1ea6:10 1ea7:4 1ea8:10 1ea9:4 1eaa:10 " +
    "1eab:4 1eac:10 1ead:4 1eae:10 1eaf:4 1eb0:10 1eb1:4 1eb2:10 1eb3:4 1eb4:10 1eb5:4 1eb6:10 1eb7:4 " +
    "1eb8:10 1eb9:4 1eba:10 1ebb:4 1ebc:10 1ebd:4 1ebe:10 1ebf:4 1ec0:10 1ec1:4 1ec2:10 1ec3:4 1ec4:10 " +
    "1ec5:4 1ec6:10 1ec7:4 1ec8:10 1ec9:4 1eca:10 1ecb:4 1ecc:10 1ecd:4 1ece:10 1ecf:4 1ed0:10 1ed1:4 " +
    "1ed2:10 1ed3:4 1ed4:10 1ed5:4 1ed6:10 1ed7:4 1ed8:10 1ed9:4 1eda:10 1edb:4 1edc:10 1edd:4 1ede:10 " +
    "1edf:4 1ee0:10 1ee1:4 1ee2:10 1ee3:4 1ee4:10 1ee5:4 1ee6:10 1ee7:4 1ee8:10 1ee9:4 1eea:10 1eeb:4 " +
    "1eec:10 1eed:4 1eee:10 1eef:4 1ef0:10 1ef1:4 1ef2:10 1ef3:4 1ef4:10 1ef5:4 1ef6:10 1ef7:4 1ef8:10 " +
    "1ef9:4 1efa:10 1efb:4 1efc:10 1efd:4 1efe:10 1eff-1f07:4 1f08-1f0f:10 1f10-1f15:4 1f18-1f1d:10 " +
    "1f20-1f27:4 1f28-1f2f:10 1f30-1f37:4 1f38-1f3f:10 1f40-1f45:4 1f48-1f4d:10 1f50-1f57:4 1f59:10 1f5b:10 " +
    "1f5d:10 1f5f:10 1f60-1f67:4 1f68-1f6f:10 1f70-1f7d:4 1f80-1f87:4 1f88-1f8f:10 1f90-1f97:4 1f98-1f9f:10 " +
    "1fa0-1fa7:4 1fa8-1faf:10 1fb0-1fb4:4 1fb6-1fb7:4 1fb8-1fbc:10 1fbe:4 1fc2-1fc4:4 1fc6-1fc7:4 " +
    "1fc8-1fcc:10 1fd0-1fd3:4 1fd6-1fd7:4 1fd8-1fdb:10 1fe0-1fe7:4 1fe8-1fec:10 1ff2-1ff4:4 1ff6-1ff7:4 " +
    "1ff8-1ffc:10 2000-200a:8 200b:3 200c-200d:12 200e-200f:3 2013-2014:14 2018-201f:2 2024:1 2028-2029:7 " +
    "202a-202e:3 202f:8 2039-203a:2 203c-203d:9 2045-2046:2 2047-2049:9 205f:8 2060-2064:3 2066-206f:3 " +
    "2071:4 207d-207e:2 207f:4 208d-208e:2 2090-209c:4 20d0-20f0:12 2102:10 2107:10 210a:4 210b-210d:10 " +
    "210e-210f:4 2110-2112:10 2113:4 2115:10 2119-211d:10 2124:10 2126:10 2128:10 212a-212d:10 212f:4 " +
    "2130-2133:10 2134:4 2135-2138:6 2139:4 213c-213d:4 213e-213f:10 2145:10 2146-2149:4 214e:4 2160-216f:10 " +
    "2170-217f:4 2180-2182:6 2183:10 2184:4 2185-2188:6 2308-230b:2 2329-232a:2 24b6-24cf:10 24d0-24e9:4 " +
    "275b-2760:2 2768-2775:2 27c5-27c6:2 27e6-27ef:2 2983-2998:2 29d8-29db:2 29fc-29fd:2 2c00-2c2f:10 " +
    "2c30-2c5f:4 2c60:10 2c61:4 2c62-2c64:10 2c65-2c66:4 2c67:10 2c68:4 2c69:10 2c6a:4 2c6b:10 2c6c:4 " +
    "2c6d-2c70:10 2c71:4 2c72:10 2c73-2c74:4 2c75:10 2c76-2c7d:4 2c7e-2c80:10 2c81:4 2c82:10 2c83:4 2c84:10 " +
    "2c85:4 2c86:10 2c87:4 2c88:10 2c89:4 2c8a:10 2c8b:4 2c8c:10 2c8d:4 2c8e:10 2c8f:4 2c90:10 2c91:4 " +
    "2c92:10 2c93:4 2c94:10 2c95:4 2c96:10 2c97:4 2c98:10 2c99:4 2c9a:10 2c9b:4 2c9c:10 2c9d:4 2c9e:10 " +
    "2c9f:4 2ca0:10 2ca1:4 2ca2:10 2ca3:4 2ca4:10 2ca5:4 2ca6:10 2ca7:4 2ca8:10 2ca9:4 2caa:10 2cab:4 " +
    "2cac:10 2cad:4 2cae:10 2caf:4 2cb0:10 2cb1:4 2cb2:10 2cb3:4 2cb4:10 2cb5:4 2cb6:10 2cb7:4 2cb8:10 " +
    "2cb9:4 2cba:10 2cbb:4 2cbc:10 2cbd:4 2cbe:10 2cbf:4 2cc0:10 2cc1:4 2cc2:10 2cc3:4 2cc4:10 2cc5:4 " +
    "2cc6:10 2cc7:4 2cc8:10 2cc9:4 2cca:10 2ccb:4 2ccc:10 2ccd:4 2cce:10 2ccf:4 2cd0:10 2cd1:4 2cd2:10 " +
    "2cd3:4 2cd4:10 2cd5:4 2cd6:10 2cd7:4 2cd8:10 2cd9:4 2cda:10 2cdb:4 2cdc:10 2cdd:4 2cde:10 2cdf:4 " +
    "2ce0:10 2ce1:4 2ce2:10 2ce3-2ce4:4 2ceb:10 2cec:4 2ced:10 2cee:4 2cef-2cf1:12 2cf2:10 2cf3:4 " +
    "2cf9-2cfb:9 2d00-2d25:4 2d27:4 2d2d:4 2d30-2d67:6 2d6f:6 2d7f:12 2d80-2d96:6 2da0-2da6:6 2da8-2dae:6 " +
    "2db0-2db6:6 2db8-2dbe:6 2dc0-2dc6:6 2dc8-2dce:6 2dd0-2dd6:6 2dd8-2dde:6 2de0-2dff:12 2e00-2e0d:2 " +
    "2e1c-2e1d:2 2e20-2e29:2 2e2e:9 2e2f:6 2e3c:9 2e42:2 2e53-2e54:9 2e55-2e5c:2 3000:8 3001:14 3002:9 " +
    "3005-3007:6 3008-3011:2 3014-301b:2 301d-301f:2 3021-3029:6 302a-302f:12 3031-3035:6 3038-303c:6 " +
    "3041-3096:6 3099-309a:12 309d-309f:6 30a1-30fa:6 30fc-30ff:6 3105-312f:6 3131-318e:6 31a0-31bf:6 " +
    "31f0-31ff:6 3400-4dbf:6 4e00-a48c:6 a4d0-a4fd:6 a4ff:9 a500-a60c:6 a60e-a60f:9 a610-a61f:6 a620-a629:5 " +
    "a62a-a62b:6 a640:10 a641:4 a642:10 a643:4 a644:10 a645:4 a646:10 a647:4 a648:10 a649:4 a64a:10 a64b:4 " +
    "a64c:10 a64d:4 a64e:10 a64f:4 a650:10 a651:4 a652:10 a653:4 a654:10 a655:4 a656:10 a657:4 a658:10 " +
    "a659:4 a65a:10 a65b:4 a65c:10 a65d:4 a65e:10 a65f:4 a660:10 a661:4 a662:10 a663:4 a664:10 a665:4 " +
    "a666:10 a667:4 a668:10 a669:4 a66a:10 a66b:4 a66c:10 a66d:4 a66e:6 a66f-a672:12 a674-a67d:12 a67f:6 " +
    "a680:10 a681:4 a682:10 a683:4 a684:10 a685:4 a686:10 a687:4 a688:10 a689:4 a68a:10 a68b:4 a68c:10 " +
    "a68d:4 a68e:10 a68f:4 a690:10 a691:4 a692:10 a693:4 a694:10 a695:4 a696:10 a697:4 a698:10 a699:4 " +
    "a69a:10 a69b-a69d:4 a69e-a69f:12 a6a0-a6ef:6 a6f0-a6f1:12 a6f3:9 a6f7:9 a717-a71f:6 a722:10 a723:4 " +
    "a724:10 a725:4 a726:10 a727:4 a728:10 a729:4 a72a:10 a72b:4 a72c:10 a72d:4 a72e:10 a72f-a731:4 a732:10 " +
    "a733:4 a734:10 a735:4 a736:10 a737:4 a738:10 a739:4 a73a:10 a73b:4 a73c:10 a73d:4 a73e:10 a73f:4 " +
    "a740:10 a741:4 a742:10 a743:4 a744:10 a745:4 a746:10 a747:4 a748:10 a749:4 a74a:10 a74b:4 a74c:10 " +
    "a74d:4 a74e:10 a74f:4 a750:10 a751:4 a752:10 a753:4 a754:10 a755:4 a756:10 a757:4 a758:10 a759:4 " +
    "a75a:10 a75b:4 a75c:10 a75d:4 a75e:10 a75f:4 a760:10 a761:4 a762:10 a763:4 a764:10 a765:4 a766:10 " +
    "a767:4 a768:10 a769:4 a76a:10 a76b:4 a76c:10 a76d:4 a76e:10 a76f-a778:4 a779:10 a77a:4 a77b:10 a77c:4 " +
    "a77d-a77e:10 a77f:4 a780:10 a781:4 a782:10 a783:4 a784:10 a785:4 a786:10 a787:4 a788:6 a78b:10 a78c:4 " +
    "a78d:10 a78e:4 a78f:6 a790:10 a791:4 a792:10 a793-a795:4 a796:10 a797:4 a798:10 a799:4 a79a:10 a79b:4 " +
    "a79c:10 a79d:4 a79e:10 a79f:4 a7a0:10 a7a1:4 a7a2:10 a7a3:4 a7a4:10 a7a5:4 a7a6:10 a7a7:4 a7a8:10 " +
    "a7a9:4 a7aa-a7ae:10 a7af:4 a7b0-a7b4:10 a7b5:4 a7b6:10 a7b7:4 a7b8:10 a7b9:4 a7ba:10 a7bb:4 a7bc:10 " +
    "a7bd:4 a7be:10 a7bf:4 a7c0:10 a7c1:4 a7c2:10 a7c3:4 a7c4-a7c7:10 a7c8:4 a7c9:10 a7ca:4 a7cb-a7cc:10 " +
    "a7cd:4 a7d0:10 a7d1:4 a7d3:4 a7d5:4 a7d6:10 a7d7:4 a7d8:10 a7d9:4 a7da:10 a7db:4 a7dc:10 a7f2-a7f4:4 " +
    "a7f5:10 a7f6:4 a7f7:6 a7f8-a7fa:4 a7fb-a801:6 a802:12 a803-a805:6 a806:12 a807-a80a:6 a80b:12 " +
    "a80c-a822:6 a823-a827:12 a82c:12 a840-a873:6 a876-a877:9 a880-a881:12 a882-a8b3:6 a8b4-a8c5:12 " +
    "a8ce-a8cf:9 a8d0-a8d9:5 a8e0-a8f1:12 a8f2-a8f7:6 a8fb:6 a8fd-a8fe:6 a8ff:12 a900-a909:5 a90a-a925:6 " +
    "a926-a92d:12 a92f:9 a930-a946:6 a947-a953:12 a960-a97c:6 a980-a983:12 a984-a9b2:6 a9b3-a9c0:12 " +
    "a9c8-a9c9:9 a9cf:6 a9d0-a9d9:5 a9e0-a9e4:6 a9e5:12 a9e6-a9ef:6 a9f0-a9f9:5 a9fa-a9fe:6 aa00-aa28:6 " +
    "aa29-aa36:12 aa40-aa42:6 aa43:12 aa44-aa4b:6 aa4c-aa4d:12 aa50-aa59:5 aa5d-aa5f:9 aa60-aa76:6 aa7a:6 " +
    "aa7b-aa7d:12 aa7e-aaaf:6 aab0:12 aab1:6 aab2-aab4:12 aab5-aab6:6 aab7-aab8:12 aab9-aabd:6 aabe-aabf:12 " +
    "aac0:6 aac1:12 aac2:6 aadb-aadd:6 aae0-aaea:6 aaeb-aaef:12 aaf0-aaf1:9 aaf2-aaf4:6 aaf5-aaf6:12 " +
    "ab01-ab06:6 ab09-ab0e:6 ab11-ab16:6 ab20-ab26:6 ab28-ab2e:6 ab30-ab5a:4 ab5c-ab69:4 ab70-abbf:4 " +
    "abc0-abe2:6 abe3-abea:12 abeb:9 abec-abed:12 abf0-abf9:5 ac00-d7a3:6 d7b0-d7c6:6 d7cb-d7fb:6 " +
    "f900-fa6d:6 fa70-fad9:6 fb00-fb06:4 fb13-fb17:4 fb1d:6 fb1e:12 fb1f-fb28:6 fb2a-fb36:6 fb38-fb3c:6 " +
    "fb3e:6 fb40-fb41:6 fb43-fb44:6 fb46-fbb1:6 fbd3-fd3d:6 fd3e-fd3f:2 fd50-fd8f:6 fd92-fdc7:6 fdf0-fdfb:6 " +
    "fe00-fe0f:12 fe10-fe11:14 fe12:9 fe13-fe14:14 fe15-fe16:9 fe17-fe18:2 fe20-fe2f:12 fe31-fe32:14 " +
    "fe35-fe44:2 fe47-fe48:2 fe50-fe51:14 fe52:1 fe54-fe55:14 fe56-fe57:9 fe58:14 fe59-fe5e:2 fe63:14 " +
    "fe70-fe74:6 fe76-fefc:6 feff:3 ff01:9 ff08-ff09:2 ff0c-ff0d:14 ff0e:1 ff10-ff19:5 ff1a-ff1b:14 ff1f:9 " +
    "ff21-ff3a:10 ff3b:2 ff3d:2 ff41-ff5a:4 ff5b:2 ff5d:2 ff5f-ff60:2 ff61:9 ff62-ff63:2 ff64:14 ff66-ff9d:6 " +
    "ff9e-ff9f:12 ffa0-ffbe:6 ffc2-ffc7:6 ffca-ffcf:6 ffd2-ffd7:6 ffda-ffdc:6 fff9-fffb:3 10000-1000b:6 " +
    "1000d-10026:6 10028-1003a:6 1003c-1003d:6 1003f-1004d:6 10050-1005d:6 10080-100fa:6 10140-10174:6 " +
    "101fd:12 10280-1029c:6 102a0-102d0:6 102e0:12 10300-1031f:6 1032d-1034a:6 10350-10375:6 10376-1037a:12 " +
    "10380-1039d:6 103a0-103c3:6 103c8-103cf:6 103d1-103d5:6 10400-10427:10 10428-1044f:4 10450-1049d:6 " +
    "104a0-104a9:5 104b0-104d3:10 104d8-104fb:4 10500-10527:6 10530-10563:6 10570-1057a:10 1057c-1058a:10 " +
    "1058c-10592:10 10594-10595:10 10597-105a1:4 105a3-105b1:4 105b3-105b9:4 105bb-105bc:4 105c0-105f3:6 " +
    "10600-10736:6 10740-10755:6 10760-10767:6 10780:4 10781-10782:6 10783-10785:4 10787-107b0:4 " +
    "107b2-107ba:4 10800-10805:6 10808:6 1080a-10835:6 10837-10838:6 1083c:6 1083f-10855:6 10860-10876:6 " +
    "10880-1089e:6 108e0-108f2:6 108f4-108f5:6 10900-10915:6 10920-10939:6 10980-109b7:6 109be-109bf:6 " +
    "10a00:6 10a01-10a03:12 10a05-10a06:12 10a0c-10a0f:12 10a10-10a13:6 10a15-10a17:6 10a19-10a35:6 " +
    "10a38-10a3a:12 10a3f:12 10a56-10a57:9 10a60-10a7c:6 10a80-10a9c:6 10ac0-10ac7:6 10ac9-10ae4:6 " +
    "10ae5-10ae6:12 10b00-10b35:6 10b40-10b55:6 10b60-10b72:6 10b80-10b91:6 10c00-10c48:6 10c80-10cb2:10 " +
    "10cc0-10cf2:4 10d00-10d23:6 10d24-10d27:12 10d30-10d39:5 10d40-10d49:5 10d4a-10d4f:6 10d50-10d65:10 " +
    "10d69-10d6d:12 10d6f:6 10d70-10d85:4 10e80-10ea9:6 10eab-10eac:12 10eb0-10eb1:6 10ec2-10ec4:6 " +
    "10efc-10eff:12 10f00-10f1c:6 10f27:6 10f30-10f45:6 10f46-10f50:12 10f55-10f59:9 10f70-10f81:6 " +
    "10f82-10f85:12 10f86-10f89:9 10fb0-10fc4:6 10fe0-10ff6:6 11000-11002:12 11003-11037:6 11038-11046:12 " +
    "11047-11048:9 11066-1106f:5 11070:12 11071-11072:6 11073-11074:12 11075:6 1107f-11082:12 11083-110af:6 " +
    "110b0-110ba:12 110bd:5 110be-110c1:9 110c2:12 110cd:5 110d0-110e8:6 110f0-110f9:5 11100-11102:12 " +
    "11103-11126:6 11127-11134:12 11136-1113f:5 11141-11143:9 11144:6 11145-11146:12 11147:6 11150-11172:6 " +
    "11173:12 11176:6 11180-11182:12 11183-111b2:6 111b3-111c0:12 111c1-111c4:6 111c5-111c6:9 111c9-111cc:12 " +
    "111cd:9 111ce-111cf:12 111d0-111d9:5 111da:6 111dc:6 111de-111df:9 11200-11211:6 11213-1122b:6 " +
    "1122c-11237:12 11238-11239:9 1123b-1123c:9 1123e:12 1123f-11240:6 11241:12 11280-11286:6 11288:6 " +
    "1128a-1128d:6 1128f-1129d:6 1129f-112a8:6 112a9:9 112b0-112de:6 112df-112ea:12 112f0-112f9:5 " +
    "11300-11303:12 11305-1130c:6 1130f-11310:6 11313-11328:6 1132a-11330:6 11332-11333:6 11335-11339:6 " +
    "1133b-1133c:12 1133d:6 1133e-11344:12 11347-11348:12 1134b-1134d:12 11350:6 11357:12 1135d-11361:6 " +
    "11362-11363:12 11366-1136c:12 11370-11374:12 11380-11389:6 1138b:6 1138e:6 11390-113b5:6 113b7:6 " +
    "113b8-113c0:12 113c2:12 113c5:12 113c7-113ca:12 113cc-113d0:12 113d1:6 113d2:12 113d3:6 113d4-113d5:9 " +
    "113e1-113e2:12 11400-11434:6 11435-11446:12 11447-1144a:6 1144b-1144c:9 11450-11459:5 1145e:12 " +
    "1145f-11461:6 11480-114af:6 114b0-114c3:12 114c4-114c5:6 114c7:6 114d0-114d9:5 11580-115ae:6 " +
    "115af-115b5:12 115b8-115c0:12 115c2-115c3:9 115c9-115d7:9 115d8-115db:6 115dc-115dd:12 11600-1162f:6 " +
    "11630-11640:12 11641-11642:9 11644:6 11650-11659:5 11680-116aa:6 116ab-116b7:12 116b8:6 116c0-116c9:5 " +
    "116d0-116e3:5 11700-1171a:6 1171d-1172b:12 11730-11739:5 1173c-1173e:9 11740-11746:6 11800-1182b:6 " +
    "1182c-1183a:12 118a0-118bf:10 118c0-118df:4 118e0-118e9:5 118ff-11906:6 11909:6 1190c-11913:6 " +
    "11915-11916:6 11918-1192f:6 11930-11935:12 11937-11938:12 1193b-1193e:12 1193f:6 11940:12 11941:6 " +
    "11942-11943:12 11944:9 11946:9 11950-11959:5 119a0-119a7:6 119aa-119d0:6 119d1-119d7:12 119da-119e0:12 " +
    "119e1:6 119e3:6 119e4:12 11a00:6 11a01-11a0a:12 11a0b-11a32:6 11a33-11a39:12 11a3a:6 11a3b-11a3e:12 " +
    "11a42-11a43:9 11a47:12 11a50:6 11a51-11a5b:12 11a5c-11a89:6 11a8a-11a99:12 11a9b-11a9c:9 11a9d:6 " +
    "11ab0-11af8:6 11bc0-11be0:6 11bf0-11bf9:5 11c00-11c08:6 11c0a-11c2e:6 11c2f-11c36:12 11c38-11c3f:12 " +
    "11c40:6 11c41-11c42:9 11c50-11c59:5 11c72-11c8f:6 11c92-11ca7:12 11ca9-11cb6:12 11d00-11d06:6 " +
    "11d08-11d09:6 11d0b-11d30:6 11d31-11d36:12 11d3a:12 11d3c-11d3d:12 11d3f-11d45:12 11d46:6 11d47:12 " +
    "11d50-11d59:5 11d60-11d65:6 11d67-11d68:6 11d6a-11d89:6 11d8a-11d8e:12 11d90-11d91:12 11d93-11d97:12 " +
    "11d98:6 11da0-11da9:5 11ee0-11ef2:6 11ef3-11ef6:12 11ef7-11ef8:9 11f00-11f01:12 11f02:6 11f03:12 " +
    "11f04-11f10:6 11f12-11f33:6 11f34-11f3a:12 11f3e-11f42:12 11f43-11f44:9 11f50-11f59:5 11f5a:12 11fb0:6 " +
    "12000-12399:6 12400-1246e:6 12480-12543:6 12f90-12ff0:6 13000-1342f:6 13430-1343f:3 13440:12 " +
    "13441-13446:6 13447-13455:12 13460-143fa:6 14400-14646:6 16100-1611d:6 1611e-1612f:12 16130-16139:5 " +
    "16800-16a38:6 16a40-16a5e:6 16a60-16a69:5 16a6e-16a6f:9 16a70-16abe:6 16ac0-16ac9:5 16ad0-16aed:6 " +
    "16af0-16af4:12 16af5:9 16b00-16b2f:6 16b30-16b36:12 16b37-16b38:9 16b40-16b43:6 16b44:9 16b50-16b59:5 " +
    "16b63-16b77:6 16b7d-16b8f:6 16d40-16d6c:6 16d6e-16d6f:9 16d70-16d79:5 16e40-16e5f:10 16e60-16e7f:4 " +
    "16e98:9 16f00-16f4a:6 16f4f:12 16f50:6 16f51-16f87:12 16f8f-16f92:12 16f93-16f9f:6 16fe0-16fe1:6 " +
    "16fe3:6 16fe4:12 16ff0-16ff1:12 17000-187f7:6 18800-18cd5:6 18cff-18d08:6 1aff0-1aff3:6 1aff5-1affb:6 " +
    "1affd-1affe:6 1b000-1b122:6 1b132:6 1b150-1b152:6 1b155:6 1b164-1b167:6 1b170-1b2fb:6 1bc00-1bc6a:6 " +
    "1bc70-1bc7c:6 1bc80-1bc88:6 1bc90-1bc99:6 1bc9d-1bc9e:12 1bc9f:9 1bca0-1bca3:3 1ccf0-1ccf9:5 " +
    "1cf00-1cf2d:12 1cf30-1cf46:12 1d165-1d169:12 1d16d-1d172:12 1d173-1d17a:3 1d17b-1d182:12 1d185-1d18b:12 " +
    "1d1aa-1d1ad:12 1d242-1d244:12 1d400-1d419:10 1d41a-1d433:4 1d434-1d44d:10 1d44e-1d454:4 1d456-1d467:4 " +
    "1d468-1d481:10 1d482-1d49b:4 1d49c:10 1d49e-1d49f:10 1d4a2:10 1d4a5-1d4a6:10 1d4a9-1d4ac:10 " +
    "1d4ae-1d4b5:10 1d4b6-1d4b9:4 1d4bb:4 1d4bd-1d4c3:4 1d4c5-1d4cf:4 1d4d0-1d4e9:10 1d4ea-1d503:4 " +
    "1d504-1d505:10 1d507-1d50a:10 1d50d-1d514:10 1d516-1d51c:10 1d51e-1d537:4 1d538-1d539:10 1d53b-1d53e:10 " +
    "1d540-1d544:10 1d546:10 1d54a-1d550:10 1d552-1d56b:4 1d56c-1d585:10 1d586-1d59f:4 1d5a0-1d5b9:10 " +
    "1d5ba-1d5d3:4 1d5d4-1d5ed:10 1d5ee-1d607:4 1d608-1d621:10 1d622-1d63b:4 1d63c-1d655:10 1d656-1d66f:4 " +
    "1d670-1d689:10 1d68a-1d6a5:4 1d6a8-1d6c0:10 1d6c2-1d6da:4 1d6dc-1d6e1:4 1d6e2-1d6fa:10 1d6fc-1d714:4 " +
    "1d716-1d71b:4 1d71c-1d734:10 1d736-1d74e:4 1d750-1d755:4 1d756-1d76e:10 1d770-1d788:4 1d78a-1d78f:4 " +
    "1d790-1d7a8:10 1d7aa-1d7c2:4 1d7c4-1d7c9:4 1d7ca:10 1d7cb:4 1d7ce-1d7ff:5 1da00-1da36:12 1da3b-1da6c:12 " +
    "1da75:12 1da84:12 1da88:9 1da9b-1da9f:12 1daa1-1daaf:12 1df00-1df09:4 1df0a:6 1df0b-1df1e:4 " +
    "1df25-1df2a:4 1e000-1e006:12 1e008-1e018:12 1e01b-1e021:12 1e023-1e024:12 1e026-1e02a:12 1e030-1e06d:4 " +
    "1e08f:12 1e100-1e12c:6 1e130-1e136:12 1e137-1e13d:6 1e140-1e149:5 1e14e:6 1e290-1e2ad:6 1e2ae:12 " +
    "1e2c0-1e2eb:6 1e2ec-1e2ef:12 1e2f0-1e2f9:5 1e4d0-1e4eb:6 1e4ec-1e4ef:12 1e4f0-1e4f9:5 1e5d0-1e5ed:6 " +
    "1e5ee-1e5ef:12 1e5f0:6 1e5f1-1e5fa:5 1e7e0-1e7e6:6 1e7e8-1e7eb:6 1e7ed-1e7ee:6 1e7f0-1e7fe:6 " +
    "1e800-1e8c4:6 1e8d0-1e8d6:12 1e900-1e921:10 1e922-1e943:4 1e944-1e94a:12 1e94b:6 1e950-1e959:5 " +
    "1ee00-1ee03:6 1ee05-1ee1f:6 1ee21-1ee22:6 1ee24:6 1ee27:6 1ee29-1ee32:6 1ee34-1ee37:6 1ee39:6 1ee3b:6 " +
    "1ee42:6 1ee47:6 1ee49:6 1ee4b:6 1ee4d-1ee4f:6 1ee51-1ee52:6 1ee54:6 1ee57:6 1ee59:6 1ee5b:6 1ee5d:6 " +
    "1ee5f:6 1ee61-1ee62:6 1ee64:6 1ee67-1ee6a:6 1ee6c-1ee72:6 1ee74-1ee77:6 1ee79-1ee7c:6 1ee7e:6 " +
    "1ee80-1ee89:6 1ee8b-1ee9b:6 1eea1-1eea3:6 1eea5-1eea9:6 1eeab-1eebb:6 1f130-1f149:10 1f150-1f169:10 " +
    "1f170-1f189:10 1f676-1f678:2 1fbf0-1fbf9:5 20000-2a6df:6 2a700-2b739:6 2b740-2b81d:6 2b820-2cea1:6 " +
    "2ceb0-2ebe0:6 2ebf0-2ee5d:6 2f800-2fa1d:6 30000-3134a:6 31350-323af:6 e0001:3 e0020-e007f:12 " +
    "e0100-e01ef:12"

private const val LOWERCASE_DATA =
    "41-5a:32 c0-d6:32 d8-de:32 100-12e/2:1 130:-199 132-136/2:1 139-147/2:1 14a-176/2:1 178:-121 179-17d/2:1 " +
    "181:210 182-184/2:1 186:206 187:1 189-18a:205 18b:1 18e:79 18f:202 190:203 191:1 193:205 194:207 196:211 " +
    "197:209 198:1 19c:211 19d:213 19f:214 1a0-1a4/2:1 1a6:218 1a7:1 1a9:218 1ac:1 1ae:218 1af:1 1b1-1b2:217 " +
    "1b3-1b5/2:1 1b7:219 1b8:1 1bc:1 1c4:2 1c5:1 1c7:2 1c8:1 1ca:2 1cb-1db/2:1 1de-1ee/2:1 1f1:2 1f2-1f4/2:1 " +
    "1f6:-97 1f7:-56 1f8-21e/2:1 220:-130 222-232/2:1 23a:10795 23b:1 23d:-163 23e:10792 241:1 243:-195 " +
    "244:69 245:71 246-24e/2:1 370-372/2:1 376:1 37f:116 386:38 388-38a:37 38c:64 38e-38f:63 391-3a1:32 " +
    "3a3-3ab:32 3cf:8 3d8-3ee/2:1 3f4:-60 3f7:1 3f9:-7 3fa:1 3fd-3ff:-130 400-40f:80 410-42f:32 460-480/2:1 " +
    "48a-4be/2:1 4c0:15 4c1-4cd/2:1 4d0-52e/2:1 531-556:48 10a0-10c5:7264 10c7:7264 10cd:7264 13a0-13ef:38864 " +
    "13f0-13f5:8 1c89:1 1c90-1cba:-3008 1cbd-1cbf:-3008 1e00-1e94/2:1 1e9e:-7615 1ea0-1efe/2:1 1f08-1f0f:-8 " +
    "1f18-1f1d:-8 1f28-1f2f:-8 1f38-1f3f:-8 1f48-1f4d:-8 1f59-1f5f/2:-8 1f68-1f6f:-8 1f88-1f8f:-8 " +
    "1f98-1f9f:-8 1fa8-1faf:-8 1fb8-1fb9:-8 1fba-1fbb:-74 1fbc:-9 1fc8-1fcb:-86 1fcc:-9 1fd8-1fd9:-8 " +
    "1fda-1fdb:-100 1fe8-1fe9:-8 1fea-1feb:-112 1fec:-7 1ff8-1ff9:-128 1ffa-1ffb:-126 1ffc:-9 2126:-7517 " +
    "212a:-8383 212b:-8262 2132:28 2160-216f:16 2183:1 24b6-24cf:26 2c00-2c2f:48 2c60:1 2c62:-10743 " +
    "2c63:-3814 2c64:-10727 2c67-2c6b/2:1 2c6d:-10780 2c6e:-10749 2c6f:-10783 2c70:-10782 2c72:1 2c75:1 " +
    "2c7e-2c7f:-10815 2c80-2ce2/2:1 2ceb-2ced/2:1 2cf2:1 a640-a66c/2:1 a680-a69a/2:1 a722-a72e/2:1 " +
    "a732-a76e/2:1 a779-a77b/2:1 a77d:-35332 a77e-a786/2:1 a78b:1 a78d:-42280 a790-a792/2:1 a796-a7a8/2:1 " +
    "a7aa:-42308 a7ab:-42319 a7ac:-42315 a7ad:-42305 a7ae:-42308 a7b0:-42258 a7b1:-42282 a7b2:-42261 a7b3:928 " +
    "a7b4-a7c2/2:1 a7c4:-48 a7c5:-42307 a7c6:-35384 a7c7-a7c9/2:1 a7cb:-42343 a7cc:1 a7d0:1 a7d6-a7da/2:1 " +
    "a7dc:-42561 a7f5:1 ff21-ff3a:32 10400-10427:40 104b0-104d3:40 10570-1057a:39 1057c-1058a:39 " +
    "1058c-10592:39 10594-10595:39 10c80-10cb2:64 10d50-10d65:32 118a0-118bf:32 16e40-16e5f:32 1e900-1e921:34"

private const val SIMPLE_CASED_DATA =
    "41-5a 61-7a b5 c0-d6 d8-f6 f8-12f 131-1ba 1bc-1bf 1c4-293 295-2af 370-373 376-377 37b-37d 37f 386-388/2 " +
    "389-38a 38c-38e/2 38f-3a1 3a3-3f5 3f7-481 48a-52f 531-556 560-588 10a0-10c5 10c7 10cd 10d0-10fa " +
    "10fd-10ff 13a0-13f5 13f8-13fd 1c80-1c8a 1c90-1cba 1cbd-1cbf 1d00-1d2b 1d6b-1d77 1d79-1d9a 1e00-1f15 " +
    "1f18-1f1d 1f20-1f45 1f48-1f4d 1f50-1f57 1f59-1f5f/2 1f60-1f7d 1f80-1fb4 1fb6-1fbc 1fbe 1fc2-1fc4 " +
    "1fc6-1fcc 1fd0-1fd3 1fd6-1fdb 1fe0-1fec 1ff2-1ff4 1ff6-1ffc 2102 2107 210a-2113 2115 2119-211d " +
    "2124-212a/2 212b-212d 212f-2134 2139 213c-213f 2145-2149 214e 2183-2184 2c00-2c7b 2c7e-2ce4 2ceb-2cee " +
    "2cf2-2cf3 2d00-2d25 2d27 2d2d a640-a66d a680-a69b a722-a76f a771-a787 a78b-a78e a790-a7cd a7d0-a7d1 " +
    "a7d3-a7d5/2 a7d6-a7dc a7f5-a7f6 a7fa ab30-ab5a ab60-ab68 ab70-abbf fb00-fb06 fb13-fb17 ff21-ff3a " +
    "ff41-ff5a"

private const val ICU_CASED_DATA =
    "41-5a 61-7a aa b5 ba c0-d6 d8-f6 f8-1ba 1bc-1bf 1c4-293 295-2af 370-373 376-377 37b-37d 37f 386-388/2 " +
    "389-38a 38c-38e/2 38f-3a1 3a3-3f5 3f7-481 48a-52f 531-556 560-588 10a0-10c5 10c7 10cd 10d0-10fa " +
    "10fd-10ff 13a0-13f5 13f8-13fd 1c80-1c8a 1c90-1cba 1cbd-1cbf 1d00-1d2b 1d6b-1d77 1d79-1d9a 1e00-1f15 " +
    "1f18-1f1d 1f20-1f45 1f48-1f4d 1f50-1f57 1f59-1f5f/2 1f60-1f7d 1f80-1fb4 1fb6-1fbc 1fbe 1fc2-1fc4 " +
    "1fc6-1fcc 1fd0-1fd3 1fd6-1fdb 1fe0-1fec 1ff2-1ff4 1ff6-1ffc 2102 2107 210a-2113 2115 2119-211d " +
    "2124-212a/2 212b-212d 212f-2134 2139 213c-213f 2145-2149 214e 2160-217f 2183-2184 24b6-24e9 2c00-2c7b " +
    "2c7e-2ce4 2ceb-2cee 2cf2-2cf3 2d00-2d25 2d27 2d2d a640-a66d a680-a69b a722-a76f a771-a787 a78b-a78e " +
    "a790-a7cd a7d0-a7d1 a7d3-a7d5/2 a7d6-a7dc a7f5-a7f6 a7fa ab30-ab5a ab60-ab68 ab70-abbf fb00-fb06 " +
    "fb13-fb17 ff21-ff3a ff41-ff5a 10400-1044f 104b0-104d3 104d8-104fb 10570-1057a 1057c-1058a 1058c-10592 " +
    "10594-10595 10597-105a1 105a3-105b1 105b3-105b9 105bb-105bc 10c80-10cb2 10cc0-10cf2 10d50-10d65 " +
    "10d70-10d85 118a0-118df 16e40-16e7f 1d400-1d454 1d456-1d49c 1d49e-1d49f 1d4a2 1d4a5-1d4a6 1d4a9-1d4ac " +
    "1d4ae-1d4b9 1d4bb-1d4bd/2 1d4be-1d4c3 1d4c5-1d505 1d507-1d50a 1d50d-1d514 1d516-1d51c 1d51e-1d539 " +
    "1d53b-1d53e 1d540-1d544 1d546 1d54a-1d550 1d552-1d6a5 1d6a8-1d6c0 1d6c2-1d6da 1d6dc-1d6fa 1d6fc-1d714 " +
    "1d716-1d734 1d736-1d74e 1d750-1d76e 1d770-1d788 1d78a-1d7a8 1d7aa-1d7c2 1d7c4-1d7cb 1df00-1df09 " +
    "1df0b-1df1e 1df25-1df2a 1e900-1e943 1f130-1f149 1f150-1f169 1f170-1f189"

private const val ICU_CASE_IGNORABLE_DATA =
    "27 2e 3a 5e-60/2 a8 ad-af/2 b4 b7-b8 2b0-36f 374-375 37a 384-385 387 483-489 559 55f 591-5bd 5bf-5c1/2 " +
    "5c2-5c4/2 5c5-5c7/2 5f4 600-605 610-61a 61c 640 64b-65f 670 6d6-6dd 6df-6e8 6ea-6ed 70f-711/2 730-74a " +
    "7a6-7b0 7eb-7f5 7fa 7fd 816-82d 859-85b 888 890-891 897-89f 8c9-902 93a-93c/2 941-948 94d 951-957 " +
    "962-963 971 981 9bc 9c1-9c4 9cd 9e2-9e3 9fe a01-a02 a3c a41-a42 a47-a48 a4b-a4d a51 a70-a71 a75 a81-a82 " +
    "abc ac1-ac5 ac7-ac8 acd ae2-ae3 afa-aff b01 b3c b3f-b41/2 b42-b44 b4d b55-b56 b62-b63 b82 bc0 bcd c00 " +
    "c04 c3c-c3e/2 c3f-c40 c46-c48 c4a-c4d c55-c56 c62-c63 c81 cbc cbf cc6 ccc-ccd ce2-ce3 d00-d01 d3b-d3c " +
    "d41-d44 d4d d62-d63 d81 dca dd2-dd4 dd6 e31 e34-e3a e46-e4e eb1 eb4-ebc ec6-ec8/2 ec9-ece f18-f19 " +
    "f35-f39/2 f71-f7e f80-f84 f86-f87 f8d-f97 f99-fbc fc6 102d-1030 1032-1037 1039-103a 103d-103e 1058-1059 " +
    "105e-1060 1071-1074 1082 1085-1086 108d 109d 10fc 135d-135f 1712-1714 1732-1733 1752-1753 1772-1773 " +
    "17b4-17b5 17b7-17bd 17c6 17c9-17d3 17d7 17dd 180b-180f 1843 1885-1886 18a9 1920-1922 1927-1928 1932 " +
    "1939-193b 1a17-1a18 1a1b 1a56-1a58/2 1a59-1a5e 1a60-1a62/2 1a65-1a6c 1a73-1a7c 1a7f 1aa7 1ab0-1ace " +
    "1b00-1b03 1b34-1b36/2 1b37-1b3a 1b3c 1b42 1b6b-1b73 1b80-1b81 1ba2-1ba5 1ba8-1ba9 1bab-1bad 1be6-1be8/2 " +
    "1be9 1bed-1bef/2 1bf0-1bf1 1c2c-1c33 1c36-1c37 1c78-1c7d 1cd0-1cd2 1cd4-1ce0 1ce2-1ce8 1ced 1cf4 " +
    "1cf8-1cf9 1d2c-1d6a 1d78 1d9b-1dff 1fbd-1fbf/2 1fc0-1fc1 1fcd-1fcf 1fdd-1fdf 1fed-1fef 1ffd-1ffe " +
    "200b-200f 2018-2019 2024 2027 202a-202e 2060-2064 2066-206f 2071 207f 2090-209c 20d0-20f0 2c7c-2c7d " +
    "2cef-2cf1 2d6f 2d7f 2de0-2dff 2e2f 3005 302a-302d 3031-3035 303b 3099-309e 30fc-30fe a015 a4f8-a4fd a60c " +
    "a66f-a672 a674-a67d a67f a69c-a69f a6f0-a6f1 a700-a721 a770 a788-a78a a7f2-a7f4 a7f8-a7f9 a802 a806 a80b " +
    "a825-a826 a82c a8c4-a8c5 a8e0-a8f1 a8ff a926-a92d a947-a951 a980-a982 a9b3 a9b6-a9b9 a9bc-a9bd a9cf " +
    "a9e5-a9e6 aa29-aa2e aa31-aa32 aa35-aa36 aa43 aa4c aa70 aa7c aab0-aab2/2 aab3-aab4 aab7-aab8 aabe-aabf " +
    "aac1 aadd aaec-aaed aaf3-aaf4 aaf6 ab5b-ab5f ab69-ab6b abe5 abe8 abed fb1e fbb2-fbc2 fe00-fe0f fe13 " +
    "fe20-fe2f fe52 fe55 feff ff07 ff0e ff1a ff3e-ff40/2 ff70 ff9e-ff9f ffe3 fff9-fffb 101fd 102e0 " +
    "10376-1037a 10780-10785 10787-107b0 107b2-107ba 10a01-10a03 10a05-10a06 10a0c-10a0f 10a38-10a3a 10a3f " +
    "10ae5-10ae6 10d24-10d27 10d4e 10d69-10d6d 10d6f 10eab-10eac 10efc-10eff 10f46-10f50 10f82-10f85 11001 " +
    "11038-11046 11070 11073-11074 1107f-11081 110b3-110b6 110b9-110ba 110bd 110c2 110cd 11100-11102 " +
    "11127-1112b 1112d-11134 11173 11180-11181 111b6-111be 111c9-111cc 111cf 1122f-11231 11234-11236/2 11237 " +
    "1123e 11241 112df 112e3-112ea 11300-11301 1133b-1133c 11340 11366-1136c 11370-11374 113bb-113c0 " +
    "113ce-113d2/2 113e1-113e2 11438-1143f 11442-11444 11446 1145e 114b3-114b8 114ba 114bf-114c0 114c2-114c3 " +
    "115b2-115b5 115bc-115bd 115bf-115c0 115dc-115dd 11633-1163a 1163d-1163f/2 11640 116ab-116ad/2 " +
    "116b0-116b5 116b7 1171d-1171f/2 11722-11725 11727-1172b 1182f-11837 11839-1183a 1193b-1193c 1193e 11943 " +
    "119d4-119d7 119da-119db 119e0 11a01-11a0a 11a33-11a38 11a3b-11a3e 11a47 11a51-11a56 11a59-11a5b " +
    "11a8a-11a96 11a98-11a99 11c30-11c36 11c38-11c3d 11c3f 11c92-11ca7 11caa-11cb0 11cb2-11cb3 11cb5-11cb6 " +
    "11d31-11d36 11d3a-11d3c/2 11d3d-11d3f/2 11d40-11d45 11d47 11d90-11d91 11d95-11d97/2 11ef3-11ef4 " +
    "11f00-11f01 11f36-11f3a 11f40-11f42/2 11f5a 13430-13440 13447-13455 1611e-16129 1612d-1612f 16af0-16af4 " +
    "16b30-16b36 16b40-16b43 16d40-16d42 16d6b-16d6c 16f4f 16f8f-16f9f 16fe0-16fe1 16fe3-16fe4 1aff0-1aff3 " +
    "1aff5-1affb 1affd-1affe 1bc9d-1bc9e 1bca0-1bca3 1cf00-1cf2d 1cf30-1cf46 1d167-1d169 1d173-1d182 " +
    "1d185-1d18b 1d1aa-1d1ad 1d242-1d244 1da00-1da36 1da3b-1da6c 1da75 1da84 1da9b-1da9f 1daa1-1daaf " +
    "1e000-1e006 1e008-1e018 1e01b-1e021 1e023-1e024 1e026-1e02a 1e030-1e06d 1e08f 1e130-1e13d 1e2ae " +
    "1e2ec-1e2ef 1e4eb-1e4ef 1e5ee-1e5ef 1e8d0-1e8d6 1e944-1e94b 1f3fb-1f3ff e0001 e0020-e007f e0100-e01ef"
