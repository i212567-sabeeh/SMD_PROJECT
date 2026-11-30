package com.leaguex.app.start

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ValidationTest {

    @Test
    fun codesIgnoreSpaces() {
        assertEquals("123456", Validation.code("123 456"))
        assertEquals("12345678", Validation.code(" 1234 5678 "))
    }

    @Test
    fun codesAreSixToTenDigits() {
        assertNull(Validation.code("12345"))
        assertNull(Validation.code("12345678901"))
        assertNull(Validation.code("12a456"))
        assertNull(Validation.code(""))
        assertEquals("1234567890", Validation.code("1234567890"))
    }

    /** An Urdu or Arabic keyboard types its own digits; the server only knows 0 to 9. */
    @Test
    fun urduAndArabicDigitsBecomeTheDigitsTheServerExpects() {
        assertEquals("123456", Validation.code("۱۲۳۴۵۶"))
        assertEquals("123456", Validation.code("١٢٣ ٤٥٦"))
    }

    @Test
    fun passwordsHaveAtLeastEightCharacters() {
        assertFalse(Validation.password("short"))
        assertFalse(Validation.password("1234567"))
        assertTrue(Validation.password("12345678"))
    }

    @Test
    fun emails() {
        assertTrue(Validation.email("a@b.co"))
        assertTrue(Validation.email(" usman.tariq@example.com "))
        assertFalse(Validation.email("a@b"))
        assertFalse(Validation.email(""))
        assertFalse(Validation.email("a b@c.com"))
    }

    @Test
    fun namesAreOneToSixtyCharactersInAnyScript() {
        assertTrue(Validation.name("عثمان طارق"))
        assertTrue(Validation.name("Usman Tariq"))
        assertFalse(Validation.name("   "))
        assertFalse(Validation.name("x".repeat(61)))
    }
}
