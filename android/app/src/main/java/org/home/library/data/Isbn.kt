package org.home.library.data

/** A normalised ISBN. [isbn10] is null for 979-prefixed ISBNs, which have no ISBN-10 form. */
data class IsbnNumber(val isbn13: String, val isbn10: String?)

/** ISBN-10/13 and UPC-A check digits and normalisation (see `spec/test-vectors/isbn.json`). */
object Isbn {
    private val separators = Regex("[\\s-]")
    private val thirteenDigits = Regex("\\d{13}")
    private val tenChars = Regex("\\d{9}[\\dX]")
    private val twelveDigits = Regex("\\d{12}")

    /**
     * Parses user or scanner input such as "978-0-262-03384-8" or "080442957x".
     * Spaces and hyphens are ignored; anything else must be digits (plus a
     * final X for ISBN-10). Only Bookland (978/979) EAN-13 codes are ISBNs.
     */
    fun normalize(input: String): IsbnNumber? {
        val s = separators.replace(input, "").uppercase()
        return when {
            s.length == 13 && isValidIsbn13(s) -> IsbnNumber(s, if (s.startsWith("978")) toIsbn10(s) else null)
            s.length == 10 && isValidIsbn10(s) -> IsbnNumber(fromIsbn10(s), s)
            else -> null
        }
    }

    fun isValidIsbn13(s: String): Boolean =
        isValidEan13(s) && (s.startsWith("978") || s.startsWith("979"))

    /** EAN-13 check digit only, without the Bookland prefix requirement. */
    fun isValidEan13(s: String): Boolean = thirteenDigits.matches(s) && ean13Check(s) == s[12].digitToInt()

    fun isValidIsbn10(s: String): Boolean = tenChars.matches(s) && isbn10Check(s) == s[9]

    fun isValidUpcA(s: String): Boolean {
        if (!twelveDigits.matches(s)) return false
        val sum = (0 until 11).sumOf { i -> s[i].digitToInt() * if (i % 2 == 0) 3 else 1 }
        return (10 - sum % 10) % 10 == s[11].digitToInt()
    }

    private fun ean13Check(s: String): Int {
        val sum = (0 until 12).sumOf { i -> s[i].digitToInt() * if (i % 2 == 0) 1 else 3 }
        return (10 - sum % 10) % 10
    }

    private fun isbn10Check(s: String): Char {
        val sum = (0 until 9).sumOf { i -> s[i].digitToInt() * (10 - i) }
        val r = (11 - sum % 11) % 11
        return if (r == 10) 'X' else '0' + r
    }

    private fun toIsbn10(isbn13: String): String {
        val body = isbn13.substring(3, 12)
        return body + isbn10Check(body)
    }

    private fun fromIsbn10(isbn10: String): String {
        val body = "978" + isbn10.substring(0, 9)
        return body + ean13Check(body)
    }
}
