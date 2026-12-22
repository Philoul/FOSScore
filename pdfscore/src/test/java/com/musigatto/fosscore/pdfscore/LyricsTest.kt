package com.musigatto.fosscore.pdfscore

import com.musigatto.fosscore.pdfscore.music.Chord
import com.musigatto.fosscore.pdfscore.music.Lyric
import com.musigatto.fosscore.pdfscore.music.Lyric.Syllabic
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricsTest {
    private val space = 5.0
    private val top = 100.0
    private val g4 = top + 3 * space

    private val staffLines = (0..4).map { DrawnLine(50.0, top + it * space, 550.0, top + it * space, 0.5) }
    private val clef = DrawnGlyph("gClef", Box(55.0, top - 1.5 * space, 55.0 + 2.7 * space, top + 5.5 * space))

    private fun head(x: Double) = DrawnGlyph("noteheadBlack", Box(x, g4 - space / 2, x + 1.3 * space, g4 + space / 2))
    private fun stem(head: DrawnGlyph) = DrawnLine(head.box.right, head.box.centerY, head.box.right, head.box.centerY - 3.5 * space, 0.5)

    /** Each note's lyric, left to right, null when it has none. */
    private fun sung(heads: List<DrawnGlyph>, texts: List<DrawnText>, lines: List<DrawnLine> = emptyList()): List<Lyric?> {
        val page = PageDrawing(600.0, 800.0, listOf(clef) + heads, staffLines + heads.map { stem(it) } + lines, emptyList(), texts)
        val reading = StaffNotes.read(page, Staves.find(page)).single().single()
        val attached = Lyrics.attach(page, listOf(reading to Rhythms.read(page, reading)))
        return attached.single().second.flatMap { m -> m.events.map { (it.event as Chord).lyrics.firstOrNull() } }
    }

    /** A syllable written under each note: the hyphen at a syllable's end says the word goes on. */
    @Test
    fun syllablesUnderTheNotesAreTheirLyrics() {
        val heads = listOf(head(100.0), head(130.0), head(160.0))
        val under = top + 4 * space + 3 * space
        val texts = listOf(
            DrawnText("Lu-", "font_1", 99.0, under, 10.0),
            DrawnText("cie", "font_1", 129.0, under, 10.0),
            DrawnText("vit,", "font_1", 160.0, under, 10.0),
        )
        assertEquals(
            listOf(Lyric("Lu", Syllabic.BEGIN), Lyric("cie", Syllabic.END), Lyric("vit,", Syllabic.SINGLE)),
            sung(heads, texts),
        )
    }

    /** Lyrics over a piano staff (a song's words written over its accompaniment) go with the notes under them. */
    @Test
    fun wordsOverTheStaffAreItsLyrics() {
        val heads = listOf(head(100.0), head(130.0))
        val over = top - 2 * space
        val texts = listOf(DrawnText("je", "font_1", 100.0, over, 10.0), DrawnText("sais", "font_1", 128.0, over, 10.0))
        assertEquals(listOf(Lyric("je", Syllabic.SINGLE), Lyric("sais", Syllabic.SINGLE)), sung(heads, texts))
    }

    /** Words close together come as one run of text: each word goes to the note it stands by. */
    @Test
    fun aRunOfWordsIsSplitOverItsNotes() {
        val heads = listOf(head(100.0), head(115.0), head(140.0))
        val under = top + 4 * space + 3 * space
        val texts = listOf(DrawnText("on  vit,  Lu-", "font_1", 99.0, under, 10.0), DrawnText("cie", "font_1", 139.0, under, 10.0))
        assertEquals(
            listOf(Lyric("on", Syllabic.SINGLE), Lyric("vit,", Syllabic.SINGLE), Lyric("Lu", Syllabic.BEGIN)),
            sung(heads, texts).take(3),
        )
    }

    /** A font's ligature ("ﬁ" as one glyph) is read as its letters: the lyric is the word. */
    @Test
    fun ligaturesAreTheirLetters() {
        val heads = listOf(head(100.0))
        val texts = listOf(DrawnText("ﬁn", "font_1", 100.0, top + 7 * space, 10.0))
        assertEquals(listOf(Lyric("fin", Syllabic.SINGLE)), sung(heads, texts))
    }

    /** The staff read with its lyrics: its measures, each with its notes' lyrics and its syllables with no note. */
    private fun attached(heads: List<DrawnGlyph>, texts: List<DrawnText>, singers: List<Staff> = emptyList()): List<MeasureReading> {
        val page = PageDrawing(600.0, 800.0, listOf(clef) + heads, staffLines + heads.map { stem(it) }, emptyList(), texts)
        val reading = StaffNotes.read(page, Staves.find(page)).single().single()
        return Lyrics.attach(page, listOf(reading to Rhythms.read(page, reading)), singers).single().second
    }

    private fun lyricsOf(measures: List<MeasureReading>) = measures.flatMap { m -> m.events.map { (it.event as Chord).lyrics } }

    /**
     * Two lines of lyrics under a staff are two verses, each sung on the notes by itself: mixed,
     * the words of one took the notes of the other (Je suis malade 37 -> 100 of 102 measures).
     */
    @Test
    fun twoLinesUnderAStaffAreTwoVerses() {
        val heads = listOf(head(100.0), head(130.0))
        val first = top + 6 * space
        val second = first + 2.2 * space
        val texts = listOf(
            DrawnText("la", "font_1", 100.0, first, 10.0), DrawnText("li", "font_1", 130.0, first, 10.0),
            DrawnText("lo", "font_1", 100.0, second, 10.0), DrawnText("lu", "font_1", 130.0, second, 10.0),
        )
        assertEquals(
            listOf(
                listOf(Lyric("la", Syllabic.SINGLE, 1), Lyric("lo", Syllabic.SINGLE, 2)),
                listOf(Lyric("li", Syllabic.SINGLE, 1), Lyric("lu", Syllabic.SINGLE, 2)),
            ),
            lyricsOf(attached(heads, texts)),
        )
    }

    /**
     * Over the staff, verse 1 is the line nearest it (Lettre à France); a word or two alone on a
     * line (a word read between the lyrics and the staff) comes after the lines of lyrics.
     */
    @Test
    fun overTheStaffTheNearestLineIsVerseOne() {
        val heads = listOf(head(100.0), head(130.0), head(160.0))
        fun line(y: Double, vararg words: String) = words.mapIndexed { i, w -> DrawnText(w, "font_1", 100.0 + 30 * i, y, 10.0) }
        val texts = line(top - 1.5 * space, "Dé") + line(top - 3 * space, "a", "b", "c") + line(top - 5 * space, "do", "re", "mi")
        assertEquals(
            listOf(Lyric("a", Syllabic.SINGLE, 1), Lyric("do", Syllabic.SINGLE, 2), Lyric("Dé", Syllabic.SINGLE, 3)),
            lyricsOf(attached(heads, texts)).first(),
        )
    }

    /**
     * A syllable with no note under it (lyrics written over a piano part that does not play the
     * melody) is kept where it is written, in its measure: J'te l'dis quand même's lyrics were lost.
     */
    @Test
    fun aSyllableWithNoNoteUnderItIsKeptWhereItIsWritten() {
        val measures = attached(listOf(head(100.0)), listOf(DrawnText("loin", "font_1", 99.0, top + 7 * space, 10.0), DrawnText("d'ici", "font_1", 300.0, top + 7 * space, 10.0)))
        assertEquals(listOf(listOf(Lyric("loin", Syllabic.SINGLE))), lyricsOf(measures))
        val floating = measures.flatMap { it.lyrics }.single()
        assertEquals(Lyric("d'ici", Syllabic.SINGLE), floating.lyric)
        assertTrue(floating.x > 300.0 && floating.x < 320.0)
    }

    /**
     * A word read from the pixels has its width: its middle is known. Two syllables read as one
     * ("Pour-quoi") are placed by their share of its letters, each on its note.
     */
    @Test
    fun aWordReadFromThePixelsIsPlacedByItsLetters() {
        val heads = listOf(head(107.0), head(128.0))
        val read = DrawnText("Pour-quoi", DrawnText.READ_LYRICS_FONT, 100.0, top + 7 * space, 8.0, width = 40.0)
        assertEquals(listOf(Lyric("Pour", Syllabic.BEGIN), Lyric("quoi", Syllabic.END)), sung(heads, listOf(read)))
    }

    /**
     * A word held over several notes, its line drawn after it ("croire___", J'ai encore rêvé d'elle,
     * measure 63), is written from its first note, not centred under it: it goes to the note at its
     * start (it went to the next sixteenth, under its middle). Without the line, its middle says.
     */
    @Test
    fun aWordWithItsLineGoesToTheNoteAtItsStart() {
        val y = top + 7 * space
        val word = DrawnText("croire", DrawnText.READ_LYRICS_FONT, 131.0, y, 8.0, width = 25.0)
        val line = DrawnLine(158.0, y + 0.5, 175.0, y + 0.5, 0.5)
        assertEquals(listOf(Lyric("croire", Syllabic.SINGLE), null), sung(listOf(head(130.0), head(142.0)), listOf(word), listOf(line)))
        assertEquals(listOf(null, Lyric("croire", Syllabic.SINGLE)), sung(listOf(head(130.0), head(142.0)), listOf(word)))
    }

    /**
     * Two words printed tight, one of them elided, read as one ("Jet'aime" for "Je t'aime", J'ai
     * encore rêvé d'elle, measure 64) under two free notes: each word on its note, the elided one
     * from its letter before the apostrophe. Under one note, the word stays whole ("aujourd'hui").
     */
    @Test
    fun twoWordsReadAsOneAtAnElisionGoToTheirNotes() {
        val read = DrawnText("Jet'aime", DrawnText.READ_LYRICS_FONT, 128.0, top + 7 * space, 8.0, width = 32.0)
        assertEquals(listOf(Lyric("Je", Syllabic.SINGLE), Lyric("t'aime", Syllabic.SINGLE)), sung(listOf(head(130.0), head(146.0)), listOf(read)))
        val whole = DrawnText("aujourd'hui", DrawnText.READ_LYRICS_FONT, 128.0, top + 7 * space, 8.0, width = 44.0)
        assertEquals(listOf(Lyric("aujourd'hui", Syllabic.SINGLE)), sung(listOf(head(148.0)), listOf(whole)))
    }

    /**
     * A chord symbol, a dynamic or a melisma's line read from the pixels is no syllable; a lone
     * capital on a line of words is a word.
     */
    @Test
    fun chordsAndDynamicsReadAreNoLyrics() {
        val heads = listOf(head(100.0), head(130.0), head(160.0), head(190.0), head(220.0), head(250.0))
        val over = top - 2 * space
        val texts = listOf("Gm", "mp", "___", "A", "toi", "seul").mapIndexed { i, w -> DrawnText(w, DrawnText.READ_LYRICS_FONT, 98.0 + 30 * i, over, 8.0, width = 8.0) }
        assertEquals(listOf(null, null, null, Lyric("A", Syllabic.SINGLE), Lyric("toi", Syllabic.SINGLE), Lyric("seul", Syllabic.SINGLE)), sung(heads, texts))
    }

    /**
     * What is written over a staff that has its lyrics under it is no lyrics: chord symbols,
     * directions (J'ai encore rêvé d'elle: the chords over the voice were sung as a verse, written
     * on the lyrics' line).
     */
    @Test
    fun overAStaffWithLyricsUnderItNothingIsSung() {
        val heads = listOf(head(100.0), head(130.0), head(160.0))
        val texts = listOf("Juste", "pour", "toi").mapIndexed { i, w -> DrawnText(w, "font_1", 100.0 + 30 * i, top + 7 * space, 10.0) } +
            listOf("Ebm", "Gb", "Ab").mapIndexed { i, w -> DrawnText(w, "font_1", 100.0 + 30 * i, top - 2 * space, 10.0) }
        assertEquals(listOf(listOf("Juste"), listOf("pour"), listOf("toi")), lyricsOf(attached(heads, texts)).map { l -> l.map { it.text } })
    }

    /**
     * A row over a staff made mostly of chord symbols is no line of lyrics, even with a chord
     * misread among them ("E b7"): its words were sung, one by one.
     */
    @Test
    fun aRowOfChordSymbolsIsNoLyrics() {
        val heads = listOf(head(100.0), head(130.0), head(160.0), head(190.0))
        val texts = listOf("E", "Gb/Ab", "Db", "Bb7").mapIndexed { i, w -> DrawnText(w, "font_1", 100.0 + 30 * i, top - 2 * space, 10.0) }
        assertEquals(listOf(emptyList<Lyric>(), emptyList(), emptyList(), emptyList()), lyricsOf(attached(heads, texts)))
    }

    /**
     * Verses stacked under a staff are all its verses, however deep, even nearer the staff under
     * them: each line right under the one before goes on the staff's lyrics (J'ai encore rêvé
     * d'elle, page 5: the second verse was lost).
     */
    @Test
    fun stackedVersesAreAllSung() {
        val heads = listOf(head(100.0), head(130.0))
        val bottom = top + 4 * space
        val texts = listOf(3.5, 6.0, 8.5).flatMapIndexed { v, depth ->
            listOf(DrawnText("a$v", "font_1", 100.0, bottom + depth * space, 10.0), DrawnText("b$v", "font_1", 130.0, bottom + depth * space, 10.0))
        }
        // a staff under the verses, nearer the last ones than this staff
        val below = Staff((0..4).map { bottom + 11 * space + it * space }, 50.0, 550.0)
        val own = Staff((0..4).map { top + it * space }, 50.0, 550.0)
        assertEquals(
            listOf(listOf("a0" to 1, "a1" to 2, "a2" to 3), listOf("b0" to 1, "b1" to 2, "b2" to 3)),
            lyricsOf(attached(heads, texts, listOf(own, below))).map { l -> l.map { it.text to it.number } },
        )
        // and with no staff under them
        assertEquals(
            listOf(listOf("a0" to 1, "a1" to 2, "a2" to 3), listOf("b0" to 1, "b1" to 2, "b2" to 3)),
            lyricsOf(attached(heads, texts)).map { l -> l.map { it.text to it.number } },
        )
    }

    /** A text with no letter ("|", a melisma's line read from the pixels) is no syllable; a hyphen still says the word goes on. */
    @Test
    fun aTextWithNoLetterIsNoSyllable() {
        val heads = listOf(head(100.0), head(130.0), head(160.0))
        val under = top + 7 * space
        val texts = listOf(DrawnText("Lu", "font_1", 100.0, under, 10.0), DrawnText("-", "font_1", 118.0, under, 10.0), DrawnText("cie", "font_1", 130.0, under, 10.0), DrawnText("|", "font_1", 162.0, under, 10.0))
        assertEquals(listOf(Lyric("Lu", Syllabic.BEGIN), Lyric("cie", Syllabic.END), null), sung(heads, texts))
    }

    /** A line of lyrics nearer the staff of another system (over it) is that system's, not this one's (under). */
    @Test
    fun aLineBetweenTwoSystemsGoesToTheNearestStaff() {
        val below = Staff((0..4).map { top + 11 * space + it * space }, 50.0, 550.0)
        // 4 spaces under this staff (in its lyrics), 3 over the next system's
        val text = DrawnText("loin", "font_1", 99.0, top + 8 * space, 10.0)
        val own = Staff((0..4).map { top + it * space }, 50.0, 550.0)
        val measures = attached(listOf(head(100.0)), listOf(text), listOf(own, below))
        assertEquals(listOf(emptyList<Lyric>()), lyricsOf(measures))
        assertEquals(emptyList<PlacedLyric>(), measures.flatMap { it.lyrics })
        // without the next system, it is this staff's
        assertEquals(listOf(listOf(Lyric("loin", Syllabic.SINGLE))), lyricsOf(attached(listOf(head(100.0)), listOf(text), listOf(own))))
    }

    /**
     * A keyboard's left hand (the lower staff of its brace) sings nothing: the words under it are
     * the next system's, over its voice (Lucie: a line of another verse read under the piano).
     */
    @Test
    fun aKeyboardsLeftHandSingsNothing() {
        val low = top + 10 * space
        val lines = staffLines + (0..4).map { DrawnLine(50.0, low + it * space, 550.0, low + it * space, 0.5) }
        val bass = DrawnGlyph("fClef", Box(55.0, low, 55.0 + 2.7 * space, low + 3 * space))
        val note = DrawnGlyph("noteheadBlack", Box(100.0, low + 1.5 * space, 106.5, low + 2.5 * space))
        val text = DrawnText("loin", "font_1", 99.0, low + 7 * space, 10.0)
        val brace = DrawnGlyph("brace", Box(42.0, top - 1.0, 48.0, low + 4 * space + 1.0))
        val page = PageDrawing(600.0, 800.0, listOf(brace, clef, head(100.0), bass, note), lines + stem(head(100.0)) + stem(note), emptyList(), listOf(text))
        val system = StaffNotes.read(page, Staves.find(page)).single()
        val attached = Lyrics.attach(page, system.map { it to Rhythms.read(page, it) }, braces = listOf(0..1))
        assertEquals(emptyList<Lyric>(), attached.flatMap { (_, m) -> m.flatMap { it.events.flatMap { e -> (e.event as Chord).lyrics } + it.lyrics.map { l -> l.lyric } } })
    }

    /**
     * A syllable after the system's last barline is sung in its last measure: in a measure of its
     * own, it made one measure more, and every measure after it came one late (Lucie, read by MuPDF).
     */
    @Test
    fun aSyllableAfterTheLastBarlineIsInTheLastMeasure() {
        val barlines = listOf(250.0, 550.0).map { DrawnLine(it, top, it, top + 4 * space, 0.8) }
        val heads = listOf(head(100.0), head(300.0))
        val texts = listOf(DrawnText("fin", "font_1", 556.0, top + 7 * space, 10.0))
        val page = PageDrawing(600.0, 800.0, listOf(clef) + heads, staffLines + barlines + heads.map { stem(it) }, emptyList(), texts)
        val reading = StaffNotes.read(page, Staves.find(page)).single().single()
        val measures = Lyrics.attach(page, listOf(reading to Rhythms.read(page, reading))).single().second
        assertEquals(listOf(1), measures.filter { it.lyrics.isNotEmpty() }.map { it.index })
        assertEquals(listOf(0, 1), measures.map { it.index })
    }

    /** A measure number, a tempo's "= 62", a direction and an instrument's name are no lyrics. */
    @Test
    fun numbersTemposDirectionsAndNamesAreNoLyrics() {
        val heads = listOf(head(100.0), head(130.0))
        val over = top - 2 * space
        val texts = listOf(
            DrawnText("23", "font_1", 52.0, over, 8.0),
            // a measure number as MuPDF writes it
            DrawnText("1 2", "font_1", 56.0, over, 8.0),
            DrawnText("= 62", "font_4", 100.0, over, 12.0),
            DrawnText("Rall.", "font_4", 128.0, over, 12.0),
            DrawnText("Pia.", "font_1", 20.0, g4, 12.0),
        )
        assertEquals(listOf<Lyric?>(null, null), sung(heads, texts))
        // nor sung where no note is
        assertEquals(emptyList<PlacedLyric>(), attached(heads, texts).flatMap { it.lyrics })
    }

    /**
     * A row of chords of one letter ("D", "A", "G" with a "Bm") is no lyrics either, a measure's
     * number before it or not (Né en 17 à Leidenstadt: its chords were sung in place of its words).
     */
    @Test
    fun aRowOfLoneCapitalChordsIsNoLyrics() {
        val heads = listOf(head(100.0), head(130.0), head(160.0), head(190.0))
        val texts = listOf("25", "D", "A", "Bm", "G").mapIndexed { i, w -> DrawnText(w, "ocr-lyrics", 70.0 + 30 * i, top - 2 * space, 8.0, width = 5.0) }
        assertEquals(listOf(emptyList<Lyric>(), emptyList(), emptyList(), emptyList()), lyricsOf(attached(heads, texts)))
    }

    /**
     * A lone capital on a row of chords read from the pixels is a chord too: the row is judged
     * with the chords set aside as no syllable (Né en 17 à Leidenstadt, measure 10: the "G" after
     * "G/B A/C# Bm7" was a chord and a lyric).
     */
    @Test
    fun aLoneCapitalAmongChordsReadIsNoLyric() {
        val heads = listOf(head(100.0), head(130.0), head(160.0), head(190.0))
        val texts = listOf("G/B", "A/C#", "Bm7", "G").mapIndexed { i, w -> DrawnText(w, DrawnText.READ_LYRICS_FONT, 98.0 + 30 * i, top - 2 * space, 8.0, width = 8.0) }
        assertEquals(listOf(emptyList<Lyric>(), emptyList(), emptyList(), emptyList()), lyricsOf(attached(heads, texts)))
    }

    /**
     * Lyrics a little more than five spaces under their staff, nearer it than the staff under
     * them, are its lyrics (Né en 17 à Leidenstadt, from page 3: the words were lost).
     */
    @Test
    fun lyricsFarUnderTheirStaffAreSung() {
        val heads = listOf(head(100.0), head(130.0))
        val bottom = top + 4 * space
        val texts = listOf(DrawnText("loin", "font_1", 100.0, bottom + 5.2 * space, 10.0), DrawnText("d'ici", "font_1", 130.0, bottom + 5.2 * space, 10.0))
        val below = Staff((0..4).map { bottom + 11 * space + it * space }, 50.0, 550.0)
        val own = Staff((0..4).map { top + it * space }, 50.0, 550.0)
        assertEquals(listOf(listOf("loin"), listOf("d'ici")), lyricsOf(attached(heads, texts, listOf(own, below))).map { l -> l.map { it.text } })
    }

    /**
     * A song: a voice over a piano. What is written between the piano's two staves (accents,
     * dynamics read as letters) is not sung (Né en 17 à Leidenstadt: "ws de eV" in the piano part).
     */
    @Test
    fun betweenThePianoStavesUnderAVoiceNothingIsSung() {
        val tops = listOf(top, top + 15 * space, top + 25 * space)
        val lines = tops.flatMap { t -> (0..4).map { DrawnLine(50.0, t + it * space, 550.0, t + it * space, 0.5) } } +
            listOf(DrawnLine(50.0, tops[0], 50.0, tops[2] + 4 * space, 0.5), DrawnLine(550.0, tops[0], 550.0, tops[2] + 4 * space, 0.5))
        val clefs = tops.map { t -> DrawnGlyph("gClef", Box(55.0, t - 1.5 * space, 55.0 + 2.7 * space, t + 5.5 * space)) }
        fun headOn(t: Double, x: Double) = DrawnGlyph("noteheadBlack", Box(x, t + 2.5 * space, x + 1.3 * space, t + 3.5 * space))
        val heads = tops.flatMap { t -> listOf(headOn(t, 100.0), headOn(t, 130.0)) }
        val between = tops[1] + 4 * space + 3 * space
        val texts = listOf(DrawnText("ws", "ocr-lyrics", 100.0, between, 8.0, width = 8.0), DrawnText("de", "ocr-lyrics", 130.0, between, 8.0, width = 8.0))
        val page = PageDrawing(600.0, 800.0, clefs + heads, lines + heads.map { DrawnLine(it.box.right, it.box.centerY, it.box.right, it.box.centerY - 3.5 * space, 0.5) }, emptyList(), texts)
        val readings = StaffNotes.read(page, Staves.find(page)).single()
        assertEquals(3, readings.size)
        val attached = Lyrics.attach(page, readings.map { it to Rhythms.read(page, it) }, braces = listOf(1..2))
        assertEquals(emptyList<Lyric>(), attached[1].second.flatMap { m -> m.events.flatMap { (it.event as Chord).lyrics } + m.lyrics.map { it.lyric } })
    }

    /**
     * "a tempo" read as two words under the staff (Né en 17 à Leidenstadt, measure 5: its "a"
     * sung): the "a" is of the direction, no lyric.
     */
    @Test
    fun theAOfATempoReadApartIsNoLyric() {
        val heads = listOf(head(100.0), head(130.0))
        val under = top + 4 * space + 3 * space
        val texts = listOf(
            DrawnText("Je", "ocr-lyrics", 99.0, under, 8.0, width = 8.0),
            DrawnText("a", "ocr-lyrics", 130.0, under, 8.0, width = 4.0),
            DrawnText("tempo", "ocr-lyrics", 137.0, under, 8.0, width = 22.0),
        )
        assertEquals(listOf(Lyric("Je", Syllabic.SINGLE), null), sung(heads, texts))
    }

    /**
     * Words over a staff and a stray word read under it: the words over it are sung, never mixed
     * with the stray one (J'te l'dis quand même, measures 55-56: "fu" read under the staff took
     * the place of the words over it).
     */
    @Test
    fun aStrayWordUnderTheStaffLeavesTheWordsOverIt() {
        val heads = listOf(head(100.0), head(130.0))
        val texts = listOf(
            DrawnText("Je", "font_1", 100.0, top - 2 * space, 10.0),
            DrawnText("t'aime", "font_1", 128.0, top - 2 * space, 10.0),
            DrawnText("fu", "font_1", 140.0, top + 4 * space + 5.5 * space, 10.0),
        )
        assertEquals(listOf(listOf("Je"), listOf("t'aime")), lyricsOf(attached(heads, texts)).map { l -> l.map { it.text } })
    }
}
