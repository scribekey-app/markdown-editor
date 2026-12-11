package app.scribekey.markdown

// What a plain word in frontmatter reads as (FrontmatterProperties.kt): a checkbox, an empty value,
// a number, a date, a date with a time, or text.

internal fun typedPlain(plain: PropertyValue.Text): PropertyValue {
    val written = plain.text
    val range = plain.range
    return when {
        written in TRUE_WORDS -> PropertyValue.Checkbox(true, written, range)
        written in FALSE_WORDS -> PropertyValue.Checkbox(false, written, range)
        written in NULL_WORDS -> PropertyValue.Empty(range)
        isYamlNumber(written) -> PropertyValue.Number(written, range)
        else -> readDate(written, range) ?: plain
    }
}

private val TRUE_WORDS = setOf("true", "True", "TRUE")
private val FALSE_WORDS = setOf("false", "False", "FALSE")
private val NULL_WORDS = setOf("null", "Null", "NULL", "~")

internal fun Char.isAsciiDigit(): Boolean = this in '0'..'9'

/** YAML 1.2's decimal numbers: an optional sign, digits with an optional fraction, an optional exponent. */
private fun isYamlNumber(written: String): Boolean {
    val wholeStart = signEnd(written, 0)
    val wholeEnd = digitsEnd(written, wholeStart)
    val fractionEnd = if (written.getOrNull(wholeEnd) == '.') digitsEnd(written, wholeEnd + 1) else wholeEnd
    val hasDigit = (wholeStart until fractionEnd).any { written[it].isAsciiDigit() }
    val exponent = written.getOrNull(fractionEnd) == 'e' || written.getOrNull(fractionEnd) == 'E'
    val end = if (exponent) exponentEnd(written, fractionEnd + 1) else fractionEnd
    return hasDigit && end == written.length
}

private fun signEnd(written: String, from: Int): Int =
    if (written.getOrNull(from) == '-' || written.getOrNull(from) == '+') from + 1 else from

private fun digitsEnd(written: String, from: Int): Int {
    var at = from
    while (at < written.length && written[at].isAsciiDigit()) at++
    return at
}

/** Where an exponent's digits end, or -1 when it has none. */
private fun exponentEnd(written: String, from: Int): Int {
    val digitsStart = signEnd(written, from)
    return digitsEnd(written, digitsStart).takeIf { it > digitsStart } ?: -1
}

/** A date, a date with a minute, and a date with a second; `d` is an ASCII digit. */
private val DATE_SHAPES = listOf("dddd-dd-dd", "dddd-dd-ddTdd:dd", "dddd-dd-ddTdd:dd:dd")
private const val DATE_PARTS = 3
private const val MONTHS = 12
private const val HOURS = 24
private const val MINUTES = 60

/** `2024-11-01`, `2024-11-01T08:50` or `2024-11-01T08:50:00`, each part in range. */
private fun readDate(written: String, range: SourceRange): PropertyValue? {
    val parts = written.takeIf { DATE_SHAPES.any { shape -> fits(written, shape) } }
        ?.split('-', 'T', ':')?.map(String::toInt) ?: return null
    val (year, month, day) = parts
    val date = PropertyValue.Date(year, month, day, range)
        .takeIf { month in 1..MONTHS && day in 1..daysIn(year, month) }
    val time = parts.drop(DATE_PARTS)
    return if (date == null || time.isEmpty()) date else dateTime(date, time, range)
}

private fun dateTime(date: PropertyValue.Date, time: List<Int>, range: SourceRange): PropertyValue.DateTime? {
    val (hour, minute) = time
    val second = time.getOrNull(2)
    return PropertyValue.DateTime(date, hour, minute, second, range)
        .takeIf { hour < HOURS && minute < MINUTES && (second ?: 0) < MINUTES }
}

/** [text] follows [shape] exactly, where `d` is an ASCII digit and anything else is itself. */
private fun fits(text: String, shape: String): Boolean =
    text.length == shape.length &&
        shape.indices.all { if (shape[it] == 'd') text[it].isAsciiDigit() else text[it] == shape[it] }

private const val FEBRUARY = 2
private const val APRIL = 4
private const val JUNE = 6
private const val SEPTEMBER = 9
private const val NOVEMBER = 11
private const val FEBRUARY_DAYS = 28
private const val SHORT_MONTH_DAYS = 30
private const val LONG_MONTH_DAYS = 31
private const val LEAP_EVERY = 4
private const val CENTURY = 100
private const val LEAP_CENTURY = 400

private fun daysIn(year: Int, month: Int): Int = when (month) {
    FEBRUARY -> if (isLeap(year)) FEBRUARY_DAYS + 1 else FEBRUARY_DAYS
    APRIL, JUNE, SEPTEMBER, NOVEMBER -> SHORT_MONTH_DAYS
    else -> LONG_MONTH_DAYS
}

private fun isLeap(year: Int): Boolean = (year % LEAP_EVERY == 0 && year % CENTURY != 0) || year % LEAP_CENTURY == 0
