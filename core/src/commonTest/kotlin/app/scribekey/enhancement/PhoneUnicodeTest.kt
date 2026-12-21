package app.scribekey.enhancement

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PhoneUnicodeTest {
    @Test
    fun `isLetter classifies ASCII non-ASCII and supplementary letters`() {
        assertTrue(PhoneUnicode.isLetter('A'.code))
        assertTrue(PhoneUnicode.isLetter('z'.code))
        assertTrue(PhoneUnicode.isLetter('é'.code))
        assertTrue(PhoneUnicode.isLetter('Ω'.code))
        assertTrue(PhoneUnicode.isLetter('Ж'.code))
        assertTrue(PhoneUnicode.isLetter('漢'.code))
        assertTrue(PhoneUnicode.isLetter(0x1D400)) // MATHEMATICAL BOLD CAPITAL A
        assertTrue(PhoneUnicode.isLetter(0x20000)) // CJK UNIFIED IDEOGRAPH-20000

        assertFalse(PhoneUnicode.isLetter('0'.code))
        assertFalse(PhoneUnicode.isLetter('_'.code))
        assertFalse(PhoneUnicode.isLetter(' '.code))
        assertFalse(PhoneUnicode.isLetter(0x0301)) // COMBINING ACUTE ACCENT
        assertFalse(PhoneUnicode.isLetter(0x1F600)) // GRINNING FACE
        assertFalse(PhoneUnicode.isLetter(-1))
    }

    @Test
    fun `isDecimalDigit matches Nd across scripts and excludes other numbers`() {
        for (c in '0'..'9') {
            assertTrue(PhoneUnicode.isDecimalDigit(c.code), "ASCII $c")
        }
        assertTrue(PhoneUnicode.isDecimalDigit(0x0660)) // ARABIC-INDIC DIGIT ZERO
        assertTrue(PhoneUnicode.isDecimalDigit(0x0966)) // DEVANAGARI DIGIT ZERO
        assertTrue(PhoneUnicode.isDecimalDigit(0xFF19)) // FULLWIDTH DIGIT NINE
        assertTrue(PhoneUnicode.isDecimalDigit(0x1D7CE)) // MATHEMATICAL BOLD DIGIT ZERO

        assertFalse(PhoneUnicode.isDecimalDigit(0x00B2)) // SUPERSCRIPT TWO (No)
        assertFalse(PhoneUnicode.isDecimalDigit(0x2160)) // ROMAN NUMERAL ONE (Nl)
        assertFalse(PhoneUnicode.isDecimalDigit('a'.code))
        assertFalse(PhoneUnicode.isDecimalDigit(-1))
    }

    @Test
    fun `isWordChar includes letters digits connectors marks and joiners`() {
        assertTrue(PhoneUnicode.isWordChar('A'.code))
        assertTrue(PhoneUnicode.isWordChar('9'.code))
        assertTrue(PhoneUnicode.isWordChar('_'.code))
        assertTrue(PhoneUnicode.isWordChar('é'.code))
        assertTrue(PhoneUnicode.isWordChar(0x0301)) // COMBINING ACUTE ACCENT
        assertTrue(PhoneUnicode.isWordChar(0x200C)) // ZERO WIDTH NON-JOINER
        assertTrue(PhoneUnicode.isWordChar(0x200D)) // ZERO WIDTH JOINER
        assertTrue(PhoneUnicode.isWordChar(0x203F)) // UNDERTIE (connector punctuation)
        assertTrue(PhoneUnicode.isWordChar(0x1D400)) // MATHEMATICAL BOLD CAPITAL A
        assertTrue(PhoneUnicode.isWordChar(0x1D7CE)) // MATHEMATICAL BOLD DIGIT ZERO

        assertFalse(PhoneUnicode.isWordChar('-'.code))
        assertFalse(PhoneUnicode.isWordChar('.'.code))
        assertFalse(PhoneUnicode.isWordChar(' '.code))
        assertFalse(PhoneUnicode.isWordChar(0x1F600)) // GRINNING FACE
    }

    @Test
    fun `isWhitespace matches the phone Char isWhitespace set`() {
        val whitespaceChars = listOf(
            '\t', '\n', '\u000B', '\u000C', '\r', ' ', '\u001C', '\u001F',
            '\u00A0', '\u1680', '\u180E', '\u2000', '\u2028', '\u202F', '\u205F', '\u3000',
        )
        for (c in whitespaceChars) {
            assertTrue(PhoneUnicode.isWhitespace(c), "U+${c.code.toString(16)}")
        }
        assertFalse(PhoneUnicode.isWhitespace('\u0085')) // NEL is not in phone Char.isWhitespace()
        assertFalse(PhoneUnicode.isWhitespace('\u200B')) // ZERO WIDTH SPACE
        assertFalse(PhoneUnicode.isWhitespace('a'))
    }

    @Test
    fun `codePointAt and codePointBefore decode BMP surrogate pairs and lone surrogates`() {
        val emoji = "\uD83D\uDE00" // U+1F600 GRINNING FACE
        val mathA = "\uD835\uDC00" // U+1D400 MATHEMATICAL BOLD CAPITAL A
        val text = "a${emoji}b$mathA"

        assertEquals('a'.code, PhoneUnicode.codePointAt(text, 0))
        assertEquals(0x1F600, PhoneUnicode.codePointAt(text, 1))
        assertEquals(0xDE00, PhoneUnicode.codePointAt(text, 2)) // low surrogate read directly
        assertEquals('b'.code, PhoneUnicode.codePointAt(text, 3))
        assertEquals(0x1D400, PhoneUnicode.codePointAt(text, 4))

        assertEquals('a'.code, PhoneUnicode.codePointBefore(text, 1))
        assertEquals(0x1F600, PhoneUnicode.codePointBefore(text, 3))
        assertEquals('b'.code, PhoneUnicode.codePointBefore(text, 4))
        assertEquals(0x1D400, PhoneUnicode.codePointBefore(text, 6))

        // Lone surrogates and reversed surrogate pairs stay as their UTF-16 code units
        val loneHighEnd = "x\uD83D"
        assertEquals(0xD83D, PhoneUnicode.codePointAt(loneHighEnd, 1))
        assertEquals(0xD83D, PhoneUnicode.codePointBefore(loneHighEnd, 2))

        val loneHighFollowedByBmp = "\uD83Da"
        assertEquals(0xD83D, PhoneUnicode.codePointAt(loneHighFollowedByBmp, 0))
        assertEquals('a'.code, PhoneUnicode.codePointBefore(loneHighFollowedByBmp, 2))

        val loneLowStart = "\uDE00y"
        assertEquals(0xDE00, PhoneUnicode.codePointAt(loneLowStart, 0))
        assertEquals(0xDE00, PhoneUnicode.codePointBefore(loneLowStart, 1))

        val reversed = "\uDE00\uD83D"
        assertEquals(0xDE00, PhoneUnicode.codePointAt(reversed, 0))
        assertEquals(0xD83D, PhoneUnicode.codePointBefore(reversed, 2))
    }

    @Test
    fun `charCount returns 1 for BMP and 2 for supplementary code points`() {
        assertEquals(1, PhoneUnicode.charCount('a'.code))
        assertEquals(1, PhoneUnicode.charCount(0xD83D))
        assertEquals(1, PhoneUnicode.charCount(0xFFFF))
        assertEquals(2, PhoneUnicode.charCount(0x10000))
        assertEquals(2, PhoneUnicode.charCount(0x1F600))
        assertEquals(2, PhoneUnicode.charCount(0x10FFFF))
    }
}
