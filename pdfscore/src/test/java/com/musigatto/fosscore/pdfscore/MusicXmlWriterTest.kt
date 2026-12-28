package com.musigatto.fosscore.pdfscore

import com.musigatto.fosscore.pdfscore.music.Articulation
import com.musigatto.fosscore.pdfscore.music.BeamMark
import com.musigatto.fosscore.pdfscore.music.Chord
import com.musigatto.fosscore.pdfscore.music.BarStyle
import com.musigatto.fosscore.pdfscore.music.Clef
import com.musigatto.fosscore.pdfscore.music.Duration
import com.musigatto.fosscore.pdfscore.music.Event
import com.musigatto.fosscore.pdfscore.music.Fraction
import com.musigatto.fosscore.pdfscore.music.Key
import com.musigatto.fosscore.pdfscore.music.Lyric
import com.musigatto.fosscore.pdfscore.music.NoteType
import com.musigatto.fosscore.pdfscore.music.Pitch
import com.musigatto.fosscore.pdfscore.music.Rest
import com.musigatto.fosscore.pdfscore.music.Stem
import com.musigatto.fosscore.pdfscore.music.TimeSignature
import org.junit.Assert.assertEquals
import org.junit.Test
import org.w3c.dom.Document
import org.w3c.dom.Element
import javax.xml.parsers.DocumentBuilderFactory

class MusicXmlWriterTest {
    private val treble = Clef(Clef.Sign.G, 2)
    private val bass = Clef(Clef.Sign.F, 4)

    private fun box(x: Double) = Box(x, 100.0, x + 6.0, 105.0)
    private fun staffBox(n: Int) = StaffBox(n, 50.0, 300.0, 100.0, 120.0, 5.0, 70.0)

    private fun placed(event: Event, x: Double) = PlacedEvent(event, box(x))

    private fun chord(vararg pitches: Pitch, type: NoteType, onset: Fraction, voice: Int = 1, stem: Stem = Stem.UP, tuplet: Fraction = Fraction.of(1)) =
        Chord(pitches.toList(), Duration(type, tuplet = tuplet), stem, onset, voice)

    private fun staff(n: Int, events: List<PlacedEvent>, clef: Clef = treble, key: Key = Key(0), time: TimeSignature? = TimeSignature(3, 4), changes: List<Change<Clef>> = emptyList()) =
        MeasureStaff(staffBox(n), clef, key, time, changes, events)

    private fun parse(xml: String): Document {
        val factory = DocumentBuilderFactory.newInstance()
        factory.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false)
        return factory.newDocumentBuilder().parse(xml.byteInputStream())
    }

    private fun Document.all(tag: String): List<Element> = getElementsByTagName(tag).let { list -> (0 until list.length).map { list.item(it) as Element } }
    private fun Element.all(tag: String): List<Element> = getElementsByTagName(tag).let { list -> (0 until list.length).map { list.item(it) as Element } }
    private fun Element.text(tag: String): String? = all(tag).firstOrNull()?.textContent

    /**
     * A voice read longer than its measure (a misread rest, sixteenths read as eighths) keeps no
     * more than the measure: what starts at its end or after is left out, what crosses it is
     * shortened to fit (a note is heard, a little shorter), so the measure keeps its length.
     * Written in full, the measure lasted longer than its time signature and the player went back
     * and forth (J'te l'dis quand même, 2026-11-18).
     */
    /**
     * A first measure shorter than its time (a pickup) is measure 0, as the PDF numbers it: the
     * comparative view showed the measures of the music read one number past the PDF's (Né en 17
     * à Leidenstadt, 2026-12-07). The ids keep the measures' places.
     */
    @Test
    fun aPickupIsMeasureZero() {
        val pickup = listOf(placed(chord(Pitch(4, 4), type = NoteType.QUARTER, onset = Fraction.ZERO), 100.0))
        val whole = listOf(placed(chord(Pitch(4, 4), type = NoteType.HALF, onset = Fraction.ZERO, ), 100.0), placed(chord(Pitch(4, 4), type = NoteType.QUARTER, onset = Fraction.of(1, 2)), 150.0))
        fun measures(first: List<PlacedEvent>) = listOf(
            ScoreMeasure(1, 0, newSystem = true, newPage = true, staves = listOf(staff(1, first))),
            ScoreMeasure(2, 0, newSystem = false, newPage = false, staves = listOf(staff(1, whole))),
        )
        val withPickup = parse(MusicXmlWriter.write(ScoreReading(listOf(Part(1)), measures(pickup)))).all("measure")
        assertEquals(listOf("0", "1"), withPickup.map { it.getAttribute("number") })
        assertEquals(listOf("yes", ""), withPickup.map { it.getAttribute("implicit") })
        assertEquals(listOf(ScoreReading.measureId(1), ScoreReading.measureId(2)), withPickup.map { it.getAttribute("id") })
        // a whole first measure is measure 1
        val without = parse(MusicXmlWriter.write(ScoreReading(listOf(Part(1)), measures(whole)))).all("measure")
        assertEquals(listOf("1", "2"), without.map { it.getAttribute("number") })
    }

    @Test
    fun measuresAreNumberedAsThePdfPrintsThem() {
        val pickup = listOf(placed(chord(Pitch(4, 4), type = NoteType.QUARTER, onset = Fraction.ZERO), 100.0))
        val whole = listOf(placed(chord(Pitch(4, 4), type = NoteType.WHOLE, onset = Fraction.ZERO), 100.0))
        // a pickup, then systems starting at ranks 2, 3 and 4 with the numbers [printed] over them
        fun numbers(vararg printed: Int?) = parse(MusicXmlWriter.write(ScoreReading(listOf(Part(1)), listOf(
            ScoreMeasure(1, 0, newSystem = true, newPage = true, staves = listOf(staff(1, pickup))),
        ) + printed.mapIndexed { i, n -> ScoreMeasure(i + 2, 0, newSystem = true, newPage = false, staves = listOf(staff(1, whole)), printed = n) })))
            .all("measure").map { it.getAttribute("number") }
        // the PDF counts the pickup as measure 1: so does the MusicXML
        assertEquals(listOf("1", "2", "3", "4"), numbers(2, 3, 4))
        // it counts it as 0
        assertEquals(listOf("0", "1", "2", "3"), numbers(1, 2, 3))
        // one misread number does not count against the two others
        assertEquals(listOf("0", "1", "2", "3"), numbers(1, 7, 3))
        // none printed: a pickup is measure 0
        assertEquals(listOf("0", "1", "2", "3"), numbers(null, null, null))
    }

    @Test
    fun aVoiceLongerThanItsMeasureIsCutAtItsEnd() {
        val g3 = Pitch(4, 3)
        // in 3/4: four quarters (the fourth starts at the end), and a half note from beat 2.5 crossing it
        val upper = (0 until 4).map { placed(chord(g3, type = NoteType.QUARTER, onset = Fraction.of(it.toLong(), 4)), 70.0 + 20 * it) }
        val lower = listOf(
            placed(chord(Pitch(4, 2), type = NoteType.QUARTER, onset = Fraction.ZERO, voice = 2, stem = Stem.DOWN), 70.0),
            placed(chord(Pitch(4, 2), type = NoteType.HALF, onset = Fraction.of(5, 8), voice = 2, stem = Stem.DOWN), 120.0),
        )
        val score = ScoreReading(listOf(Part(1)), listOf(ScoreMeasure(1, 0, newSystem = true, newPage = true, staves = listOf(staff(1, upper + lower)))))
        val doc = parse(MusicXmlWriter.write(score))
        val notes = doc.all("note")
        assertEquals(listOf("1", "1", "1", "2", "2"), notes.map { it.text("voice") })
        // the half note from beat 2.5 is the eighth left of the measure
        assertEquals("eighth", notes.last().text("type"))
        // nothing goes back past the measure's start: the backup is the measure's length
        val divisions = doc.all("divisions").single().textContent.toInt()
        assertEquals(listOf((3 * divisions).toString()), doc.all("backup").map { it.text("duration") })
    }

    /** A chord, a triplet, a rest and a whole-measure rest: divisions fit them all, the triplet has its ratio. */
    @Test
    fun durationsChordsTripletsAndRests() {
        val c5 = Pitch(0, 5)
        val e5 = Pitch(2, 5)
        val third = Fraction.of(2, 3)
        val m1 = listOf(
            placed(chord(c5, e5, type = NoteType.QUARTER, onset = Fraction.ZERO), 70.0),
            placed(chord(c5, type = NoteType.EIGHTH, onset = Fraction.of(1, 4), tuplet = third), 90.0),
            placed(chord(e5, type = NoteType.EIGHTH, onset = Fraction.of(1, 3), tuplet = third), 100.0),
            placed(chord(c5, type = NoteType.EIGHTH, onset = Fraction.of(5, 12), tuplet = third), 110.0),
            placed(Rest(Duration(NoteType.QUARTER), Fraction.of(1, 2), 1), 130.0),
        )
        val m2 = listOf(placed(Rest(Duration(NoteType.WHOLE), Fraction.ZERO, 1, wholeMeasure = true), 170.0))
        val score = ScoreReading(
            listOf(Part(1)),
            listOf(
                ScoreMeasure(1, 0, newSystem = true, newPage = true, staves = listOf(staff(1, m1, key = Key(1)))),
                ScoreMeasure(2, 0, newSystem = false, newPage = false, staves = listOf(staff(1, m2, key = Key(1)))),
            ),
        )
        val doc = parse(MusicXmlWriter.write(score))
        assertEquals("3", doc.all("divisions").single().textContent)
        assertEquals("1", doc.all("fifths").single().textContent)
        assertEquals(listOf("3", "4"), listOf(doc.all("beats").single().textContent, doc.all("beat-type").single().textContent))
        val notes = doc.all("note")
        // the chord's two notes, three triplet eighths, a rest, the measure rest
        assertEquals(listOf("3", "3", "1", "1", "1", "3", "9"), notes.map { it.text("duration") })
        assertEquals(1, notes[1].all("chord").size)
        assertEquals(listOf("C5", "E5"), notes.take(2).map { it.text("step") + it.text("octave") })
        assertEquals("3", notes[2].text("actual-notes"))
        assertEquals("2", notes[2].text("normal-notes"))
        // the triplet starts and stops: without it, Verovio plays the time-modified notes at their
        // written value (Lettre à France, measure 1: three eighths, the last in the next measure)
        assertEquals(listOf("start", "", "stop"), notes.subList(2, 5).map { n -> n.all("tuplet").joinToString { it.getAttribute("type") } })
        assertEquals("yes", notes[6].all("rest").single().getAttribute("measure"))
        assertEquals(ScoreReading.noteId(1, 1, 0, 1), notes[1].getAttribute("id"))
        assertEquals(listOf("fosscore-measure-1", "fosscore-measure-2"), doc.all("measure").map { it.getAttribute("id") })
    }

    /** Six sixteenths in the time of four (LilyPond's "3" over each group of three): two triplets, each started and stopped. */
    @Test
    fun sixTripletSixteenthsAreTwoTriplets() {
        val third = Fraction.of(2, 3)
        val notes = (0 until 6).map { i ->
            placed(chord(Pitch(i % 7, 5), type = NoteType.SIXTEENTH, onset = Fraction.of(i.toLong(), 24), tuplet = third), 70.0 + 10 * i)
        } + placed(Rest(Duration(NoteType.QUARTER), Fraction.of(1, 4), 1), 140.0) + placed(Rest(Duration(NoteType.QUARTER), Fraction.of(1, 2), 1), 150.0)
        val score = ScoreReading(listOf(Part(1)), listOf(ScoreMeasure(1, 0, newSystem = true, newPage = true, staves = listOf(staff(1, notes)))))
        val tuplets = parse(MusicXmlWriter.write(score)).all("note").take(6).map { n -> n.all("tuplet").joinToString { it.getAttribute("type") } }
        assertEquals(listOf("start", "", "stop", "start", "", "stop"), tuplets)
    }

    /** Two voices on one staff, a piano's second staff: each written after a backup, numbered apart. */
    @Test
    fun voicesAndStavesFollowEachOtherWithBackups() {
        val upper = listOf(
            placed(chord(Pitch(4, 5), type = NoteType.HALF, onset = Fraction.ZERO), 70.0),
            placed(chord(Pitch(0, 5), type = NoteType.QUARTER, onset = Fraction.ZERO, voice = 2, stem = Stem.DOWN), 70.0),
            placed(chord(Pitch(1, 5), type = NoteType.QUARTER, onset = Fraction.of(1, 4), voice = 2, stem = Stem.DOWN), 90.0),
            placed(chord(Pitch(2, 5), type = NoteType.QUARTER, onset = Fraction.of(1, 2)), 110.0),
        )
        val lower = listOf(placed(chord(Pitch(0, 3), type = NoteType.HALF, onset = Fraction.of(1, 4)), 90.0))
        val score = ScoreReading(
            listOf(Part(2)),
            listOf(ScoreMeasure(1, 0, true, true, listOf(staff(1, upper), staff(2, lower, clef = bass)))),
        )
        val doc = parse(MusicXmlWriter.write(score))
        assertEquals("2", doc.all("staves").single().textContent)
        assertEquals(listOf("G", "F"), doc.all("clef").map { it.text("sign") })
        val measure = doc.all("measure").single()
        val steps = (0 until measure.childNodes.length).mapNotNull { measure.childNodes.item(it) as? Element }.mapNotNull { child ->
            when (child.tagName) {
                "note" -> "${child.text("step")}${child.text("octave")} v${child.text("voice")}" + (child.text("staff")?.let { " s$it" } ?: "")
                "backup" -> "backup ${child.text("duration")}"
                "forward" -> "forward ${child.text("duration")}"
                else -> null
            }
        }
        assertEquals(
            listOf("G5 v1 s1", "E5 v1 s1", "backup 3", "C5 v2 s1", "D5 v2 s1", "backup 2", "forward 1", "C3 v5 s2"),
            steps,
        )
    }

    /** A whole-measure rest held keeps its fermata (Pas de boogie woogie, 10: the melody waits). */
    @Test
    fun aWholeMeasureRestHeldKeepsItsFermata() {
        val events = listOf(placed(Rest(Duration(NoteType.WHOLE), Fraction.ZERO, 1, wholeMeasure = true, fermata = true), 150.0))
        val score = ScoreReading(listOf(Part(1)), listOf(ScoreMeasure(1, 0, true, true, listOf(staff(1, events)))))
        assertEquals(1, parse(MusicXmlWriter.write(score)).all("fermata").size)
    }

    /**
     * A tempo mark and words over the staff are written before the note they stand over, the tempo
     * with the sound it gives (in quarters a minute: a dotted quarter at 40 is 60); an arpeggio
     * and a fermata on their notes.
     */
    @Test
    fun directionsArpeggiosAndFermatas() {
        val events = listOf(
            placed(Chord(listOf(Pitch(0, 5), Pitch(2, 5)), Duration(NoteType.HALF), Stem.UP, Fraction.ZERO, 1, arpeggiate = true), 70.0),
            placed(Chord(listOf(Pitch(0, 5)), Duration(NoteType.HALF), Stem.UP, Fraction.of(1, 2), 1, fermata = true), 150.0),
            placed(Rest(Duration(NoteType.HALF), Fraction.of(1, 1), 1, fermata = true), 200.0),
        )
        val directions = listOf(TempoMark(68.0, NoteType.QUARTER, 1, 40), Words(148.0, "Rall."))
        val score = ScoreReading(listOf(Part(1)), listOf(ScoreMeasure(1, 0, true, true, listOf(staff(1, events, time = TimeSignature(6, 4)).copy(directions = directions)))))
        val xml = MusicXmlWriter.write(score)
        val doc = parse(xml)
        assertEquals(listOf("60"), doc.all("sound").map { it.getAttribute("tempo") })
        assertEquals(listOf("quarter"), doc.all("beat-unit").map { it.textContent })
        assertEquals(1, doc.all("beat-unit-dot").size)
        assertEquals(listOf("40"), doc.all("per-minute").map { it.textContent })
        assertEquals(listOf("Rall."), doc.all("words").map { it.textContent })
        assertEquals(2, doc.all("arpeggiate").size)
        assertEquals(2, doc.all("fermata").size)
        // each direction before the note it stands over
        val order = Regex("<note[ >]|<metronome|<words").findAll(xml).map { it.value }.toList()
        assertEquals(listOf("<metronome", "<note ", "<note ", "<words", "<note ", "<note>"), order)
    }

    /**
     * A tempo mark starting over a note's stem, right of its head, is that note's: it is written
     * before it, not after (Halleluya, 105: "♩. = 50" over the first chord's stem, set half a
     * measure late).
     */
    @Test
    fun aTempoMarkGoesWithTheNoteItIsNearest() {
        val events = listOf(
            placed(Chord(listOf(Pitch(0, 5)), Duration(NoteType.QUARTER, dots = 1), Stem.UP, Fraction.ZERO, 1), 70.0),
            placed(Chord(listOf(Pitch(0, 5)), Duration(NoteType.QUARTER, dots = 1), Stem.UP, Fraction.of(3, 8), 1), 190.0),
        )
        val directions = listOf(TempoMark(78.0, NoteType.QUARTER, 1, 50))
        val score = ScoreReading(listOf(Part(1)), listOf(ScoreMeasure(1, 0, true, true, listOf(staff(1, events, time = TimeSignature(3, 4)).copy(directions = directions)))))
        val order = Regex("<note[ >]|<metronome").findAll(MusicXmlWriter.write(score)).map { it.value }.toList()
        assertEquals(listOf("<metronome", "<note ", "<note "), order)
    }

    /**
     * A tempo mark's text is left aligned on the music it starts at, whatever the staff: over a
     * long note of its own staff, it starts with the other staff's note under its left edge, written
     * there for its own staff (not with the long note, nor after it).
     */
    @Test
    fun aTempoMarkStartsWithTheMusicOfAnyStaffUnderItsLeftEdge() {
        val upper = listOf(placed(Chord(listOf(Pitch(0, 5)), Duration(NoteType.HALF, dots = 1), Stem.UP, Fraction.ZERO, 1), 70.0))
        val lower = listOf(
            placed(chord(Pitch(0, 3), type = NoteType.QUARTER, onset = Fraction.ZERO), 70.0),
            placed(chord(Pitch(2, 3), type = NoteType.QUARTER, onset = Fraction.of(1, 4)), 130.0),
            placed(chord(Pitch(4, 3), type = NoteType.QUARTER, onset = Fraction.of(1, 2)), 190.0),
        )
        val directions = listOf(TempoMark(131.0, NoteType.QUARTER, 0, 60))
        val score = ScoreReading(
            listOf(Part(2)),
            listOf(ScoreMeasure(1, 0, true, true, listOf(staff(1, upper).copy(directions = directions), staff(2, lower, clef = bass)))),
        )
        val xml = MusicXmlWriter.write(score)
        val order = Regex("<note[ >]|<metronome").findAll(xml).map { it.value }.toList()
        assertEquals(listOf("<note ", "<note ", "<metronome", "<note ", "<note "), order)
        assertEquals("1", parse(xml).all("direction").single().text("staff"))
    }

    /**
     * Past the first chord's head and dots, between the left hand's eighth and its next note, a
     * tempo mark starts with that next note: where its text starts along the measure says when,
     * not the dotted quarter the right hand holds (Halleluya's scan, 121, maintainer 2026-12-28:
     * "♩. = 42" after the dotted chord's dots, the change right after the left hand's eighth).
     */
    @Test
    fun aTempoMarkPastTheFirstChordStartsWithTheNextNoteOfAnyStaff() {
        val upper = listOf(
            placed(Chord(listOf(Pitch(0, 5)), Duration(NoteType.QUARTER, dots = 1), Stem.UP, Fraction.ZERO, 1), 70.0),
            placed(Chord(listOf(Pitch(0, 4)), Duration(NoteType.EIGHTH), Stem.DOWN, Fraction.ZERO, 2), 70.0),
            placed(Chord(listOf(Pitch(0, 4)), Duration(NoteType.QUARTER), Stem.DOWN, Fraction.of(1, 8), 2), 100.0),
        )
        val lower = listOf(
            placed(chord(Pitch(0, 3), type = NoteType.EIGHTH, onset = Fraction.ZERO), 70.0),
            placed(chord(Pitch(2, 3), type = NoteType.QUARTER, onset = Fraction.of(1, 8)), 100.0),
        )
        val directions = listOf(TempoMark(83.0, NoteType.QUARTER, 1, 42))
        val score = ScoreReading(
            listOf(Part(2)),
            listOf(ScoreMeasure(1, 0, true, true, listOf(staff(1, upper).copy(directions = directions), staff(2, lower, clef = bass)))),
        )
        val order = Regex("<note[ >]|<metronome|<backup").findAll(MusicXmlWriter.write(score)).map { it.value }.toList()
        assertEquals(listOf("<note ", "<backup", "<note ", "<note ", "<backup", "<note ", "<metronome", "<note "), order)
    }

    /**
     * A triplet starting with a rest before a beam that runs on past it: the rest opens the beam,
     * the triplet inside it. Across the beam's start, Verovio stretched the triplet to the beam's
     * end and timed the eighth after it a triplet's (Halleluya's scan, 121: the left hand's A flat
     * an eighth of a triplet early, under the right hand's sixteenths).
     */
    @Test
    fun aTripletStartingWithARestBeforeALongerBeamIsInTheBeam() {
        val third = Fraction.of(2, 3)
        val events = listOf(
            placed(chord(Pitch(0, 3), type = NoteType.EIGHTH, onset = Fraction.ZERO), 70.0),
            placed(Rest(Duration(NoteType.SIXTEENTH, tuplet = third), Fraction.of(1, 8), 1), 90.0),
            placed(Chord(listOf(Pitch(2, 3)), Duration(NoteType.SIXTEENTH, tuplet = third), Stem.DOWN, Fraction.of(1, 6), 1, beams = listOf(BeamMark.BEGIN, BeamMark.BEGIN)), 110.0),
            placed(Chord(listOf(Pitch(2, 3)), Duration(NoteType.SIXTEENTH, tuplet = third), Stem.DOWN, Fraction.of(5, 24), 1, beams = listOf(BeamMark.CONTINUE, BeamMark.END)), 130.0),
            placed(Chord(listOf(Pitch(2, 3)), Duration(NoteType.EIGHTH), Stem.DOWN, Fraction.of(1, 4), 1, beams = listOf(BeamMark.END)), 150.0),
            placed(chord(Pitch(4, 3), type = NoteType.QUARTER, onset = Fraction.of(3, 8)), 180.0),
            placed(chord(Pitch(4, 3), type = NoteType.EIGHTH, onset = Fraction.of(5, 8)), 220.0),
        )
        val score = ScoreReading(listOf(Part(1)), listOf(ScoreMeasure(1, 0, true, true, listOf(staff(1, events)))))
        val notes = parse(MusicXmlWriter.write(score)).all("note")
        val beams = notes.map { note -> (0 until note.childNodes.length).map { note.childNodes.item(it) }.filter { it.nodeName == "beam" }.map { it.textContent } }
        assertEquals(listOf(emptyList(), listOf("begin"), listOf("continue", "begin"), listOf("continue", "end"), listOf("end"), emptyList(), emptyList()), beams)
    }

    /**
     * An octave line ending at a barline stops right after its staff's last note there, not at the
     * next measure's start: Verovio ends the line on the note before the stop, which was then the
     * other staff's last (Halleluya's scan, 115: the line ending before the right hand's last
     * sixteenth, on the left hand's).
     */
    @Test
    fun anOctaveLineEndingAtABarlineStopsAfterItsStaffsLastNote() {
        val upper = listOf(
            placed(Chord(listOf(Pitch(2, 5)), Duration(NoteType.HALF), Stem.UP, Fraction.ZERO, 1, ottava = 1), 70.0),
            placed(Chord(listOf(Pitch(0, 5)), Duration(NoteType.QUARTER), Stem.DOWN, Fraction.ZERO, 2, ottava = 1), 70.0),
            placed(Chord(listOf(Pitch(0, 5)), Duration(NoteType.QUARTER), Stem.DOWN, Fraction.of(1, 4), 2, ottava = 1), 130.0),
        )
        val lower = listOf(placed(chord(Pitch(0, 3), type = NoteType.HALF, onset = Fraction.ZERO), 70.0))
        val next = listOf(placed(chord(Pitch(0, 5), type = NoteType.HALF, onset = Fraction.ZERO), 270.0))
        val nextLower = listOf(placed(chord(Pitch(0, 3), type = NoteType.HALF, onset = Fraction.ZERO), 270.0))
        val score = ScoreReading(
            listOf(Part(2)),
            listOf(
                ScoreMeasure(1, 0, true, true, listOf(staff(1, upper, time = TimeSignature(2, 4)), staff(2, lower, clef = bass, time = TimeSignature(2, 4)))),
                ScoreMeasure(2, 0, false, false, listOf(staff(1, next, time = null), staff(2, nextLower, clef = bass, time = null))),
            ),
        )
        val order = Regex("<note[ >]|octave-shift type=\"(down|stop)\"|<backup|<measure ").findAll(MusicXmlWriter.write(score)).map { it.value.take(20) }.toList()
        assertEquals(
            listOf("<measure ", "octave-shift type=\"d", "<note ", "<backup", "<note ", "<note ", "octave-shift type=\"s", "<backup", "<note ", "<measure ", "<note ", "<backup", "<note "),
            order,
        )
    }

    /**
     * The sustain pedal is pressed when the first note it is under is struck, whatever its voice
     * (here the second); after the last note it is let go at the measure's end.
     */
    @Test
    fun thePedalIsWrittenWhenItsNoteIsStruck() {
        val events = listOf(
            placed(chord(Pitch(0, 4), type = NoteType.HALF, onset = Fraction.ZERO), 70.0),
            placed(chord(Pitch(4, 3), type = NoteType.QUARTER, onset = Fraction.ZERO, voice = 2, stem = Stem.DOWN), 70.0),
            placed(chord(Pitch(5, 3), type = NoteType.QUARTER, onset = Fraction.of(1, 4), voice = 2, stem = Stem.DOWN), 150.0),
            placed(chord(Pitch(2, 4), type = NoteType.QUARTER, onset = Fraction.of(1, 2)), 220.0),
        )
        val pedals = listOf(Pedal(148.0, true), Pedal(260.0, false))
        val score = ScoreReading(listOf(Part(1)), listOf(ScoreMeasure(1, 0, true, true, listOf(staff(1, events).copy(pedals = pedals)))))
        val back = MxlNotes(MusicXmlWriter.write(score))
        assertEquals(listOf(listOf("start 1.0", "stop 3.0")), back.pedaled)
    }

    /**
     * A syllable sung where no note is drawn goes on a hidden, silent note (Verovio plays it at
     * velocity 0, draws its syllable under the staff) of a voice of its own, when its place says:
     * halfway between a note on the first beat and one on the third, the second beat. Its pitch is
     * the middle line's, or the nearest no note of the measure has (its silent note ends no note heard).
     */
    @Test
    fun aSyllableWithNoNoteIsSungOnAHiddenSilentNote() {
        val events = listOf(
            placed(chord(Pitch(6, 4), type = NoteType.HALF, onset = Fraction.ZERO), 70.0),
            placed(chord(Pitch(2, 4), type = NoteType.HALF, onset = Fraction.of(1, 2)), 200.0),
        )
        val lyrics = listOf(PlacedLyric(138.0, Lyric("loin", Lyric.Syllabic.SINGLE)), PlacedLyric(139.0, Lyric("far", Lyric.Syllabic.SINGLE, 2)))
        val score = ScoreReading(listOf(Part(1)), listOf(ScoreMeasure(1, 0, true, true, listOf(staff(1, events, time = TimeSignature(4, 4)).copy(lyrics = lyrics)))))
        val xml = MusicXmlWriter.write(score)
        val doc = parse(xml)
        val hidden = doc.all("note").single { it.getAttribute("print-object") == "no" }
        assertEquals("0", hidden.getAttribute("dynamics"))
        assertEquals("16th", hidden.text("type"))
        assertEquals(listOf("loin", "far"), hidden.all("text").map { it.textContent })
        assertEquals(listOf("1", "2"), hidden.all("lyric").map { it.getAttribute("number") })
        // B4 is played: the next line up, C5
        assertEquals(listOf("C", "5"), listOf(hidden.text("step"), hidden.text("octave")))
        assertEquals("2", hidden.text("voice"))
        // on the second beat: after a backup to the measure's start, a forward of one quarter
        val divisions = doc.all("divisions").single().textContent.toInt()
        val before = Regex("""<backup><duration>\d+</duration></backup>\s*<forward><duration>(\d+)</duration></forward>\s*<note print-object="no"""").find(xml)
        assertEquals(divisions, before?.groupValues?.get(1)?.toInt())
    }

    /** The title read on the page wins over the one given; composer, lyricist and part names are written. */
    @Test
    fun theHeaderAndPartNamesAreWritten() {
        val whole = placed(Chord(listOf(Pitch(0, 5)), Duration(NoteType.WHOLE), Stem.NONE, Fraction.ZERO, 1), 70.0)
        val score = ScoreReading(
            listOf(Part(1, "Piano")),
            listOf(ScoreMeasure(1, 0, true, true, listOf(staff(1, listOf(whole), time = TimeSignature(4, 4))))),
            Header("Une chanson", composer = "Quelqu'un", lyricist = "Quelqu'un d'autre"),
        )
        val doc = parse(MusicXmlWriter.write(score, "fichier"))
        assertEquals(listOf("Une chanson"), doc.all("work-title").map { it.textContent })
        assertEquals(listOf("composer Quelqu'un", "lyricist Quelqu'un d'autre"), doc.all("creator").map { "${it.getAttribute("type")} ${it.textContent}" })
        assertEquals(listOf("Piano"), doc.all("part-name").map { it.textContent })
    }

    /** A note's syllable is its lyric, with how it goes on the word; once per chord. */
    @Test
    fun lyricsAreWrittenOnTheirNotes() {
        val lu = Chord(listOf(Pitch(0, 5), Pitch(2, 5)), Duration(NoteType.HALF), Stem.UP, Fraction.ZERO, 1, lyrics = listOf(Lyric("Lu", Lyric.Syllabic.BEGIN)))
        val cie = Chord(listOf(Pitch(0, 5)), Duration(NoteType.HALF), Stem.UP, Fraction.of(1, 2), 1, lyrics = listOf(Lyric("cie & co", Lyric.Syllabic.END)))
        val score = ScoreReading(listOf(Part(1)), listOf(ScoreMeasure(1, 0, true, true, listOf(staff(1, listOf(placed(lu, 70.0), placed(cie, 150.0)), time = TimeSignature(4, 4))))))
        val lyrics = parse(MusicXmlWriter.write(score)).all("lyric")
        assertEquals(listOf("begin Lu", "end cie & co"), lyrics.map { "${it.text("syllabic")} ${it.text("text")}" })
    }

    /** A final barline is written at the end of its measure; a plain one is not. */
    @Test
    fun aFinalBarlineIsWritten() {
        val whole = { placed(Chord(listOf(Pitch(0, 5)), Duration(NoteType.WHOLE), Stem.NONE, Fraction.ZERO, 1), 70.0) }
        val score = ScoreReading(
            listOf(Part(1)),
            listOf(
                ScoreMeasure(1, 0, true, true, listOf(staff(1, listOf(whole()), time = TimeSignature(4, 4)).copy(barStyle = BarStyle.REGULAR))),
                ScoreMeasure(2, 0, false, false, listOf(staff(1, listOf(whole()), time = TimeSignature(4, 4)).copy(barStyle = BarStyle.LIGHT_HEAVY))),
            ),
        )
        val measures = parse(MusicXmlWriter.write(score)).all("measure")
        assertEquals(listOf(emptyList(), listOf("right light-heavy")), measures.map { m -> m.all("barline").map { "${it.getAttribute("location")} ${it.text("bar-style")}" } })
    }

    /** A repeat's start and end are barlines with their repeat, so a player plays the measures twice. */
    @Test
    fun repeatsAreWritten() {
        val whole = { placed(Chord(listOf(Pitch(0, 5)), Duration(NoteType.WHOLE), Stem.NONE, Fraction.ZERO, 1), 70.0) }
        val score = ScoreReading(
            listOf(Part(1)),
            listOf(
                ScoreMeasure(1, 0, true, true, listOf(staff(1, listOf(whole()), time = TimeSignature(4, 4)).copy(repeatStart = true))),
                ScoreMeasure(2, 0, false, false, listOf(staff(1, listOf(whole()), time = TimeSignature(4, 4)).copy(repeatEnd = true))),
            ),
        )
        val measures = parse(MusicXmlWriter.write(score)).all("measure")
        assertEquals(
            listOf(listOf("left heavy-light forward"), listOf("right light-heavy backward")),
            measures.map { m -> m.all("barline").map { "${it.getAttribute("location")} ${it.text("bar-style")} ${it.all("repeat").joinToString { r -> r.getAttribute("direction") }}" } },
        )
    }

    /**
     * A first ending closes with its repeat, a second one starts after it and stays open; a segno,
     * a "D.S." and a "Fine" carry the sound a player jumps by.
     */
    @Test
    fun endingsAndJumpsAreWritten() {
        val whole = { placed(Chord(listOf(Pitch(0, 5)), Duration(NoteType.WHOLE), Stem.NONE, Fraction.ZERO, 1), 70.0) }
        fun m(rank: Int, staff: MeasureStaff) = ScoreMeasure(rank, 0, rank == 1, rank == 1, listOf(staff))
        val score = ScoreReading(
            listOf(Part(1)),
            listOf(
                m(1, staff(1, listOf(whole()), time = TimeSignature(4, 4)).copy(directions = listOf(Mark(60.0, Mark.Kind.SEGNO)), repeatStart = true)),
                m(2, staff(1, listOf(whole()), time = TimeSignature(4, 4)).copy(endingStart = "1", endingStop = "1" to true, repeatEnd = true)),
                m(3, staff(1, listOf(whole()), time = TimeSignature(4, 4)).copy(endingStart = "2", endingStop = "2" to false, directions = listOf(Words(90.0, "D.S. al Fine")))),
            ),
        )
        val doc = parse(MusicXmlWriter.write(score))
        val barlines = doc.all("measure").map { m ->
            m.all("barline").map { b -> b.getAttribute("location") + " " + (b.all("ending") + b.all("repeat")).joinToString(" ") { e -> e.getAttribute("number") + e.getAttribute("type") + e.getAttribute("direction") } }
        }
        assertEquals(listOf(listOf("left forward"), listOf("left 1start", "right 1stop backward"), listOf("left 2start", "right 2discontinue")), barlines)
        assertEquals(1, doc.all("segno").size)
        assertEquals(listOf("segno=segno", "dalsegno=segno"), doc.all("sound").map { s -> listOf("segno", "dalsegno", "dacapo", "fine", "coda", "tocoda").filter { s.hasAttribute(it) }.joinToString { "$it=${s.getAttribute(it)}" } })
    }

    /** The accidentals drawn are written, each on its note: a renderer does not work them out. */
    @Test
    fun drawnAccidentalsAreWritten() {
        val chord = Chord(
            listOf(Pitch(3, 4, 1), Pitch(0, 5), Pitch(6, 5, -1)), Duration(NoteType.WHOLE), Stem.NONE, Fraction.ZERO, 1,
            accidentals = mapOf(0 to 1, 1 to 0, 2 to -1),
        )
        val score = ScoreReading(listOf(Part(1)), listOf(ScoreMeasure(1, 0, true, true, listOf(staff(1, listOf(placed(chord, 70.0)), time = TimeSignature(4, 4))))))
        val notes = parse(MusicXmlWriter.write(score)).all("note")
        assertEquals(listOf("sharp", "natural", "flat"), notes.map { it.text("accidental") })
    }

    /**
     * A tie read to its end stops there, not on a note of its pitch written before it: the choirs'
     * whole B♭ tied from measure 3 to 4 stopped on the melody's B♭ eighth, written first (Pas de
     * boogie woogie), and the whole note was played again.
     */
    @Test
    fun aTieReadToItsEndStopsThere() {
        val b4 = Pitch(6, 4, -1)
        val m1 = listOf(placed(Chord(listOf(b4), Duration(NoteType.WHOLE), Stem.NONE, Fraction.ZERO, 1, ties = setOf(0), tieEnds = emptySet()), 70.0))
        val m2 = listOf(
            placed(Chord(listOf(b4), Duration(NoteType.HALF), Stem.UP, Fraction.of(1, 2), 1, tieEnds = emptySet()), 150.0),
            placed(Chord(listOf(b4), Duration(NoteType.WHOLE), Stem.NONE, Fraction.ZERO, 2, tieEnds = setOf(0)), 70.0),
        )
        val score = ScoreReading(
            listOf(Part(1)),
            listOf(
                ScoreMeasure(1, 0, true, true, listOf(staff(1, m1, time = TimeSignature(4, 4)))),
                ScoreMeasure(2, 0, false, false, listOf(staff(1, m2, time = TimeSignature(4, 4)))),
            ),
        )
        val notes = parse(MusicXmlWriter.write(score)).all("note").filter { it.all("rest").isEmpty() }
        val stops = notes.filter { n -> n.all("tie").any { it.getAttribute("type") == "stop" } }
        assertEquals(listOf("whole"), stops.map { it.text("type") })
    }

    /**
     * Two ties of one pitch may be open at once (two voices on one note): the choirs' G tied over
     * the barline, the melody's G tied within the next measure, written first (Pas de boogie
     * woogie, measures 7-8: the melody's tie took the choirs' place, and their whole note was
     * played again).
     */
    @Test
    fun twoTiesOfOnePitchMayBeOpen() {
        val g4 = Pitch(4, 4)
        val m1 = listOf(placed(Chord(listOf(g4), Duration(NoteType.WHOLE), Stem.NONE, Fraction.ZERO, 2, ties = setOf(0), tieEnds = emptySet()), 70.0))
        val m2 = listOf(
            placed(Chord(listOf(g4), Duration(NoteType.QUARTER), Stem.UP, Fraction.ZERO, 1, ties = setOf(0), tieEnds = emptySet()), 80.0),
            placed(Chord(listOf(g4), Duration(NoteType.HALF), Stem.UP, Fraction.of(1, 4), 1, tieEnds = setOf(0)), 120.0),
            placed(Chord(listOf(g4), Duration(NoteType.WHOLE), Stem.NONE, Fraction.ZERO, 2, tieEnds = setOf(0)), 70.0),
        )
        val score = ScoreReading(
            listOf(Part(1)),
            listOf(
                ScoreMeasure(1, 0, true, true, listOf(staff(1, m1, time = TimeSignature(4, 4)))),
                ScoreMeasure(2, 0, false, false, listOf(staff(1, m2, time = TimeSignature(4, 4)))),
            ),
        )
        val notes = parse(MusicXmlWriter.write(score)).all("note").filter { it.all("rest").isEmpty() }
        val stops = notes.filter { n -> n.all("tie").any { it.getAttribute("type") == "stop" } }
        assertEquals(listOf("half", "whole"), stops.mapNotNull { it.text("type") }.sorted())
    }

    /** A tie starts on its note and stops on the next note of that pitch on the staff, over the barline. */
    @Test
    fun aTieStopsOnTheNextNoteOfItsPitch() {
        val c5 = Pitch(0, 5)
        val e5 = Pitch(2, 5)
        val m1 = listOf(placed(Chord(listOf(c5, e5), Duration(NoteType.WHOLE), Stem.NONE, Fraction.ZERO, 1, ties = setOf(1)), 70.0))
        val m2 = listOf(placed(Chord(listOf(c5, e5), Duration(NoteType.WHOLE), Stem.NONE, Fraction.ZERO, 1), 70.0))
        val score = ScoreReading(
            listOf(Part(1)),
            listOf(
                ScoreMeasure(1, 0, true, true, listOf(staff(1, m1, time = TimeSignature(4, 4)))),
                ScoreMeasure(2, 0, false, false, listOf(staff(1, m2, time = TimeSignature(4, 4)))),
            ),
        )
        val notes = parse(MusicXmlWriter.write(score)).all("note")
        assertEquals(listOf("", "start", "", "stop"), notes.map { n -> n.all("tie").joinToString { it.getAttribute("type") } })
        assertEquals(listOf("", "start", "", "stop"), notes.map { n -> n.all("tied").joinToString { it.getAttribute("type") } })
    }

    /** Each note says where its beams begin, go on and end, by level. */
    @Test
    fun beamsAreWrittenByLevel() {
        val events = listOf(
            placed(Chord(listOf(Pitch(0, 5)), Duration(NoteType.EIGHTH, dots = 1), Stem.UP, Fraction.ZERO, 1, beams = listOf(BeamMark.BEGIN)), 70.0),
            placed(Chord(listOf(Pitch(0, 5)), Duration(NoteType.SIXTEENTH), Stem.UP, Fraction.of(3, 16), 1, beams = listOf(BeamMark.END, BeamMark.BACKWARD_HOOK)), 90.0),
        )
        val score = ScoreReading(listOf(Part(1)), listOf(ScoreMeasure(1, 0, true, true, listOf(staff(1, events, time = TimeSignature(1, 4))))))
        val notes = parse(MusicXmlWriter.write(score)).all("note")
        assertEquals(listOf("1:begin"), notes[0].all("beam").map { "${it.getAttribute("number")}:${it.textContent}" })
        assertEquals(listOf("1:end", "2:backward hook"), notes[1].all("beam").map { "${it.getAttribute("number")}:${it.textContent}" })
    }

    /**
     * Notes under an "8" sound an octave up: their pitches are the ones heard, and an octave-shift
     * (MusicXML's "down": drawn lower than heard) runs from the first to the last, over the barline.
     */
    @Test
    fun anOttavaIsAnOctaveShiftOverItsNotes() {
        val c6 = Pitch(0, 6)
        fun note(onset: Fraction, ottava: Int) = Chord(listOf(c6), Duration(NoteType.HALF), Stem.DOWN, onset, 1, ottava = ottava)
        val m1 = listOf(placed(note(Fraction.ZERO, 0), 70.0), placed(note(Fraction.of(1, 2), 1), 120.0))
        val m2 = listOf(placed(note(Fraction.ZERO, 1), 70.0), placed(note(Fraction.of(1, 2), 0), 120.0))
        val score = ScoreReading(
            listOf(Part(1)),
            listOf(
                ScoreMeasure(1, 0, true, true, listOf(staff(1, m1, time = TimeSignature(4, 4)))),
                ScoreMeasure(2, 0, false, false, listOf(staff(1, m2, time = TimeSignature(4, 4)))),
            ),
        )
        val xml = MusicXmlWriter.write(score)
        val shifts = parse(xml).all("octave-shift").map { "${it.getAttribute("type")} ${it.getAttribute("size")}" }
        assertEquals(listOf("down 8", "stop 8"), shifts)
        assertEquals(listOf("6", "6", "6", "6"), parse(xml).all("octave").map { it.textContent })
        // it starts before the second note of measure 1, stops before the last one of measure 2
        val notes = Regex("<note |<octave-shift").findAll(xml).map { it.value }.toList()
        assertEquals(listOf("<note ", "<octave-shift", "<note ", "<note ", "<octave-shift", "<note "), notes)
    }

    /** An x head is written as a note with no pitch, an x, where it is drawn: Verovio does not play it as a piano's. */
    @Test
    fun anXHeadIsANoteWithNoPitch() {
        val events = listOf(
            placed(Chord(listOf(Pitch(0, 5)), Duration(NoteType.HALF), Stem.DOWN, Fraction.ZERO, 1, crossHeads = setOf(0)), 70.0),
            placed(chord(Pitch(4, 4), type = NoteType.QUARTER, onset = Fraction.of(1, 2)), 150.0),
        )
        val doc = parse(MusicXmlWriter.write(ScoreReading(listOf(Part(1)), listOf(ScoreMeasure(1, 0, true, true, listOf(staff(1, events)))))))
        val notes = doc.all("note")
        assertEquals(listOf("C", "5"), listOf(notes[0].text("display-step"), notes[0].text("display-octave")))
        assertEquals(0, notes[0].all("pitch").size)
        assertEquals("x", notes[0].text("notehead"))
        assertEquals(null, notes[1].text("notehead"))
        // the notehead between the stem and the staff, as MusicXML orders them
        val children = (0 until notes[0].childNodes.length).map { notes[0].childNodes.item(it).nodeName }
        assert(children.indexOf("stem") < children.indexOf("notehead") && children.indexOf("notehead") < children.indexOf("staff").let { if (it < 0) Int.MAX_VALUE else it })
    }

    /**
     * One head drawn for two voices (a stem up and a stem down on it), one of its notes dotted: the
     * dotted note's head is not drawn again, only its stem and dot. Verovio puts two unisons whose
     * dots differ side by side: the view showed a double note with two stems (Halleluya, scan,
     * measures 39, 46, 55: a dotted quarter and a sixteenth on one head). Unisons of the same dots
     * are drawn as one head by Verovio, and two heads drawn side by side stay two.
     */
    @Test
    fun aSharedHeadOfDottedAndUndottedNotesIsDrawnOnce() {
        val g4 = Pitch(4, 4)
        val events = listOf(
            // one head at x 70: a dotted quarter up, a sixteenth down
            placed(Chord(listOf(g4), Duration(NoteType.QUARTER, dots = 1), Stem.UP, Fraction.ZERO, 1), 70.0),
            placed(chord(g4, type = NoteType.SIXTEENTH, onset = Fraction.ZERO, voice = 2, stem = Stem.DOWN), 70.0),
            // one head at x 110, no dot: an eighth up, a sixteenth down
            placed(chord(g4, type = NoteType.EIGHTH, onset = Fraction.of(3, 8), voice = 1), 110.0),
            placed(chord(g4, type = NoteType.SIXTEENTH, onset = Fraction.of(3, 8), voice = 2, stem = Stem.DOWN), 110.0),
            // two heads side by side at x 150 and 156: a dotted eighth up, a sixteenth down
            placed(Chord(listOf(g4), Duration(NoteType.EIGHTH, dots = 1), Stem.UP, Fraction.of(1, 2), 1), 156.0),
            placed(chord(g4, type = NoteType.SIXTEENTH, onset = Fraction.of(1, 2), voice = 2, stem = Stem.DOWN), 150.0),
        )
        val doc = parse(MusicXmlWriter.write(ScoreReading(listOf(Part(1)), listOf(ScoreMeasure(1, 0, true, true, listOf(staff(1, events)))))))
        val heads = doc.all("note").filter { it.all("pitch").isNotEmpty() }.map { "${it.text("type")}${if (it.all("dot").isEmpty()) "" else "."} ${it.text("notehead")}" }
        assertEquals(listOf("quarter. none", "eighth null", "eighth. null", "16th null", "16th null", "16th null"), heads)
        val hidden = doc.all("note").first { it.text("notehead") == "none" }
        val children = (0 until hidden.childNodes.length).map { hidden.childNodes.item(it).nodeName }
        assert(children.indexOf("stem") < children.indexOf("notehead"))
    }

    /** A grace note takes no time; a staccato is written; a clef drawn mid-measure comes before the note after it. */
    @Test
    fun graceNotesStaccatoAndAClefChange() {
        val events = listOf(
            placed(Chord(listOf(Pitch(1, 5)), Duration(NoteType.EIGHTH), Stem.UP, Fraction.ZERO, 1, grace = true), 66.0),
            placed(Chord(listOf(Pitch(0, 5)), Duration(NoteType.HALF), Stem.UP, Fraction.ZERO, 1, articulations = setOf(Articulation.STACCATO)), 70.0),
            placed(chord(Pitch(4, 2), type = NoteType.QUARTER, onset = Fraction.of(1, 2)), 150.0),
        )
        val score = ScoreReading(
            listOf(Part(1)),
            listOf(ScoreMeasure(1, 0, true, true, listOf(staff(1, events, changes = listOf(Change(130.0, bass)))))),
        )
        val xml = MusicXmlWriter.write(score)
        val doc = parse(xml)
        val notes = doc.all("note")
        assertEquals(1, notes[0].all("grace").size)
        // an eighth alone: an acciaccatura, slashed as drawn
        assertEquals("yes", notes[0].all("grace").single().getAttribute("slash"))
        assertEquals(null, notes[0].text("duration"))
        assertEquals(1, notes[1].all("staccato").size)
        assertEquals(listOf("G", "F"), doc.all("clef").map { it.text("sign") })
        assert(xml.indexOf("<sign>F</sign>") in xml.indexOf("C</step>")..xml.indexOf("<step>G</step><octave>2"))
    }

    /**
     * The staccato of a chord is one dot: written on its first note only.
     * Written on each note, Verovio drew a dot per note, stacked over the chord (Savoir aimer, La
     * groupie du pianiste).
     */
    @Test
    fun aChordHasOneStaccato() {
        val events = listOf(
            placed(Chord(listOf(Pitch(0, 4), Pitch(2, 4), Pitch(4, 4)), Duration(NoteType.QUARTER), Stem.UP, Fraction.ZERO, 1, articulations = setOf(Articulation.STACCATO)), 70.0),
        )
        val score = ScoreReading(listOf(Part(1)), listOf(ScoreMeasure(1, 0, true, true, listOf(staff(1, events)))))
        val notes = parse(MusicXmlWriter.write(score)).all("note")
        assertEquals(listOf(1, 0, 0), notes.map { it.all("staccato").size })
    }

    /** A chord's accent is written once too, on its first note, with its staccato in one articulations element. */
    @Test
    fun aChordHasOneAccent() {
        val events = listOf(
            placed(Chord(listOf(Pitch(0, 4), Pitch(2, 4)), Duration(NoteType.QUARTER), Stem.UP, Fraction.ZERO, 1, articulations = setOf(Articulation.STACCATO, Articulation.ACCENT)), 70.0),
        )
        val score = ScoreReading(listOf(Part(1)), listOf(ScoreMeasure(1, 0, true, true, listOf(staff(1, events)))))
        val notes = parse(MusicXmlWriter.write(score)).all("note")
        assertEquals(listOf(1, 0), notes.map { it.all("accent").size })
        assertEquals(listOf(1, 0), notes.map { it.all("articulations").size })
        assertEquals(listOf(1, 0), notes.map { it.all("staccato").size })
    }

    /** A chord symbol over the music: a harmony, its root, kind and bass, before the note it stands over. */
    @Test
    fun chordSymbolsAreHarmonies() {
        val events = listOf(
            placed(Chord(listOf(Pitch(0, 5)), Duration(NoteType.HALF), Stem.UP, Fraction.ZERO, 1), 70.0),
            placed(Chord(listOf(Pitch(0, 5)), Duration(NoteType.HALF), Stem.UP, Fraction.of(1, 2), 1), 150.0),
        )
        val directions = listOf(Harmony(68.0, ChordSymbol('G', -1, "", ChordSymbol.Kind.MAJOR, 'A', -1)), Harmony(148.0, ChordSymbol('B', -1, "m7", ChordSymbol.Kind.MINOR_SEVENTH)))
        val score = ScoreReading(listOf(Part(1)), listOf(ScoreMeasure(1, 0, true, true, listOf(staff(1, events, time = TimeSignature(4, 4)).copy(directions = directions)))))
        val xml = MusicXmlWriter.write(score)
        val doc = parse(xml)
        assertEquals(listOf("G", "B"), doc.all("root-step").map { it.textContent })
        assertEquals(listOf("-1", "-1"), doc.all("root-alter").map { it.textContent })
        assertEquals(listOf("major", "minor-seventh"), doc.all("kind").map { it.textContent })
        assertEquals(listOf("", "m7"), doc.all("kind").map { it.getAttribute("text") })
        assertEquals(listOf("A"), doc.all("bass-step").map { it.textContent })
        // each where the note it stands over starts
        assertEquals(listOf(Fraction.ZERO, Fraction.of(1, 2)), harmonyTimes(xml, score))
    }

    /**
     * A chord's altered note written with its sign, "m7(♭5)", not its letter: "Cm7b5" shown small
     * read "Cm709" (J'ai encore rêvé d'elle, measure 26). A "b" or "#" before no number stays.
     */
    @Test
    fun aChordsAlteredNoteIsWrittenWithItsSign() {
        val events = listOf(placed(Chord(listOf(Pitch(0, 5)), Duration(NoteType.WHOLE), Stem.UP, Fraction.ZERO, 1), 70.0))
        val directions = listOf("m7b5", "7#5", "m7(b5)", "sus").mapIndexed { i, written ->
            Harmony(68.0 + i, ChordSymbol('C', 0, written, ChordSymbol.Kind.MAJOR))
        }
        val score = ScoreReading(listOf(Part(1)), listOf(ScoreMeasure(1, 0, true, true, listOf(staff(1, events, time = TimeSignature(4, 4)).copy(directions = directions)))))
        assertEquals(listOf("m7♭5", "7♯5", "m7(♭5)", "sus"), parse(MusicXmlWriter.write(score)).all("kind").map { it.getAttribute("text") })
    }

    /**
     * A chord symbol goes by its place over the whole system, not by the voice under it: over a
     * note the voice holds, or a rest, the chord changes with the piano's beat (J'ai encore rêvé
     * d'elle, 2026-12-03: an Ebm7 a beat early, a Gb/Ab on the next note of the voice).
     */
    @Test
    fun aChordSymbolOverAHeldNoteStartsWithTheNoteOfAnyStaffUnderIt() {
        val voice = listOf(placed(Chord(listOf(Pitch(0, 5)), Duration(NoteType.WHOLE), Stem.UP, Fraction.ZERO, 1), 70.0))
        val piano = (0 until 4).map { placed(Chord(listOf(Pitch(0, 3)), Duration(NoteType.QUARTER), Stem.UP, Fraction.of(it.toLong(), 4), 1), 70.0 + 50 * it) }
        val directions = listOf(Harmony(69.0, ChordSymbol('E', -1, "m7", ChordSymbol.Kind.MINOR_SEVENTH)), Harmony(219.0, ChordSymbol('G', -1, "", ChordSymbol.Kind.MAJOR, 'A', -1)))
        val score = ScoreReading(
            listOf(Part(1), Part(1)),
            listOf(ScoreMeasure(1, 0, true, true, listOf(staff(1, voice, time = TimeSignature(4, 4)).copy(directions = directions), staff(2, piano, time = TimeSignature(4, 4))))),
        )
        val xml = MusicXmlWriter.write(score)
        assertEquals(listOf(Fraction.ZERO, Fraction.of(3, 4)), harmonyTimes(xml, score))
    }

    // where each harmony of the first part is in its measure: the durations before it, forward and back
    private fun harmonyTimes(xml: String, score: ScoreReading): List<Fraction> {
        val divisions = Regex("<divisions>(\\d+)</divisions>").find(xml)!!.groupValues[1].toLong()
        val part = xml.substringAfter("<part id=\"P1\">").substringBefore("</part>")
        var at = 0L
        val times = mutableListOf<Fraction>()
        Regex("<harmony|<forward><duration>(\\d+)|<backup><duration>(\\d+)|<note[ >](?:(?!</note>).)*?<duration>(\\d+)</duration>").findAll(part).forEach { m ->
            when {
                m.value == "<harmony" -> times += Fraction.of(at, 4 * divisions)
                m.value.startsWith("<forward") -> at += m.groupValues[1].toLong()
                m.value.startsWith("<backup") -> at -= m.groupValues[2].toLong()
                "<chord/>" !in m.value -> at += m.groupValues[3].toLong()
            }
        }
        assertEquals(1, score.parts.size.coerceAtMost(1))
        return times
    }

    /** Words written under a staff (between a keyboard's staves) are under it in the MusicXML too. */
    @Test
    fun wordsUnderAStaffAreBelowIt() {
        val events = listOf(placed(chord(Pitch(0, 5), type = NoteType.WHOLE, onset = Fraction.ZERO), 70.0))
        val staff = staff(1, events, time = TimeSignature(4, 4)).copy(directions = listOf(Words(68.0, "caisse claire", below = true)))
        val xml = MusicXmlWriter.write(ScoreReading(listOf(Part(1)), listOf(ScoreMeasure(1, 0, true, true, listOf(staff)))))
        assertEquals(true, "<direction placement=\"below\"><direction-type><words>caisse claire</words>" in xml)
    }

    /**
     * The room the PDF leaves between the staves of a line is written as the file's staff distance
     * (in tenths of a staff space): its music view keeps it, where Verovio packed them closer
     * (J'ai encore rêvé d'elle, 2026-12-04). The narrowest gap of each line, the middle one of
     * all lines; a staff left out does not count.
     */
    @Test
    fun theRoomBetweenStavesIsTheFilesStaffDistance() {
        val events = listOf(placed(chord(Pitch(0, 5), type = NoteType.WHOLE, onset = Fraction.ZERO), 70.0))
        fun at(n: Int, top: Double) = staff(n, events, time = TimeSignature(4, 4)).copy(box = StaffBox(n, 50.0, 300.0, top, top + 20.0, 5.0, 70.0))
        val measures = listOf(
            // gaps of 8 and 12 spaces: 8
            ScoreMeasure(1, 0, true, true, listOf(at(1, 100.0), at(2, 160.0), at(3, 240.0))),
            // 7.6 spaces, the staff between them left out
            ScoreMeasure(2, 0, true, false, listOf(at(1, 400.0), at(2, 430.0).copy(hidden = true), at(3, 458.0))),
            ScoreMeasure(3, 0, true, false, listOf(at(1, 600.0), at(2, 660.0), at(3, 720.0))),
        )
        val doc = parse(MusicXmlWriter.write(ScoreReading(listOf(Part(1), Part(1), Part(1)), measures)))
        assertEquals("80", doc.all("staff-distance").single().textContent)
        // a single staff: nothing to say
        val alone = parse(MusicXmlWriter.write(ScoreReading(listOf(Part(1)), listOf(ScoreMeasure(1, 0, true, true, listOf(at(1, 100.0)))))))
        assertEquals(0, alone.all("staff-distance").size)
    }

    /**
     * A staff the PDF draws on a line though it only rests there keeps an invisible clef, at the
     * line's last measure: Verovio hides a staff with no note on a line, the voice of an
     * introduction disappeared with its chord symbols and tempo (J'ai encore rêvé d'elle, first
     * line, 2026-12-04). A staff the PDF leaves out, or one with notes, has none. The next line
     * where the staff is drawn states its clef again, shown: Verovio drew no clef at the start
     * of its lines after an invisible one (J'ai encore rêvé d'elle, the choir from measure 27,
     * 2026-12-16), nor on the line whose first measure has one.
     */
    @Test
    fun aStaffDrawnRestingOnALineKeepsAnInvisibleClef() {
        val rest = { n: Int -> staff(n, listOf(placed(Rest(Duration(NoteType.WHOLE), Fraction.ZERO, 1), 70.0)), time = TimeSignature(4, 4)) }
        val note = { n: Int -> staff(n, listOf(placed(chord(Pitch(0, 4), type = NoteType.WHOLE, onset = Fraction.ZERO), 70.0)), time = TimeSignature(4, 4)) }
        val measures = listOf(
            // the first line: the voice rests, the piano plays
            ScoreMeasure(1, 0, true, true, listOf(rest(1), note(2))),
            ScoreMeasure(2, 0, false, false, listOf(rest(1), note(2))),
            // the second: the voice left out, as the PDF leaves it out
            ScoreMeasure(3, 0, true, false, listOf(rest(1).copy(hidden = true), note(2))),
            // the third: the voice sings
            ScoreMeasure(4, 0, true, false, listOf(note(1), note(2))),
        )
        val doc = parse(MusicXmlWriter.write(ScoreReading(listOf(Part(1), Part(1)), measures)))
        val invisible = doc.all("clef").filter { it.getAttribute("print-object") == "no" }
        assertEquals(listOf("2"), invisible.map { (it.parentNode.parentNode as Element).getAttribute("number") })
        assertEquals("P1", (invisible.single().parentNode.parentNode.parentNode as Element).getAttribute("id"))
        assertEquals("G", invisible.single().all("sign").single().textContent)
        val voice = doc.all("part").first().all("measure")
        assertEquals(listOf(1, 0, 0, 1), voice.map { m -> m.all("clef").count { it.getAttribute("print-object") != "no" } })
    }

    /**
     * A tuplet has its bracket unless its notes are all under one beam: a triplet of a rest and two
     * eighths, or of three quarters, could not be read without (J'ai encore rêvé d'elle, measure
     * 19, 2026-12-03); three eighths beamed together have their number alone.
     */
    @Test
    fun aTupletHasItsBracketUnlessOneBeamHoldsIt() {
        val third = Fraction.of(2, 3)
        fun eighth(at: Long, vararg beams: BeamMark) = Chord(listOf(Pitch(0, 5)), Duration(NoteType.EIGHTH, tuplet = third), Stem.UP, Fraction.of(at, 12), 1, beams = beams.toList())
        val beamed = listOf(eighth(0, BeamMark.BEGIN), eighth(1, BeamMark.CONTINUE), eighth(2, BeamMark.END))
        assertEquals(false, "bracket=\"yes\"" in MusicXmlWriter.tupletMarks(beamed)[0].orEmpty())
        val withRest = listOf(Rest(Duration(NoteType.EIGHTH, tuplet = third), Fraction.ZERO, 1), eighth(1, BeamMark.BEGIN), eighth(2, BeamMark.END))
        assertEquals(true, "bracket=\"yes\"" in MusicXmlWriter.tupletMarks(withRest)[0].orEmpty())
        val quarters = (0 until 3).map { Chord(listOf(Pitch(0, 5)), Duration(NoteType.QUARTER, tuplet = third), Stem.UP, Fraction.of(it.toLong(), 6), 1) }
        assertEquals(true, "bracket=\"yes\"" in MusicXmlWriter.tupletMarks(quarters)[0].orEmpty())
    }
}
