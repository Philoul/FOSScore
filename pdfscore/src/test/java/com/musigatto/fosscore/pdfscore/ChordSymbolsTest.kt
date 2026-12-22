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
        // a flat read "P" (B♭ read "BP" in Né en 17 à Leidenstadt, A♭ "AP" in J'ai encore rêvé d'elle)
        assertEquals(ChordSymbol('B', -1, "", ChordSymbol.Kind.MAJOR), ChordSymbols.parse("BP"))
        assertEquals(ChordSymbol('A', -1, "m", ChordSymbol.Kind.MINOR), ChordSymbols.parse("APm"))
        // the raised 2 of a sus read "?", much like it (Gsus2 read "Gsus?" in Né en 17 à Leidenstadt)
        assertEquals("sus2", ChordSymbols.parse("Gsus?")?.written)
    }

    /**
     * The small signs raised over a chord's line (J'ai encore rêvé d'elle, 2026-12-03: Ebm7, Bb7,
     * Bb7#5, Cm7(b5), Ab7sus4), as the text reader reads them: a 7 read "?" or "’" after the
     * root's flat or the chord's kind, a sharp read "4" and a flat read "6" between the 7 and the
     * note they alter, the 4 of a sus read "*".
     */
    @Test
    fun aChordsRaisedSignsReadForOthersAreThemselvesAgain() {
        assertEquals(ChordSymbol('E', -1, "m7", ChordSymbol.Kind.MINOR_SEVENTH), ChordSymbols.parse("Ebm?"))
        assertEquals(ChordSymbol('E', -1, "m7", ChordSymbol.Kind.MINOR_SEVENTH), ChordSymbols.parse("Ebm’"))
        assertEquals(ChordSymbol('B', -1, "7", ChordSymbol.Kind.DOMINANT), ChordSymbols.parse("Bb?"))
        assertEquals(ChordSymbol('B', -1, "7#5", ChordSymbol.Kind.AUGMENTED_SEVENTH), ChordSymbols.parse("Bb745"))
        assertEquals(ChordSymbol('C', 0, "m7b5", ChordSymbol.Kind.HALF_DIMINISHED), ChordSymbols.parse("Cm765"))
        assertEquals("7sus4", ChordSymbols.parse("Ab’sus*")?.written)
        // Cm7(b5): its "(b" read ">", its ")" left alone
        assertEquals(ChordSymbol('C', 0, "m7b5", ChordSymbol.Kind.HALF_DIMINISHED), ChordSymbols.parse("Cm7>5)"))
        assertEquals(ChordSymbol('C', 0, "m7(b5)", ChordSymbol.Kind.HALF_DIMINISHED), ChordSymbols.parse("Cm7(b5)"))
        // its 7 read "1" and its flat ">" within the parentheses: Cm1(>5) shown (J'ai encore rêvé
        // d'elle, measure 26, on the Tab 3); a 1 before no alteration stays what it is
        assertEquals(ChordSymbol('C', 0, "m7(b5)", ChordSymbol.Kind.HALF_DIMINISHED), ChordSymbols.parse("Cm1(>5)"))
        assertEquals(ChordSymbol('C', 0, "m7(b5)", ChordSymbol.Kind.HALF_DIMINISHED), ChordSymbols.parse("Cm7(>5)"))
        assertEquals("11", ChordSymbols.parse("C11")?.written)
        assertEquals("13", ChordSymbols.parse("C13")?.written)
        // a flat right after the root is still one ("B’m"), and a 6 chord stays one
        assertEquals(ChordSymbol('A', 0, "6", ChordSymbol.Kind.MAJOR_SIXTH), ChordSymbols.parse("A6"))
        assertEquals(ChordSymbol('C', 0, "7b9", ChordSymbol.Kind.DOMINANT), ChordSymbols.parse("C769"))
        // its 7 read twice, once as a mark, once as itself (J'ai encore rêvé d'elle, measure 14:
        // "BPm?7" shown Bbm77): one 7
        assertEquals(ChordSymbol('B', -1, "m7", ChordSymbol.Kind.MINOR_SEVENTH), ChordSymbols.parse("BPm?7"))
        assertEquals(ChordSymbol('A', -1, "7", ChordSymbol.Kind.DOMINANT), ChordSymbols.parse("Ab’7"))
        // a flat read ">" right after the root (measure 74: "D>", no chord)
        assertEquals(ChordSymbol('D', -1, "", ChordSymbol.Kind.MAJOR), ChordSymbols.parse("D>"))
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
