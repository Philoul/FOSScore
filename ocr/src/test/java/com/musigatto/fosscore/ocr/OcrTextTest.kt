package com.musigatto.fosscore.ocr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OcrTextTest {

    /** A measure number, or the beats of a tempo mark: the letters a digit is often read as are taken back. */
    @Test
    fun digitsReadAsLettersAreDigits() {
        assertEquals("70", OcrText.clean("7O", TextKind.DIGITS))
        assertEquals("112", OcrText.clean("l|2", TextKind.DIGITS))
        assertEquals("58", OcrText.clean(" S8. ", TextKind.DIGITS))
        assertNull(OcrText.clean("abc", TextKind.DIGITS))
    }

    @Test
    fun aLineIsTrimmedAndItsSpacesCollapsed() {
        assertEquals("Allegro ma non troppo", OcrText.clean("  Allegro   ma non\ttroppo \n", TextKind.LINE))
        assertNull(OcrText.clean(" \n ", TextKind.LINE))
    }

    /** An ending's number as the score reader wants it: "1, 2." from "1. 2.", "1.2.", "1,2"; "4." from "4". */
    @Test
    fun anEndingsNumbersAreWrittenTheUsualWay() {
        assertEquals("1, 2.", OcrText.endingNumbers("1. 2."))
        assertEquals("1, 2.", OcrText.endingNumbers("1.2."))
        assertEquals("3.", OcrText.endingNumbers("3"))
        assertEquals("4.", OcrText.endingNumbers(" 4."))
        assertNull(OcrText.endingNumbers("To Coda"))
    }

    /** "= 70" after a note symbol: the number read whatever the spaces, and its digits taken back. */
    @Test
    fun theBeatsOfATempoMarkAreRead() {
        assertEquals(70, OcrText.perMinute("= 70"))
        assertEquals(70, OcrText.perMinute("=7O"))
        assertEquals(126, OcrText.perMinute("J = c. 126"))
        assertNull(OcrText.perMinute("Allegro"))
        assertNull(OcrText.perMinute("= 7"))
    }

    /**
     * The text is read in the device's language and English, not in the four shipped at once:
     * each language read takes its time, and on the Tab 3 reading a page's text took 15 to 30 s
     * (2026-12-06). French and English read the maintainer's scores as well, a third faster.
     */
    @Test
    fun theTextIsReadInTheDevicesLanguageAndEnglish() {
        assertEquals("fra+eng", OcrText.languagesFor("fr"))
        assertEquals("ita+eng", OcrText.languagesFor("it"))
        assertEquals("deu+eng", OcrText.languagesFor("de"))
        assertEquals("eng", OcrText.languagesFor("en"))
        // a language not shipped: all of them, as before
        assertEquals("eng+fra+ita+deu", OcrText.languagesFor("es"))
    }
}
