package com.proprock.migbuddy.diagnostics

import org.junit.Assert.assertEquals
import org.junit.Test

class WindowInputTest {
    @Test fun acceptsWholePositiveSecondsUpToTheMaximum() {
        assertEquals(WindowInput.Valid(10), parseWindowSeconds("10"))
        assertEquals(WindowInput.Valid(12), parseWindowSeconds(" 12 "))
        assertEquals(WindowInput.Valid(MAX_WINDOW_SECONDS), parseWindowSeconds(MAX_WINDOW_SECONDS.toString()))
    }

    @Test fun rejectsEmptyNonpositiveMalformedAndOverflowingInput() {
        assertEquals(WindowInput.Empty, parseWindowSeconds(""))
        assertEquals(WindowInput.Empty, parseWindowSeconds("  "))
        assertEquals(WindowInput.NotPositive, parseWindowSeconds("0"))
        assertEquals(WindowInput.NotPositive, parseWindowSeconds("-5"))
        assertEquals(WindowInput.NotANumber, parseWindowSeconds("1.5"))
        assertEquals(WindowInput.NotANumber, parseWindowSeconds("ten"))
        assertEquals(WindowInput.TooLarge, parseWindowSeconds((MAX_WINDOW_SECONDS + 1).toString()))
        assertEquals(WindowInput.TooLarge, parseWindowSeconds("99999999999999999999999"))
    }
}
