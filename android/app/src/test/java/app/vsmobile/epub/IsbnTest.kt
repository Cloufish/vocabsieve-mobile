package app.vsmobile.epub

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class IsbnTest {
    @Test fun anIsbn13IsKeptWithoutHyphensSpacesOrUrn() {
        assertEquals("9780306406157", isbn13("978-0-306-40615-7"))
        assertEquals("9780451524935", isbn13("urn:isbn:978 0451524935"))
        assertEquals("9780451524935", isbn13("ISBN: 9780451524935"))
    }

    @Test fun anIsbn10BecomesItsIsbn13() {
        assertEquals("9780306406157", isbn13("0-306-40615-2"))
        assertEquals("9780804429573", isbn13("0-8044-2957-x"))
    }

    @Test fun aWrongCheckDigitAUuidOrOtherNumbersAreNoIsbn() {
        assertNull(isbn13("9780306406158"))
        assertNull(isbn13("0306406153"))
        assertNull(isbn13("urn:uuid:12345678-1234-1234-1234-123456789012"))
        assertNull(isbn13("1234567890123"))
        assertNull(isbn13(""))
    }
}
