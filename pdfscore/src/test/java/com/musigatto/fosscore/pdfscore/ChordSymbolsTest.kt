package com.musigatto.fosscore.pdfscore

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChordSymbolsTest {
    /** A chord symbol's root, its kind as written, its bass after the slash. */
    @Test
    fun aChordSymbolIsItsRootKindAndBass() {
        assertEquals(ChordSymbol('G', -1, "", ChordSymbol.Kind.MAJOR, 'A', -1), ChordSymbols.parse("Gb/Ab"))
        assertEquals(ChordSymbol('B', -1, "m", ChordSymbol.Kind.MINOR), ChordSymbols.parse("Bbm"))
        assertEquals(ChordSymbol('D', 0, "", ChordSymbol.Kind.MAJOR), ChordSymbols.parse("D"))
        assertEquals(ChordSymbol('A', 0, "", ChordSymbol.Kind.MAJOR, 'C', 1), ChordSymbols.parse("A/C#"))
        assertEquals(ChordSymbol('G', 0, "sus", ChordSymbol.Kind.SUSPENDED_FOURTH), ChordSymbols.parse("Gsus"))
        assertEquals(ChordSymbol('B', -1, "7#5", ChordSymbol.Kind.AUGMENTED_SEVENTH), ChordSymbols.parse("Bb7#5"))
        assertEquals(ChordSymbol('E', 0, "m7", ChordSymbol.Kind.MINOR_SEVENTH), ChordSymbols.parse("Em7"))
    }

    /**
     * What the text reader (OCR) makes of a chord's small signs: a sharp read "*", a flat read "’"
     * between the root and the rest (Né en 17 à Leidenstadt, J'ai encore rêvé d'elle).
     */
    @Test
    fun aChordReadFromThePixelsHasItsSignsBack() {
        assertEquals(ChordSymbol('A', 0, "", ChordSymbol.Kind.MAJOR, 'C', 1), ChordSymbols.parse("A/C*"))
        assertEquals(ChordSymbol('B', -1, "m", ChordSymbol.Kind.MINOR), ChordSymbols.parse("B’m"))
    }

    @Test
    fun wordsAreNoChords() {
        assertNull(ChordSymbols.parse("Elle"))
        assertNull(ChordSymbols.parse("ai"))
        assertNull(ChordSymbols.parse("16"))
    }

    /**
     * A row is of chords when half its words or more are (a lone capital among them: "D", "A");
     * a measure's number before it does not count. A line of lyrics with a lone "A" in it is not.
     */
    @Test
    fun aRowOfChordsIsToldFromALineOfLyrics() {
        assertTrue(ChordSymbols.isRow(listOf("25", "D", "A", "Bm", "G", "D", "A")))
        assertTrue(ChordSymbols.isRow(listOf("Ebm", "Ebm?", "Bb7#5")))
        assertFalse(ChordSymbols.isRow(listOf("A", "la", "claire", "fon-", "taine")))
        assertFalse(ChordSymbols.isRow(listOf("16")))
        // a lone capital alone, or beside a word, is a word ("A toi")
        assertFalse(ChordSymbols.isRow(listOf("A", "toi")))
        assertFalse(ChordSymbols.isRow(listOf("A")))
        assertTrue(ChordSymbols.isRow(listOf("25D", "A")))
    }
}
