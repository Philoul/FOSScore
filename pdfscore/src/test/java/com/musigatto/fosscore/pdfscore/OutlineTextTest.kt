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

    /** Words over the music ("To Coda") read from the pixels are directions, not lyrics. */
    @Test
    fun wordsReadAreDirections() {
        val read = OutlineText.withTexts(page, mapOf(boxOf(word) to "To Coda"))
        val words = Directions.read(read, Staves.find(read)).single().filterIsInstance<Words>()
        assertEquals(listOf("To Coda"), words.map { it.text })
    }
}
