package com.musigatto.fosscore.pdfscore

import com.musigatto.fosscore.pdfscore.music.NoteType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OutlineTextTest {
    private val space = 5.0
    private val top = 100.0
    private val staff = (0..4).map { DrawnLine(50.0, top + it * space, 550.0, top + it * space, 0.5) }
    private fun rect(l: Double, t: Double, r: Double, b: Double, fill: Int = -1) =
        DrawnShape(listOf(Point(l, t), Point(r, t), Point(r, b), Point(l, b), Point(l, t)), curved = true, fill = fill)

    // a piece of text drawn as one fill of several outlines (its letters), as such PDFs draw it
    private fun text(l: Double, t: Double, r: Double, b: Double, fill: Int) =
        listOf(rect(l, t, (l + r) / 2 - 0.5, b, fill), rect((l + r) / 2 + 0.5, t, r, b, fill))
    private fun boxOf(shapes: List<DrawnShape>) = Box(shapes.minOf { it.left }, shapes.minOf { it.top }, shapes.maxOf { it.right }, shapes.maxOf { it.bottom })

    // "♩ = 70" printed without its font, over the staff: the note named, "= 70" one outline, "Andante" another
    private val note = DrawnGlyph("metNoteQuarterUp", Box(80.0, 78.0, 85.0, 91.0))
    private val number = text(89.0, 82.0, 112.0, 90.5, fill = 1)
    private val word = text(300.0, 80.0, 340.0, 90.0, fill = 2)
    private val page = PageDrawing(600.0, 800.0, listOf(note), staff, number + word, emptyList())

    /** What is written right of a metronome mark's note is its number, to be read from the page's pixels. */
    @Test
    fun theNumberOfAMetronomeMarkIsToBeRead() {
        val spots = OutlineText.spots(page)
        assertEquals(listOf(boxOf(number)), spots.filter { it.kind == OutlineText.Kind.METRONOME }.map { it.box })
        assertEquals(listOf(boxOf(word)), spots.filter { it.kind == OutlineText.Kind.WORDS }.map { it.box })
    }

    /**
     * "♩ = 100" with "=" as two lines and the number three spaces after the note (J'ai encore rêvé
     * d'elle): the lines are part of the mark, its number read with them (played at 120 without).
     */
    @Test
    fun anEqualSignOfTwoLinesBindsTheNumberToItsNote() {
        val equal = listOf(DrawnLine(88.0, 83.5, 94.0, 83.5, 0.4), DrawnLine(88.0, 85.5, 94.0, 85.5, 0.4))
        val far = text(96.0, 81.0, 110.0, 90.0, fill = 1)
        val spots = OutlineText.spots(PageDrawing(600.0, 800.0, listOf(note), staff + equal, far, emptyList()))
        val mark = spots.filter { it.kind == OutlineText.Kind.METRONOME }.map { it.box }.single()
        assertEquals(88.0, mark.left, 0.01)
        assertEquals(110.0, mark.right, 0.01)
    }

    /**
     * A flat outline over the staff (a hyphen, an "=" alone) is no word: reading it cost the Tab 3
     * a third of a second each, dozens per score, for "=" (2026-11-20).
     */
    @Test
    fun aFlatOutlineIsNoWord() {
        // 0.7 space high, as the "=" of J'ai encore rêvé d'elle
        val dash = text(200.0, 85.0, 212.0, 88.5, fill = 3)
        val spots = OutlineText.spots(PageDrawing(600.0, 800.0, emptyList(), staff, word + dash, emptyList()))
        assertEquals(listOf(boxOf(word)), spots.filter { it.kind == OutlineText.Kind.WORDS }.map { it.box })
    }

    /**
     * A short text over the clef is the number of the system's first measure, read as digits: the
     * MusicXML numbers its measures as the PDF does (some count a pickup 1, others 0).
     */
    @Test
    fun aShortTextOverTheClefIsAMeasureNumber() {
        val printed = text(50.0, 88.0, 56.0, 95.0, fill = 4)
        val spots = OutlineText.spots(PageDrawing(600.0, 800.0, emptyList(), staff, printed + word, emptyList()))
        assertEquals(listOf(boxOf(printed)), spots.filter { it.kind == OutlineText.Kind.NUMBER }.map { it.box })
        assertEquals(listOf(boxOf(word)), spots.filter { it.kind == OutlineText.Kind.WORDS }.map { it.box })
    }

    /**
     * The "8va" of an octave line drawn as outlines is music, not text: read as a line of lyrics
     * ("87)"), its "8" was dropped as one of their letters, and the octave lost (Né en 17 à
     * Leidenstadt, measure 5).
     */
    @Test
    fun anOctaveLinesEightVaIsNoText() {
        // over the piano's right hand, right under a word under the voice ("rall."): taken for the
        // next verse of its lyrics
        val piano = top + 14 * space
        val right = (0..4).map { DrawnLine(50.0, piano + it * space, 550.0, piano + it * space, 0.5) }
        val rall = text(150.0, top + 6 * space, 170.0, top + 7.2 * space, fill = 6)
        val eight = DrawnGlyph("tuplet8", Box(200.0, top + 7.4 * space, 204.0, top + 8.9 * space))
        val va = text(204.5, top + 7.5 * space, 209.0, top + 8.1 * space, fill = 5)
        val hook = DrawnLine(211.0, top + 7.5 * space, 211.0, top + 8.3 * space, 0.7)
        val spots = OutlineText.spots(PageDrawing(600.0, 800.0, listOf(eight), staff + right + hook, rall + va, emptyList()))
            .filter { spot -> spot.box.right > 200.0 }
        assertEquals(emptyList<OutlineText.Spot>(), spots)
    }

    /**
     * A word between a voice and the piano under it, deeper than its lyrics are looked for ("rall."
     * 6.1 spaces under the voice: Né en 17 à Leidenstadt, measure 7, never read): read as words,
     * which may say how to play but are never sung.
     */
    @Test
    fun aWordDeepBetweenAVoiceAndItsPianoIsWords() {
        val upper = top + 15 * space
        val lower = top + 25 * space
        val pianoLines = listOf(upper, lower).flatMap { t -> (0..4).map { DrawnLine(50.0, t + it * space, 550.0, t + it * space, 0.5) } }
        val system = listOf(DrawnLine(50.0, top, 50.0, lower + 4 * space, 0.5))
        val brace = DrawnGlyph("brace", Box(42.0, upper - 1.0, 48.0, lower + 4 * space + 1.0))
        val rall = text(150.0, top + 9.9 * space, 170.0, top + 10.1 * space + space, fill = 7)
        val spots = OutlineText.spots(PageDrawing(600.0, 800.0, listOf(brace), staff + pianoLines + system, rall, emptyList()))
        assertEquals(listOf(OutlineText.Kind.WORDS to boxOf(rall)), spots.map { it.kind to it.box })
    }

    @Test
    fun withoutAMetronomeNoteItsNumberIsWords() {
        val spots = OutlineText.spots(PageDrawing(600.0, 800.0, emptyList(), staff, number + word, emptyList()))
        assertTrue(spots.none { it.kind == OutlineText.Kind.METRONOME })
        assertEquals(2, spots.count { it.kind == OutlineText.Kind.WORDS })
    }

    /** Once read, the number is the page's text: the tempo is read from it as from a PDF with fonts. */
    @Test
    fun theNumberReadMakesTheTempo() {
        val read = OutlineText.withTexts(page, mapOf(boxOf(number) to "= 70"))
        val tempo = Directions.read(read, Staves.find(read)).single().filterIsInstance<TempoMark>().single()
        assertEquals(NoteType.QUARTER, tempo.beat)
        assertEquals(70, tempo.perMinute)
    }

    /**
     * An ending's number printed without its font (under its bracket, by its hook) is read from
     * the pixels too: Lettre à France's "1. 2.", "3.", "4." and Savoir aimer's "2." were missing,
     * so their repeats were played wrong.
     */
    @Test
    fun anEndingsNumberIsReadAndMakesTheEnding() {
        val bracket = DrawnLine(300.0, top - 3 * space, 400.0, top - 3 * space, 0.5)
        val hook = DrawnLine(300.0, top - 3 * space, 300.0, top - space, 0.5)
        val digits = rect(302.0, top - 2.6 * space, 312.0, top - 1.2 * space)
        val ending = PageDrawing(600.0, 800.0, emptyList(), staff + bracket + hook, listOf(digits), emptyList())
        val spot = OutlineText.spots(ending).single()
        assertEquals(OutlineText.Kind.ENDING, spot.kind)
        val read = OutlineText.withTexts(ending, mapOf(spot.box to "1, 2."))
        val endings = Directions.endings(read, Staves.find(read)).single()
        assertEquals(listOf("1, 2"), endings.map { it.numbers })
    }

    /**
     * An ending's digit and dot named as symbols (a tuplet's 2, an augmentation dot: Pas de boogie
     * woogie, 55) are its number all the same: read from the pixels.
     */
    @Test
    fun anEndingsNumberNamedAsSymbolsIsRead() {
        val bracket = DrawnLine(300.0, top - 3 * space, 400.0, top - 3 * space, 0.5)
        val hook = DrawnLine(300.0, top - 3 * space, 300.0, top - space, 0.5)
        val two = DrawnGlyph("tuplet2", Box(302.0, top - 2.6 * space, 306.0, top - 1.2 * space))
        val dot = DrawnGlyph("augmentationDot", Box(307.0, top - 1.4 * space, 308.0, top - 1.2 * space))
        val ending = PageDrawing(600.0, 800.0, listOf(two, dot), staff + bracket + hook, emptyList(), emptyList())
        val spot = OutlineText.spots(ending).single { it.kind == OutlineText.Kind.ENDING }
        assertEquals(Box(302.0, top - 2.6 * space, 308.0, top - 1.2 * space), spot.box)
    }

    /**
     * A tuplet's number under its bracket has no dot: no ending to read (Pas de boogie woogie,
     * page 1: its 7 was read as an ending "7.").
     */
    @Test
    fun aTupletsNumberUnderItsBracketIsNoEnding() {
        val bracket = DrawnLine(300.0, top - 3 * space, 330.0, top - 3 * space, 0.5)
        val hook = DrawnLine(300.0, top - 3 * space, 300.0, top - 2 * space, 0.5)
        val seven = DrawnGlyph("tuplet7", Box(302.0, top - 2.6 * space, 306.0, top - 1.2 * space))
        val bracketed = PageDrawing(600.0, 800.0, listOf(seven), staff + bracket + hook, emptyList(), emptyList())
        assertEquals(emptyList<OutlineText.Spot>(), OutlineText.spots(bracketed).filter { it.kind == OutlineText.Kind.ENDING })
    }

    /**
     * The same ending as LilyPond prints it without fonts: its bracket and hook are thin filled
     * rectangles, not lines (Lettre à France, page 3): they are strokes all the same.
     */
    @Test
    fun anEndingDrawnWithThinFillsIsFound() {
        val bracket = rect(300.0, top - 3 * space - 0.25, 400.0, top - 3 * space + 0.25, fill = 5)
        val hook = rect(299.7, top - 3 * space, 300.3, top - space, fill = 6)
        val digits = text(302.0, top - 2.6 * space, 312.0, top - 1.2 * space, fill = 7)
        val ending = PageDrawing(600.0, 800.0, emptyList(), staff, listOf(bracket, hook) + digits, emptyList())
        val spot = OutlineText.spots(ending).single { it.kind == OutlineText.Kind.ENDING }
        val read = OutlineText.withTexts(ending, mapOf(spot.box to "3."))
        assertEquals(listOf("3"), Directions.endings(read, Staves.find(read)).single().map { it.numbers })
    }

    /**
     * An ending's bracket over a line of lyrics stands higher (Lettre à France's "3." and "4.",
     * 6.5 spaces over the staff): it is found up to 9 spaces over it.
     */
    @Test
    fun anEndingOverTheLyricsIsFound() {
        val y = top - 7.5 * space
        val bracket = rect(300.0, y - 0.25, 400.0, y + 0.25, fill = 5)
        val hook = rect(299.7, y, 300.3, y + 2 * space, fill = 6)
        val digits = text(302.0, y + 0.4 * space, 312.0, y + 1.8 * space, fill = 7)
        val ending = PageDrawing(600.0, 800.0, emptyList(), staff, listOf(bracket, hook) + digits, emptyList())
        val spot = OutlineText.spots(ending).single { it.kind == OutlineText.Kind.ENDING }
        val read = OutlineText.withTexts(ending, mapOf(spot.box to "4."))
        assertEquals(listOf("4"), Directions.endings(read, Staves.find(read)).single().map { it.numbers })
    }

    /**
     * A row of lyrics over the system (several runs on one line) is no words for a direction: it is
     * a line of lyrics, read syllable by syllable (each a fill), however far apart they are (the
     * lyrics of J'te l'dis quand même, Un homme heureux, Lettre à France were never read).
     */
    @Test
    fun aRowOfLyricsIsALineOfLyrics() {
        val syllables = (0 until 5).map { text(100.0 + 60 * it, top - 2 * space, 130.0 + 60 * it, top - space, fill = 20 + it) }
        val spots = OutlineText.spots(PageDrawing(600.0, 800.0, emptyList(), staff, syllables.flatten(), emptyList()))
        assertEquals(emptyList<OutlineText.Spot>(), spots.filter { it.kind == OutlineText.Kind.WORDS })
        val line = spots.single { it.kind == OutlineText.Kind.LYRICS }
        assertEquals(syllables.map { boxOf(it) }, line.parts)
    }

    /**
     * A line of lyrics under a staff is read too; each syllable read in the [OutlineText.spread]
     * picture goes back to its place, where it is sung, even when the reader cut it ("S'" "aiment").
     */
    @Test
    fun theSyllablesReadGoBackToTheirPlace() {
        val syllables = listOf(text(100.0, top + 7 * space, 130.0, top + 8 * space, fill = 20), text(140.0, top + 7 * space, 160.0, top + 8 * space, fill = 21))
        val line = OutlineText.spots(PageDrawing(600.0, 800.0, emptyList(), staff, syllables.flatten(), emptyList())).single { it.kind == OutlineText.Kind.LYRICS }
        val (lefts, width) = OutlineText.spread(line)
        // set apart by the line's height
        assertEquals(listOf(0.0, 30.0 + line.box.height), lefts)
        assertEquals(30.0 + line.box.height + 20.0, width, 1e-9)
        val read = OutlineText.spreadWords(line, listOf(Triple(1.0, 8.0, "S'"), Triple(9.0, 29.0, "aiment"), Triple(lefts[1] + 2, lefts[1] + 18, "Sont")))
        assertEquals(listOf(boxOf(syllables[0]) to "S'aiment", boxOf(syllables[1]) to "Sont"), read)
        // a part the reader read nothing in stays, read as nothing: in a row of chords it is read
        // again (Né en 17 à Leidenstadt, measure 62: the B♭ of "B♭ C F", read "C F", was lost)
        val unread = OutlineText.spreadWords(line, listOf(Triple(lefts[1] + 2, lefts[1] + 18, "C")))
        assertEquals(listOf(boxOf(syllables[0]) to "", boxOf(syllables[1]) to "C"), unread)
        assertEquals(listOf(0), OutlineText.toReadAgain(mapOf(line.box to unread + (Box(300.0, 0.0, 310.0, 1.0) to "F"))).values.single())
    }

    /**
     * Two verses close together under the staff are two lines, even when a tall letter of the
     * first (a "J", a "ç") reaches down to the second: grown into one box, they were read mixed
     * (Lettre à France, measures 17-22).
     */
    @Test
    fun twoVersesCloseTogetherAreTwoLines() {
        val first = listOf(text(100.0, 125.0, 130.0, 133.0, fill = 50), text(140.0, 123.0, 160.0, 139.0, fill = 51), text(180.0, 125.0, 210.0, 133.0, fill = 52))
        val second = listOf(text(100.0, 135.0, 130.0, 143.0, fill = 53), text(180.0, 135.0, 210.0, 143.0, fill = 54))
        val lines = OutlineText.spots(PageDrawing(600.0, 800.0, emptyList(), staff, (first + second).flatten(), emptyList())).filter { it.kind == OutlineText.Kind.LYRICS }
        assertEquals(listOf(first.map { boxOf(it) }, second.map { boxOf(it) }), lines.map { it.parts })
    }

    /**
     * A line of lyrics whose letters are each a fill of their own is read word by word: the
     * letters of a word (closer than a word space) are one part, so that no word is set apart
     * letter by letter (read as one long word, the whole line glued); a letter named as a music
     * symbol at the line's edge (a "J" named a tuplet's 6) is part of its word, not left out
     * (J'ai encore rêvé d'elle: "Juste pour mon" read as "stepourmon").
     */
    @Test
    fun lettersDrawnOneByOneAreReadWordByWord() {
        val t = top + 7 * space
        val b = top + 8 * space
        // two words of three letters, 0.5 apart within a word, 3 between the words
        fun word(left: Double, fill: Int) = (0 until 3).map { rect(left + 4.5 * it, t, left + 4.5 * it + 4.0, b, fill = fill + it) }
        val first = word(105.0, 70)
        val second = word(121.5, 80)
        val named = DrawnGlyph("tuplet6", Box(100.5, t, 104.5, b))
        val line = OutlineText.spots(PageDrawing(600.0, 800.0, listOf(named), staff, first + second, emptyList())).single { it.kind == OutlineText.Kind.LYRICS }
        assertEquals(listOf(Box(100.5, t, 118.0, b), boxOf(second)), line.parts)
    }

    /**
     * The small marks of a line of lyrics (an apostrophe, an i's dot, a hyphen) are of the line
     * whose letters they stand among: one first on the line set its height, and the letters after
     * it made a second line (J'ai encore rêvé d'elle: "Je l'ai rê-vé si fort" read in two halves).
     */
    @Test
    fun smallMarksAreOfTheLineOfTheirLetters() {
        val t = top + 7 * space
        val b = top + 8 * space
        val apostrophe = rect(100.0, t - 0.4 * space, 100.8, t + 0.1 * space, fill = 90)
        val dot = rect(103.0, t - 0.3 * space, 103.8, t - 0.1 * space, fill = 91)
        val letters = (0 until 4).map { rect(106.0 + 12 * it, t, 110.0 + 12 * it, b, fill = 92 + it) }
        val hyphen = rect(113.0, t + 0.5 * space, 115.0, t + 0.65 * space, fill = 99)
        val lines = OutlineText.spots(PageDrawing(600.0, 800.0, emptyList(), staff, listOf(apostrophe, dot, hyphen) + letters, emptyList()))
            .filter { it.kind == OutlineText.Kind.LYRICS }
        assertEquals(1, lines.size)
        assertEquals(100.0, lines.single().box.left, 1e-9)
    }

    /**
     * Two verses close together: a mark at the top of the lower one's letters, within the reach of
     * the upper one's descenders, is the lower one's (the line whose middle is nearest): taken by
     * the upper one, the lower one's "N'ou" was read as two words (Lettre à France, measure 35).
     */
    @Test
    fun aMarkGoesToTheLineWhoseMiddleIsNearest() {
        val upper = listOf(rect(100.0, 130.0, 104.0, 135.0, fill = 1), rect(106.0, 130.0, 110.0, 141.0, fill = 2), rect(150.0, 130.0, 154.0, 135.0, fill = 3), rect(250.0, 130.0, 254.0, 135.0, fill = 4))
        val n = rect(200.0, 139.0, 204.0, 144.0, fill = 5)
        val o = rect(206.5, 139.0, 210.5, 144.0, fill = 6)
        val apostrophe = rect(204.6, 138.6, 205.4, 140.4, fill = 7)
        val lower = listOf(n, o, rect(120.0, 139.0, 124.0, 144.0, fill = 8), rect(260.0, 139.0, 264.0, 144.0, fill = 9))
        val lines = OutlineText.spots(PageDrawing(600.0, 800.0, emptyList(), staff, upper + lower + apostrophe, emptyList())).filter { it.kind == OutlineText.Kind.LYRICS }
        val second = lines.single { it.box.bottom == 144.0 }
        assertTrue(second.parts.any { it.left == 200.0 && it.right == 210.5 })
    }

    /**
     * A letter goes to the line whose middle is nearest, not to the first one it may be of: a
     * measure number written a little lower at the line's start took the small letters after a
     * capital, and "N'ou" was read as "N'" and "ou" (Lettre à France, measure 35).
     */
    @Test
    fun aLetterGoesToTheLineWhoseMiddleIsNearest() {
        val t = top + 7 * space
        val number = listOf(rect(70.0, t + 4.8, 74.0, t + 10.5, fill = 1), rect(75.0, t + 4.8, 79.0, t + 10.5, fill = 2))
        val capital = rect(100.0, t, 104.0, t + 7.4, fill = 3)
        val small = (0 until 3).map { rect(104.5 + 4.5 * it, t + 2.5, 108.5 + 4.5 * it, t + 7.4, fill = 4 + it) }
        val lines = OutlineText.spots(PageDrawing(600.0, 800.0, emptyList(), staff, number + capital + small, emptyList())).filter { it.kind == OutlineText.Kind.LYRICS }
        assertTrue(lines.any { line -> line.parts.any { it.left == 100.0 && it.right == 117.5 } })
    }

    /**
     * A letter drawn as a short line (an "l"), and the letters named as symbols before it, are of
     * the line of lyrics they stand on: the "l" broke the chain, and "Je l'" was never read.
     */
    @Test
    fun aLetterDrawnAsALineIsOfItsLine() {
        val t = top + 7 * space
        val b = top + 8 * space
        val named = listOf(DrawnGlyph("tuplet6", Box(90.0, t - 0.3 * space, 93.5, b)), DrawnGlyph("noteheadCircleX", Box(94.5, t, 98.5, b)))
        val l = DrawnLine(103.0, t - 0.3 * space, 103.0, b, 0.8)
        val letters = (0 until 4).map { rect(108.0 + 12 * it, t, 112.0 + 12 * it, b, fill = 92 + it) }
        val line = OutlineText.spots(PageDrawing(600.0, 800.0, named, staff + l, letters, emptyList())).single { it.kind == OutlineText.Kind.LYRICS }
        assertEquals(90.0, line.box.left, 1e-9)
    }

    /**
     * A word whose letters are all named as music symbols, far from the other words of its line,
     * is lyrics when it stands on the line's baseline: "ça", its "ç" a tuplet's 9 and its "a" a
     * circled x head, was never read (J'ai encore rêvé d'elle, measure 8). A symbol off the
     * baseline stays a symbol.
     */
    @Test
    fun aWordOfNamedLettersOnALinesBaselineIsLyrics() {
        val t = top + 7 * space
        val b = top + 8 * space
        val word = listOf(DrawnGlyph("tuplet9", Box(100.0, t, 103.8, b + 0.3 * space)), DrawnGlyph("noteheadCircleX", Box(104.3, t, 108.4, b)))
        val off = DrawnGlyph("noteheadBlack", Box(450.0, t - 0.6 * space, 455.0, b - 0.6 * space))
        val letters = (0 until 4).map { rect(200.0 + 12 * it, t, 204.0 + 12 * it, b, fill = 92 + it) }
        val lines = OutlineText.spots(PageDrawing(600.0, 800.0, word + off, staff, letters, emptyList())).filter { it.kind == OutlineText.Kind.LYRICS }
        assertEquals(listOf(100.0, 200.0), lines.map { it.box.left }.sorted())
        assertTrue(lines.none { it.box.right > 400.0 })
    }

    /**
     * A tie drawn as short straight pieces end to end, dipping down to a line of lyrics, is no
     * letter of it: each piece, short, was taken for a letter drawn as a line (an "l"), and the
     * whole tie joined the line, read as garbage (J'ai encore rêvé d'elle, measures 49-50).
     */
    @Test
    fun aTieDrawnInShortPiecesIsNoLetter() {
        val t = top + 7 * space
        val b = top + 8 * space
        val letters = (0 until 4).map { rect(108.0 + 10 * it, t, 112.0 + 10 * it, b, fill = 92 + it) }
        // from the note over the last syllable down past the letters' top and back up at 360
        val points = (0..80).map { i -> val x = 140.0 + 2.75 * i; Point(x, t + 2.4 - 8.4 * ((x - 250.0) / 110.0).let { it * it }) }
        val tie = points.zipWithNext { a, c -> DrawnLine(a.x, a.y, c.x, c.y, 0.3) }
        val line = OutlineText.spots(PageDrawing(600.0, 800.0, emptyList(), staff + tie, letters, emptyList())).single { it.kind == OutlineText.Kind.LYRICS }
        assertEquals(Box(108.0, t, 142.0, b), line.box)
    }

    /**
     * Verses stacked under a staff are all read, however many: each line right under the one
     * before it is a verse of the staff, past the depth where a first line is looked for (J'ai
     * encore rêvé d'elle, page 5: the second verse was never read).
     */
    @Test
    fun stackedVersesAreAllRead() {
        fun verse(t: Double, fill: Int) = (0 until 4).flatMap { text(100.0 + 40 * it, t, 125.0 + 40 * it, t + space, fill = fill + it) }
        // the staff's bottom at 120: verses 4, 5.8 and 7.6 spaces under it
        val verses = listOf(140.0, 149.0, 158.0)
        val lines = OutlineText.spots(PageDrawing(600.0, 800.0, emptyList(), staff, verses.flatMapIndexed { i, t -> verse(t, 100 + 10 * i) }, emptyList()))
            .filter { it.kind == OutlineText.Kind.LYRICS }
        assertEquals(verses.map { it + space }, lines.map { it.box.bottom }.sorted())
    }

    /**
     * Lyrics pushed down by a voice's low notes, 5.7 spaces under its staff (Né en 17 à
     * Leidenstadt, measures 31-33 and 73-80, never sung): where [Lyrics] takes them, so read.
     */
    @Test
    fun lyricsAsDeepAsLyricsAreTakenAreRead() {
        val t = top + 4 * space + 5.7 * space - space
        val verse = (0 until 4).flatMap { text(100.0 + 40 * it, t, 125.0 + 40 * it, t + space, fill = 100 + it) }
        val lines = OutlineText.spots(PageDrawing(600.0, 800.0, emptyList(), staff, verse, emptyList()))
        assertEquals(listOf(OutlineText.Kind.LYRICS to t + space), lines.map { it.kind to it.box.bottom })
    }

    /**
     * A short beam under the staff, its stems down, is no letter of the lyrics: one under measure
     * 54 of J'ai encore rêvé d'elle was read "ln" ("ns" on the tablet), a stray syllable.
     */
    @Test
    fun aBeamUnderTheStaffIsNoLyric() {
        val bottom = top + 4 * space
        val beam = DrawnShape(
            listOf(Point(300.0, bottom + 9.0), Point(313.0, bottom + 7.5), Point(313.0, bottom + 10.5), Point(300.0, bottom + 12.0), Point(300.0, bottom + 9.0)),
            curved = false, fill = 300,
        )
        val stems = listOf(DrawnLine(300.4, top + space, 300.4, bottom + 10.5, 0.4), DrawnLine(312.6, top + 2 * space, 312.6, bottom + 9.0, 0.4))
        val spots = OutlineText.spots(PageDrawing(600.0, 800.0, emptyList(), staff + stems, listOf(beam), emptyList()))
        assertEquals(emptyList<OutlineText.Spot>(), spots.filter { it.kind == OutlineText.Kind.LYRICS })
        // a letter touching it is still one (the "f" of an "mf" under a beam, J'te dis)
        val word = text(313.5, bottom + 8.0, 324.0, bottom + 14.0, fill = 301)
        val withWord = OutlineText.spots(PageDrawing(600.0, 800.0, emptyList(), staff + stems, listOf(beam) + word, emptyList()))
        assertEquals(listOf(boxOf(word)), withWord.filter { it.kind == OutlineText.Kind.LYRICS }.map { it.box })
    }

    /**
     * One fill whose outlines are on two verses (their hyphens drawn as one path) joins no two
     * lines: each outline is of the line it is on (J'ai encore rêvé d'elle, page 5: both verses
     * grown into one box were read as nothing).
     */
    @Test
    fun aFillAcrossTwoVersesJoinsNoLines() {
        fun verse(t: Double, fill: Int) = (0 until 4).flatMap { text(100.0 + 40 * it, t, 125.0 + 40 * it, t + space, fill = fill + it) }
        val hyphens = listOf(rect(130.0, 142.0, 134.0, 142.8, fill = 200), rect(130.0, 151.0, 134.0, 151.8, fill = 200))
        val lines = OutlineText.spots(PageDrawing(600.0, 800.0, emptyList(), staff, verse(140.0, 100) + verse(149.0, 110) + hyphens, emptyList()))
            .filter { it.kind == OutlineText.Kind.LYRICS }
        assertEquals(listOf(145.0, 154.0), lines.map { it.box.bottom }.sorted())
    }

    /** A word whose letters were all named as music symbols ("je" as a parenthesis and a circled x head) is read with its line. */
    @Test
    fun aWordOfNamedLettersIsReadWithItsLine() {
        val t = top + 7 * space
        val b = top + 8 * space
        val letters = (0 until 3).map { rect(100.0 + 12 * it, t, 104.0 + 12 * it, b, fill = 92 + it) }
        val named = listOf(DrawnGlyph("noteheadParenthesisRight", Box(150.0, t, 152.0, b + 0.3 * space)), DrawnGlyph("noteheadCircleX", Box(152.5, t, 156.5, b)))
        // a symbol alone at the lyrics' height, no letter by it, makes no line
        val alone = DrawnGlyph("noteheadCircleX", Box(400.0, t, 404.0, b))
        val lines = OutlineText.spots(PageDrawing(600.0, 800.0, named + alone, staff, letters, emptyList())).filter { it.kind == OutlineText.Kind.LYRICS }
        assertEquals(listOf(100.0 to 156.5), lines.map { it.box.left to it.box.right })
    }

    /**
     * Words read apart within one part come back each at its own place, so that each is sung on its
     * note; a word the reader cut ("S'" "aiment", close together) stays one.
     */
    @Test
    fun wordsReadApartInOnePartKeepTheirPlaces() {
        // letters 1 apart: one part, 100 to 159
        val part = (0 until 6).map { rect(100.0 + 10 * it, top + 7 * space, 109.0 + 10 * it, top + 8 * space, fill = 20) }
        val line = OutlineText.spots(PageDrawing(600.0, 800.0, emptyList(), staff, part, emptyList())).single { it.kind == OutlineText.Kind.LYRICS }
        val read = OutlineText.spreadWords(line, listOf(Triple(0.0, 4.0, "S'"), Triple(4.5, 25.0, "aiment"), Triple(32.0, 59.0, "tant")))
        assertEquals(listOf("S'aiment", "tant"), read.map { it.second })
        assertEquals(listOf(100.0 to 125.0, 132.0 to 159.0), read.map { it.first.left to it.first.right })
    }

    /** A line of lyrics between two systems (under the one, over the other) is read once. */
    @Test
    fun aLineBetweenTwoSystemsIsReadOnce() {
        val next = (0..4).map { DrawnLine(50.0, 160.0 + it * space, 550.0, 160.0 + it * space, 0.5) }
        val syllables = (0 until 3).map { text(100.0 + 60 * it, 138.0, 130.0 + 60 * it, 145.0, fill = 60 + it) }
        val page = PageDrawing(600.0, 800.0, emptyList(), staff + next, syllables.flatten(), emptyList())
        assertEquals(2, Staves.find(page).size)
        assertEquals(1, OutlineText.spots(page).count { it.kind == OutlineText.Kind.LYRICS })
    }

    /**
     * Words in a row of chord symbols ("To Coda" at the end of J'ai encore rêvé d'elle's measure
     * 63, on the line of the chords) are read: wider than a chord symbol, two words. Taken for
     * lyrics, the jump to the coda was never read.
     */
    @Test
    fun wideWordsInARowOfChordsAreRead() {
        val chords = (0 until 5).flatMap { text(100.0 + 60 * it, top - 2 * space, 120.0 + 60 * it, top - space, fill = 20 + it) }
        val toCoda = text(450.0, top - 2 * space, 500.0, top - space, fill = 30)
        val spots = OutlineText.spots(PageDrawing(600.0, 800.0, emptyList(), staff, chords + toCoda, emptyList()))
        assertEquals(listOf(boxOf(toCoda)), spots.filter { it.kind == OutlineText.Kind.WORDS }.map { it.box })
    }

    /**
     * Letters named as music symbols ("o", "d", "a" of "To Coda" named a circled x head, a
     * tuplet's 4, a double sharp: J'ai encore rêvé d'elle, page 6) go with the word they stand in:
     * the spot read held only "T" and "C".
     */
    @Test
    fun lettersNamedAsSymbolsGoWithTheirWord() {
        val t = rect(400.0, top - 2 * space, 405.0, top - space, fill = 40)
        val c = rect(410.0, top - 2 * space, 415.0, top - space, fill = 41)
        val named = listOf("noteheadCircleX", "tuplet4", "accidentalDoubleSharp").mapIndexed { i, name ->
            DrawnGlyph(name, Box(406.0 + 10 * i, top - 1.8 * space, 409.0 + 10 * i, top - space))
        }
        // a tuplet's number alone over the staff is no word
        val tuplet = DrawnGlyph("tuplet3", Box(200.0, top - 2 * space, 203.0, top - space))
        val spots = OutlineText.spots(PageDrawing(600.0, 800.0, named + tuplet, staff, listOf(t, c), emptyList()))
        assertEquals(listOf(Box(400.0, top - 2 * space, 429.0, top - space)), spots.filter { it.kind == OutlineText.Kind.WORDS }.map { it.box })
    }

    /**
     * A chord whose letters are all named as symbols, a "B" as a tuplet's 8 and its raised flat
     * as a flat, is read all the same: an accidental never follows a tuplet's number, raised by
     * it (Né en 17 à Leidenstadt, measures 62 and 64: the B♭ was never read). A tuplet's number
     * alone is still no text.
     */
    @Test
    fun aChordAllNamedAsSymbolsIsRead() {
        val b = DrawnGlyph("tuplet8", Box(200.0, top - 2.4 * space, 205.7, top - space))
        val flat = DrawnGlyph("accidentalFlat", Box(206.4, top - 2.8 * space, 209.2, top - 1.4 * space))
        val tuplet = DrawnGlyph("tuplet3", Box(300.0, top - 2.4 * space, 303.0, top - space))
        val spots = OutlineText.spots(PageDrawing(600.0, 800.0, listOf(b, flat, tuplet), staff, emptyList(), emptyList()))
        assertEquals(listOf(Box(200.0, top - 2.8 * space, 209.2, top - space)), spots.filter { it.kind == OutlineText.Kind.LYRICS }.map { it.box })
    }

    /**
     * A chord drawn as one outline whose letters are all named as symbols ("B♭7♯5" as a tuplet's
     * 9, a flat on its level, a raised 7 and a sharp, J'ai encore rêvé d'elle, measure 2) is read
     * all the same: the outline holds a tuplet's number and other symbols side by side. A slur
     * over two staccato dots holds no word.
     */
    @Test
    fun aChordDrawnAsOneOutlineAllNamedAsSymbolsIsRead() {
        val word = rect(302.0, top - 2.6 * space, 326.0, top - 0.8 * space, fill = 7)
        val named = listOf(
            DrawnGlyph("tuplet9", Box(303.0, top - 2.3 * space, 309.0, top - space)),
            DrawnGlyph("accidentalFlat", Box(309.6, top - 2.4 * space, 312.4, top - space)),
            DrawnGlyph("tuplet7", Box(313.0, top - 2.4 * space, 316.0, top - 1.5 * space)),
            DrawnGlyph("accidentalSharp", Box(317.0, top - 2.6 * space, 320.0, top - 1.2 * space)),
        )
        val slur = rect(100.0, top - 2.0 * space, 140.0, top - 0.5 * space, fill = 8)
        val dots = listOf(110.0, 130.0).map { DrawnGlyph("articStaccatoAbove", Box(it, top - 1.2 * space, it + 1.0, top - 1.0 * space)) }
        val spots = OutlineText.spots(PageDrawing(600.0, 800.0, named + dots, staff, listOf(word, slur), emptyList()))
        assertEquals(listOf(303.0 to 320.0), spots.filter { it.kind == OutlineText.Kind.LYRICS }.map { it.box.left to it.box.right })
    }

    /**
     * A chord and its raised number all named as tuplets' numbers ("F4" as a 9 and a 4, Né en 17 à
     * Leidenstadt, measure 70) is read too: a tuplet's number is never raised off the one before
     * it. A tuplet's number of two digits on one level stays a tuplet's.
     */
    @Test
    fun aChordAndItsNumberAllNamedAsSymbolsIsRead() {
        val f = DrawnGlyph("tuplet9", Box(200.0, top - 2.4 * space, 205.0, top - space))
        val four = DrawnGlyph("tuplet4", Box(205.6, top - 2.6 * space, 208.8, top - 1.5 * space))
        val one = DrawnGlyph("tuplet1", Box(300.0, top - 2.4 * space, 303.0, top - space))
        val two = DrawnGlyph("tuplet2", Box(303.4, top - 2.4 * space, 306.6, top - space))
        val spots = OutlineText.spots(PageDrawing(600.0, 800.0, listOf(f, four, one, two), staff, emptyList(), emptyList()))
        assertEquals(listOf(Box(200.0, top - 2.6 * space, 208.8, top - space)), spots.filter { it.kind == OutlineText.Kind.LYRICS }.map { it.box })
    }

    /** Words over the music ("To Coda") read from the pixels are directions, not lyrics. */
    @Test
    fun wordsReadAreDirections() {
        val read = OutlineText.withTexts(page, mapOf(boxOf(word) to "To Coda"))
        val words = Directions.read(read, Staves.find(read)).single().filterIsInstance<Words>()
        assertEquals(listOf("To Coda"), words.map { it.text })
    }

    /**
     * A letter of a line of lyrics named as a tuplet's number by its look (an "e" as a "6") is a
     * letter: two of them under measure 17 of J'ai encore rêvé d'elle made its last eighths a
     * triplet (2026-12-04). Once the line is read, the digits in it go; one outside it stays. What
     * went stays drawn, an outline: a chord's raised 4 so named was no more after its "A" (Né en 17
     * à Leidenstadt, measure 11: "A4" read "A").
     */
    @Test
    fun aTupletsNumberInALineOfLyricsIsALetter() {
        val line = Box(100.0, 278.0, 200.0, 286.0)
        val inLine = DrawnGlyph("tuplet6", Box(120.0, 279.0, 124.0, 285.0))
        val overNotes = DrawnGlyph("tuplet3", Box(120.0, 230.0, 124.0, 236.0))
        val head = DrawnGlyph("noteheadBlack", Box(150.0, 279.0, 155.0, 284.0))
        val page = PageDrawing(600.0, 800.0, listOf(inLine, overNotes, head), emptyList(), emptyList(), emptyList())
        val read = OutlineText.withLyrics(page, mapOf(line to listOf(Box(110.0, 278.0, 130.0, 286.0) to "si")))
        assertEquals(listOf(overNotes, head), read.glyphs)
        assertEquals(listOf(inLine.box), read.shapes.map { it.box })
    }

    /**
     * A word of letters whose capital only differs by its size (c, o, s, v, w, x, z), read all in
     * capitals in a line of small letters, is small letters: the text reader cannot tell them
     * apart ("à ses CÒ-tés", J'ai encore rêvé d'elle, measure 57). A capital beside other letters
     * ("Ou-vre") and a line all in capitals stay as read.
     */
    @Test
    fun aWordReadInCapitalsThatLookSmallIsSmall() {
        val line = Box(100.0, 278.0, 300.0, 286.0)
        fun word(i: Int, text: String) = Box(100.0 + 30 * i, 278.0, 125.0 + 30 * i, 286.0) to text
        val page = PageDrawing(600.0, 800.0, emptyList(), emptyList(), emptyList(), emptyList())
        val read = OutlineText.withLyrics(page, mapOf(line to listOf(word(0, "Ou-"), word(1, "ses"), word(2, "CÒ-"), word(3, "tés"))))
        assertEquals(listOf("Ou-", "ses", "cò-", "tés"), read.texts.map { it.text })
        val shouting = OutlineText.withLyrics(page, mapOf(line to listOf(word(0, "SES"), word(1, "COS"))))
        assertEquals(listOf("SES", "COS"), shouting.texts.map { it.text })
    }

    /**
     * In a row of chord symbols, a part not read as a chord is read again alone, drawn larger: the
     * small raised signs of "Cm7(b5)" and "F7" side by side were read "Cm765) 7", the F lost, and
     * drawn half as large again they read "Cm7b5) F7" (J'ai encore rêvé d'elle, measure 26).
     */
    @Test
    fun aPartOfARowOfChordsNotReadAsOneIsReadAgain() {
        fun at(x: Double) = Box(x, 600.0, x + 20.0, 610.0)
        fun again(vararg words: Pair<Box, String>) = OutlineText.toReadAgain(mapOf(at(0.0) to words.toList())).values.single()
        assertEquals(listOf(1), again(at(437.0) to "Cm765)", at(496.0) to "7"))
        // a row of chords read right, a line of lyrics: nothing read again
        assertEquals(emptyList<Int>(), again(at(437.0) to "Cm765)", at(496.0) to "F7"))
        assertEquals(emptyList<Int>(), again(at(100.0) to "A", at(130.0) to "la", at(160.0) to "claire", at(190.0) to "fon-"))
    }

    /**
     * A row of chords is judged whole, its chords far apart each a line of its own: a lone "C" read
     * "[6" and "C4 C" read "Cc" are read again (Né en 17 à Leidenstadt, measures 57 and 67: no chord there).
     * A line of lyrics under it is no part of it.
     */
    @Test
    fun aRowOfChordsIsJudgedOverAllItsLines() {
        fun at(x: Double, y: Double = 40.0) = Box(x, y, x + 12.0, y + 8.0)
        val lines = mapOf(
            at(83.0) to listOf(at(83.0) to "Cc"), at(168.0) to listOf(at(168.0) to "[6"), at(255.0) to listOf(at(255.0) to "Dm"),
            at(412.0) to listOf(at(412.0) to "F/C"), at(492.0) to listOf(at(492.0) to "C"),
            at(80.0, 100.0) to listOf(at(80.0, 100.0) to "tais", at(110.0, 100.0) to "né"),
        )
        val again = OutlineText.toReadAgain(lines)
        assertEquals(listOf(0), again[at(83.0)])
        assertEquals(listOf(0), again[at(168.0)])
        assertEquals(emptyList<Int>(), again[at(255.0)])
        assertEquals(emptyList<Int>(), again[at(80.0, 100.0)])
    }
}
