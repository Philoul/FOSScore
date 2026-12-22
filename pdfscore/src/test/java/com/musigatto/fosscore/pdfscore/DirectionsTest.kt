package com.musigatto.fosscore.pdfscore

import com.musigatto.fosscore.pdfscore.music.NoteType
import org.junit.Assert.assertEquals
import org.junit.Test

class DirectionsTest {
    private val space = 5.0
    private val top = 100.0

    private val staffLines = (0..4).map { DrawnLine(50.0, top + it * space, 550.0, top + it * space, 0.5) }
    private val clef = DrawnGlyph("gClef", Box(55.0, top - 1.5 * space, 55.0 + 2.7 * space, top + 5.5 * space))
    private val head = DrawnGlyph("noteheadBlack", Box(100.0, top + 1.5 * space, 106.5, top + 2.5 * space))

    private fun read(glyphs: List<DrawnGlyph>, texts: List<DrawnText>): List<Direction> {
        val page = PageDrawing(600.0, 800.0, listOf(clef, head) + glyphs, staffLines, emptyList(), texts)
        return Directions.read(page, Staves.find(page)).single()
    }

    /** A note symbol over the staff and "= 62" after it: the tempo, in quarters a minute. */
    @Test
    fun aMetronomeMarkIsATempo() {
        val note = DrawnGlyph("metNoteQuarterUp", Box(108.0, top - 4 * space, 111.0, top - 2.5 * space))
        val text = DrawnText("  =  62", "font_4", 112.0, top - 2.5 * space, 12.0)
        assertEquals(listOf(TempoMark(108.0, NoteType.QUARTER, 0, 62)), read(listOf(note), listOf(text)))
    }

    /**
     * A mark high over the staff, over the chord symbols (J'ai encore rêvé d'elle: 6.9 spaces
     * over it; the Tab 3 read "= 100" and played at 120): still the tempo.
     */
    @Test
    fun aMetronomeMarkHighOverTheStaffIsATempo() {
        val note = DrawnGlyph("metNoteQuarterUp", Box(108.0, top - 9.3 * space, 111.0, top - 7 * space))
        val text = DrawnText("= 100", "ocr", 112.0, top - 7 * space, 8.0)
        assertEquals(listOf(TempoMark(108.0, NoteType.QUARTER, 0, 100)), read(listOf(note), listOf(text)))
    }

    /** A dotted quarter = 40 (a 6/8 tempo): the dot after the note symbol counts. */
    @Test
    fun aDottedNoteMarkKeepsItsDot() {
        val note = DrawnGlyph("metNoteQuarterUp", Box(108.0, top - 4 * space, 111.0, top - 2.5 * space))
        val dot = DrawnGlyph("metAugmentationDot", Box(112.0, top - 2.9 * space, 113.0, top - 2.6 * space))
        val text = DrawnText("= 40", "font_4", 115.0, top - 2.5 * space, 12.0)
        assertEquals(listOf(TempoMark(108.0, NoteType.QUARTER, 1, 40)), read(listOf(note, dot), listOf(text)))
    }

    /** "Rall." over the staff is a direction; a lyric, a measure number or a title is not. */
    @Test
    fun tempoWordsAreDirectionsLyricsAreNot() {
        val texts = listOf(
            DrawnText("Rall.", "font_4", 200.0, top - 2 * space, 12.0),
            DrawnText("a tempo", "font_4", 300.0, top - 2 * space, 12.0),
            DrawnText("Lu-", "font_1", 120.0, top - 2 * space, 10.0),
            DrawnText("23", "font_1", 52.0, top - 2 * space, 8.0),
        )
        assertEquals(listOf(Words(200.0, "Rall."), Words(300.0, "a tempo")), read(emptyList(), texts))
    }

    /**
     * "To" and a sign ("To 𝄋", "3. To ⊕"), as the OCR reads them with the sign ("To $", "3. To @"),
     * are directions: taken for lyrics, Savoir aimer's jumps were lost (2026-11-20).
     */
    @Test
    fun toAndASignIsADirection() {
        val texts = listOf(
            DrawnText("3. To @", "ocr", 200.0, top - 2 * space, 9.0),
            DrawnText("To $", "ocr", 300.0, top - 2 * space, 9.0),
            DrawnText("Tout le monde", "font_1", 400.0, top - 2 * space, 10.0),
        )
        assertEquals(listOf(Words(200.0, "3. To @"), Words(300.0, "To $")), read(emptyList(), texts))
    }

    /**
     * Two systems side by side on one row: what is over one is not the other's (Pas de boogie
     * woogie, page 6: the segno ending 72 was read over the coda beside it too).
     */
    @Test
    fun whatIsOverTheSystemBesideIsNotThisOnes() {
        val lines = (0..4).flatMap { listOf(DrawnLine(50.0, top + it * space, 280.0, top + it * space, 0.5), DrawnLine(320.0, top + it * space, 550.0, top + it * space, 0.5)) }
        val segno = DrawnGlyph("segno", Box(260.0, top - 4 * space, 268.0, top - 1.5 * space))
        val page = PageDrawing(600.0, 800.0, listOf(segno), lines, emptyList(), listOf(DrawnText("Fine", "font_4", 400.0, top - 2 * space, 12.0)))
        val read = Directions.read(page, Staves.find(page))
        assertEquals(listOf(listOf(Mark(260.0, Mark.Kind.SEGNO)), listOf(Words(400.0, "Fine"))), read)
    }

    /**
     * The pass a jump is for comes first: "3° fois al Coda" (Pas de boogie woogie, 52) is a
     * direction; a verse number before the lyrics ("3. Mainte-") is not.
     */
    @Test
    fun aJumpForOnePassIsADirection() {
        val texts = listOf(
            DrawnText("3° fois al Coda", "ocr", 200.0, top - 2 * space, 9.0),
            DrawnText("2nd time to Coda", "font_4", 300.0, top - 2 * space, 9.0),
            DrawnText("3.Mainte-", "font_1", 400.0, top - 2 * space, 10.0),
        )
        assertEquals(listOf(Words(200.0, "3° fois al Coda"), Words(300.0, "2nd time to Coda")), read(emptyList(), texts))
    }

    /**
     * A coda drawn in the margin left of a system (by its lower staves, "CODA" over it: J'ai encore
     * rêvé d'elle, measure 69) marks the system's start: "To Coda" jumps there.
     */
    @Test
    fun aCodaLeftOfASystemMarksItsStart() {
        val coda = DrawnGlyph("coda", Box(30.0, top + space, 46.0, top + 4 * space))
        assertEquals(listOf(Mark(50.0, Mark.Kind.CODA)), read(listOf(coda), emptyList()))
    }

    /** A segno and a coda over the staff are where a jump goes; "D.S. al Coda", "Fine" say when to jump. */
    @Test
    fun segnoCodaAndJumpWords() {
        val segno = DrawnGlyph("segno", Box(150.0, top - 4 * space, 155.0, top - 1.5 * space))
        val coda = DrawnGlyph("coda", Box(400.0, top - 4 * space, 406.0, top - 1.5 * space))
        val texts = listOf(DrawnText("D.S. al Coda", "font_4", 300.0, top - 2 * space, 12.0), DrawnText("Fine", "font_4", 350.0, top - 2 * space, 12.0))
        assertEquals(
            listOf(Mark(150.0, Mark.Kind.SEGNO), Words(300.0, "D.S. al Coda"), Words(350.0, "Fine"), Mark(400.0, Mark.Kind.CODA)),
            read(listOf(segno, coda), texts),
        )
    }

    /**
     * An ending is a line over the staff with a hook down at its start and a number ("1.", "2."):
     * closed when it has a hook at its end too, open (the last ending) when not.
     */
    @Test
    fun endingsAreBracketsWithANumber() {
        val y = top - 3 * space
        val lines = listOf(
            DrawnLine(200.0, y, 300.0, y, 0.6), DrawnLine(200.0, y, 200.0, y + 1.5 * space, 0.6), DrawnLine(300.0, y, 300.0, y + 1.5 * space, 0.6),
            DrawnLine(302.0, y, 420.0, y, 0.6), DrawnLine(302.0, y, 302.0, y + 1.5 * space, 0.6),
        )
        val texts = listOf(DrawnText("1.", "font_1", 203.0, y + space, 10.0), DrawnText("2.", "font_1", 305.0, y + space, 10.0))
        val page = PageDrawing(600.0, 800.0, listOf(clef, head), staffLines + lines, emptyList(), texts)
        assertEquals(
            listOf(Ending(200.0, 300.0, "1", closed = true), Ending(302.0, 420.0, "2", closed = false)),
            Directions.endings(page, Staves.find(page)).single(),
        )
    }

    /**
     * The row of chord symbols over the staff gives its chords, each where it is written; a
     * measure's number before it is none (Né en 17 à Leidenstadt: "25 D A Bm").
     */
    @Test
    fun aRowOfChordSymbolsGivesItsChords() {
        val y = top - 2 * space
        val texts = listOf(DrawnText("25", "ocr", 60.0, y, 8.0), DrawnText("D", "ocr", 100.0, y, 8.0), DrawnText("A", "ocr", 150.0, y, 8.0), DrawnText("Bm", "ocr", 200.0, y, 8.0))
        assertEquals(
            listOf(Harmony(102.0, ChordSymbol('D', 0, "", ChordSymbol.Kind.MAJOR)), Harmony(152.0, ChordSymbol('A', 0, "", ChordSymbol.Kind.MAJOR)), Harmony(204.0, ChordSymbol('B', 0, "m", ChordSymbol.Kind.MINOR))),
            read(emptyList(), texts),
        )
    }

    /**
     * A chord read from the pixels with a raised mark right after its letters left it unread
     * ("Bm" for Bm7); an "A" read whole, the hole in its letter (one fill with it) no mark, did
     * not (Né en 17 à Leidenstadt: a 7 was put on such an "A"). An outline of another fill around
     * a whole word hides nothing: the PDF draws one.
     */
    @Test
    fun aRaisedMarkAfterAChordReadIsLeftUnread() {
        val y = top - 2 * space
        fun rect(l: Double, t: Double, r: Double, b: Double, fill: Int) = DrawnShape(listOf(Point(l, t), Point(r, t), Point(r, b), Point(l, b)), false, fill)
        // around "Bm7"; "B", "m" and the raised 7; "A" and its hole
        val shapes = listOf(
            rect(99.0, y - 9.0, 114.0, y, 0),
            rect(100.0, y - 8.0, 105.0, y, 1), rect(105.5, y - 5.5, 110.0, y, 2), rect(110.5, y - 9.0, 113.0, y - 4.0, 3),
            rect(150.0, y - 8.0, 156.0, y, 4), rect(152.0, y - 5.0, 154.0, y - 3.0, 4),
        )
        val texts = listOf(DrawnText("Bm", "ocr-lyrics", 100.0, y, 8.0, width = 10.0), DrawnText("A", "ocr-lyrics", 150.0, y, 8.0, width = 6.0))
        val page = PageDrawing(600.0, 800.0, listOf(clef, head), staffLines, shapes, texts)
        assertEquals(listOf(true, false), Directions.read(page, Staves.find(page)).single().filterIsInstance<Harmony>().map { it.unread })
    }

    /**
     * A chord's letters are no raised mark where the text reader puts their line lower than they
     * are drawn (J'ai encore rêvé d'elle, measures 12 and 49: the line read with the measure's
     * number, "Ab" shown Ab7): raised is off the bottom of its first letter.
     */
    @Test
    fun aChordsOwnLettersAreNoRaisedMarkUnderALineReadLow() {
        val y = top - 2 * space
        fun rect(l: Double, t: Double, r: Double, b: Double, fill: Int) = DrawnShape(listOf(Point(l, t), Point(r, t), Point(r, b), Point(l, b)), false, fill)
        // "Ab" and "Ab7", drawn 2.5 over the line read: "A", the flat, the raised 7
        val shapes = listOf(
            rect(100.0, y - 10.5, 105.0, y - 2.5, 1), rect(105.5, y - 10.0, 108.5, y - 2.5, 2),
            rect(150.0, y - 10.5, 155.0, y - 2.5, 3), rect(155.5, y - 10.0, 158.5, y - 2.5, 4), rect(160.5, y - 11.0, 163.0, y - 6.5, 5),
        )
        val texts = listOf(DrawnText("Ab Ab", "ocr-lyrics", 100.0, y, 8.0, width = 55.0))
        val page = PageDrawing(600.0, 800.0, listOf(clef, head), staffLines, shapes, texts)
        assertEquals(listOf(false, true), Directions.read(page, Staves.find(page)).single().filterIsInstance<Harmony>().map { it.unread })
    }

    /**
     * A chord read twice, as a word alone (no width: its end guessed short) and in its line (with
     * its width), left its raised mark unread if either reading saw it (Né en 17 à Leidenstadt,
     * measure 9: "Bm" for Bm7 kept the word's reading, the 7 unseen).
     */
    @Test
    fun aChordReadTwiceKeepsTheMarkEitherReadingLeftUnread() {
        val y = top - 2 * space
        fun rect(l: Double, t: Double, r: Double, b: Double, fill: Int) = DrawnShape(listOf(Point(l, t), Point(r, t), Point(r, b), Point(l, b)), false, fill)
        val shapes = listOf(rect(100.0, y - 8.0, 105.0, y, 1), rect(105.5, y - 5.5, 111.0, y, 2), rect(112.0, y - 9.0, 114.5, y - 4.0, 3))
        val texts = listOf(DrawnText("Bm", "ocr", 100.0, y, 6.0), DrawnText("Bm", "ocr-lyrics", 100.0, y, 8.0, width = 12.0))
        val page = PageDrawing(600.0, 800.0, listOf(clef, head), staffLines, shapes, texts)
        assertEquals(listOf(true), Directions.read(page, Staves.find(page)).single().filterIsInstance<Harmony>().map { it.unread })
    }

    /**
     * A raised 7 named as a symbol by its look (a tuplet's 7) is a mark left unread all the same
     * (Né en 17 à Leidenstadt, measure 26: "Bm" for Bm7).
     */
    @Test
    fun aRaisedMarkNamedAsASymbolIsLeftUnreadToo() {
        val y = top - 2 * space
        fun rect(l: Double, t: Double, r: Double, b: Double, fill: Int) = DrawnShape(listOf(Point(l, t), Point(r, t), Point(r, b), Point(l, b)), false, fill)
        val shapes = listOf(rect(99.0, y - 9.0, 114.0, y, 0), rect(105.5, y - 5.5, 110.0, y, 2))
        val glyphs = listOf(DrawnGlyph("tuplet9", Box(100.0, y - 8.0, 105.0, y)), DrawnGlyph("tuplet7", Box(110.5, y - 9.0, 113.0, y - 4.0)))
        val texts = listOf(DrawnText("Bm", "ocr-lyrics", 100.0, y, 8.0, width = 10.0))
        val page = PageDrawing(600.0, 800.0, listOf(clef, head) + glyphs, staffLines, shapes, texts)
        assertEquals(listOf(true), Directions.read(page, Staves.find(page)).single().filterIsInstance<Harmony>().map { it.unread })
    }

    /**
     * One chord read twice at one place, once with its raised 7 ("Bm’") and once without ("Bm"),
     * is one chord, as read with more of its signs (Né en 17 à Leidenstadt: "Bm7 Bm" over one beat).
     */
    @Test
    fun aChordReadTwiceIsOneAsReadWithMoreOfItsSigns() {
        val y = top - 2 * space
        val texts = listOf(DrawnText("Bm’", "ocr", 100.0, y, 8.0), DrawnText("Bm", "ocr-lyrics", 100.0, y, 8.0, width = 12.0), DrawnText("G", "ocr-lyrics", 160.0, y, 8.0, width = 6.0))
        assertEquals(listOf("m7", ""), read(emptyList(), texts).filterIsInstance<Harmony>().map { it.chord.written })
    }

    /**
     * One chord read twice at one place, once with a mark guessed a sign ("A’", its "’" a flat)
     * and once with that sign read ("A4"), is the chord as read: the guess was its 4 (Né en 17 à
     * Leidenstadt, measure 23: "A4 A A" for "A4 A"). Read once with no sign there ("B"), the guess
     * stays ("B’", a B♭).
     */
    @Test
    fun aChordReadTwiceIsOneAsReadRatherThanGuessed() {
        val y = top - 2 * space
        fun named(texts: List<DrawnText>) = read(emptyList(), texts).filterIsInstance<Harmony>().map { h ->
            h.chord.step.toString() + (if (h.chord.alter == -1) "b" else "") + h.chord.written
        }
        val guessed = DrawnText("A’ A G", "ocr-lyrics", 100.0, y, 8.0, width = 60.0)
        assertEquals(listOf("A4", "A", "G"), named(listOf(DrawnText("A4", "ocr", 100.0, y, 8.0), guessed)))
        val flat = DrawnText("B’ A G", "ocr-lyrics", 100.0, y, 8.0, width = 60.0)
        assertEquals(listOf("Bb", "A", "G"), named(listOf(DrawnText("B", "ocr", 100.0, y, 8.0), flat)))
    }

    /**
     * A 7 that is only a mark right after a flat read "P" ("GP?" for Gb, J'ai encore rêvé d'elle) is
     * a guess; one read as itself is not, nor one read as a mark after the chord's kind ("Bm’" for
     * Bm7, Né en 17 à Leidenstadt, measure 12).
     */
    @Test
    fun aSeventhReadAsAMarkIsAGuess() {
        val y = top - 2 * space
        val texts = listOf(DrawnText("GP?", "ocr", 100.0, y, 8.0), DrawnText("Gb7", "ocr", 200.0, y, 8.0), DrawnText("Bm’", "ocr", 300.0, y, 8.0))
        assertEquals(listOf(true, false, false), read(emptyList(), texts).map { (it as Harmony).guessedSeven })
    }

    /** A run of chords read as one text, with its width: each chord at its share of it. */
    @Test
    fun aRunOfChordsIsSplitWhereEachIsWritten() {
        val text = DrawnText("Ebm  Gb/Ab", "ocr-lyrics", 100.0, top - 2 * space, 8.0, width = 100.0)
        assertEquals(listOf("E" to 115.0, "G" to 175.0), read(emptyList(), listOf(text)).map { (it as Harmony).chord.step.toString() to it.x })
    }

    /** A line of lyrics over the staff gives no chord, its lone capital "A" no more than the rest. */
    @Test
    fun aLineOfLyricsOverTheStaffGivesNoChord() {
        val y = top - 2 * space
        val texts = listOf("A", "la", "claire", "fon-", "taine").mapIndexed { i, w -> DrawnText(w, "font_1", 100.0 + 30 * i, y, 10.0) }
        assertEquals(emptyList<Direction>(), read(emptyList(), texts))
    }

    /**
     * The same words read twice at one place (outlines read as words and as a line of text) are
     * written once: J'ai encore rêvé d'elle, measure 73, had two "Rall." one over the other.
     */
    @Test
    fun wordsReadTwiceAreOneDirection() {
        val texts = listOf(DrawnText("rall.", "ocr", 200.0, top - 2 * space, 8.0), DrawnText("rall.", "ocr-lyrics", 200.5, top - 2.2 * space, 8.0, width = 15.0))
        assertEquals(listOf(Words(200.0, "rall.")), read(emptyList(), texts))
        // read whole once and its first word alone once (measure 63: "To Coda" shown "To CodaTo")
        val coda = listOf(DrawnText("To Coda", "ocr-lyrics", 200.0, top - 2 * space, 8.0, width = 30.0), DrawnText("To", "ocr", 200.2, top - 2 * space, 8.0))
        assertEquals(listOf(Words(200.0, "To Coda")), read(emptyList(), coda))
        val first = listOf(coda[1], coda[0])
        assertEquals(listOf(Words(200.0, "To Coda")), read(emptyList(), first))
    }

    /**
     * A chord stands at the middle of its text: written centred over its beat it may start left of
     * the barline of its measure (Gb/Ab over measure 53 of J'ai encore rêvé d'elle, 3 points before
     * it, went into measure 52, 2026-12-03).
     */
    @Test
    fun aChordStandsAtTheMiddleOfItsText() {
        val y = top - 2 * space
        val texts = listOf(DrawnText("Ebm", "ocr", 100.0, y, 8.0), DrawnText("Gb/Ab", "ocr", 197.0, y, 8.0))
        // over a barline at 200: its middle past the barline
        assertEquals(listOf(106.0, 207.0), read(emptyList(), texts).map { it.x })
    }

    /** A row of chords may say how to play as well ("a tempo"): still a row of chords, its words a direction. */
    @Test
    fun aRowOfChordsWithDirectionsGivesBoth() {
        val y = top - 2 * space
        val texts = listOf(DrawnText("Bm", "ocr", 100.0, y, 8.0), DrawnText("a tempo", "ocr", 150.0, y, 8.0))
        assertEquals(listOf(Harmony(104.0, ChordSymbol('B', 0, "m", ChordSymbol.Kind.MINOR)), Words(150.0, "a tempo")), read(emptyList(), texts))
    }

    /**
     * Between the staves of a keyboard under a voice nothing is sung, but words written there say
     * how to play ("caisse claire", J'ai encore rêvé d'elle measure 41, 2026-12-04, lost): they
     * are the upper staff's, under it. Accents read as letters ("a", "TT") are no words.
     */
    @Test
    fun wordsBetweenAKeyboardsStavesUnderAVoiceSayHowToPlay() {
        fun staff(top: Double) = Staff((0..4).map { top + it * space }, 50.0, 550.0)
        val system = StaffSystem(listOf(staff(100.0), staff(150.0), staff(200.0)), listOf(1..2))
        val y = 185.0
        val texts = listOf(
            DrawnText("caisse", "ocr-lyrics", 300.0, y, 6.0), DrawnText("claire", "ocr-lyrics", 325.0, y, 6.0),
            DrawnText("a", "ocr-lyrics", 120.0, y, 6.0), DrawnText("TT", "ocr-lyrics", 140.0, y, 6.0),
            // slurs and ledger lines read as a word (Né en 17 à Leidenstadt, measure 16)
            DrawnText("Use", "ocr-lyrics", 450.0, y, 6.0),
        )
        val page = PageDrawing(600.0, 800.0, emptyList(), emptyList(), emptyList(), texts)
        assertEquals(listOf(emptyList(), listOf(Words(300.0, "caisse claire", below = true)), emptyList()), Directions.between(page, system))
        // the short words that say how to play are words all the same
        val rit = PageDrawing(600.0, 800.0, emptyList(), emptyList(), emptyList(), listOf(DrawnText("rit.", "ocr-lyrics", 300.0, y, 6.0)))
        assertEquals(listOf(Words(300.0, "rit.", below = true)), Directions.between(rit, system)[1])
        // a piano alone: what is between its staves may be sung
        val piano = StaffSystem(listOf(staff(150.0), staff(200.0)), listOf(0..1))
        assertEquals(listOf(emptyList<Direction>(), emptyList()), Directions.between(page, piano))
    }

    /**
     * Words between a voice and the keyboard under it ("rall.", "a tempo": Né en 17 à Leidenstadt,
     * measures 4-5, lost but for the "a" sung) say how to play the keyboard: over its upper staff.
     * The words read apart ("a", "tempo") are one; a lyric on their line is none of them.
     */
    @Test
    fun wordsBetweenAVoiceAndTheKeyboardUnderItAreTheKeyboards() {
        fun staff(top: Double) = Staff((0..4).map { top + it * space }, 50.0, 550.0)
        val system = StaffSystem(listOf(staff(100.0), staff(150.0), staff(200.0)), listOf(1..2))
        val y = 136.0
        val texts = listOf(
            DrawnText("Ber-", "ocr-lyrics", 120.0, 128.0, 6.0, width = 15.0),
            DrawnText("rall.", "ocr-lyrics", 300.0, y, 6.0, width = 15.0),
            DrawnText("a", "ocr-lyrics", 380.0, y, 6.0, width = 4.0), DrawnText("tempo", "ocr-lyrics", 387.0, y, 6.0, width = 22.0),
        )
        val page = PageDrawing(600.0, 800.0, emptyList(), emptyList(), emptyList(), texts)
        assertEquals(listOf(Words(300.0, "rall."), Words(380.0, "a tempo")), Directions.between(page, system)[1])
    }
}
