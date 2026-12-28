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

/**
 * Writes a [ScoreReading] as a MusicXML 4.0 partwise score. Each measure and note gets an id
 * ([ScoreReading.measureId], [ScoreReading.noteId]) that [ScoreReading.notePlaces] finds on the page.
 * What is not read yet is not written: the accidentals written are the ones drawn (a renderer
 * draws only those), tuplets get their time-modification and a bracket unless one beam holds
 * them, and there are no slurs,
 * dynamics or lyrics. The pitches are the ones heard: under an octave line they are an octave off
 * what is drawn, and an octave-shift says so.
 */
object MusicXmlWriter {
    /**
     * The groups of all the parts, drawing nothing, that a score whose systems hide staves (a PDF
     * hiding the empty staves of a line) needs for Verovio to hide them too: it does so in a score
     * of two groups of staves or more only (Score::ScoreDefNeedsOptimization, "condense": "auto"),
     * and each part of several staves is one (its brace).
     */
    internal fun hidingGroups(score: ScoreReading): Int = when {
        score.measures.none { m -> m.staves.any { it.hidden } } -> 0
        // only parts of several staves: their braces are all there is to count
        score.parts.none { it.staves == 1 } -> 0
        else -> (2 - score.parts.count { it.staves > 1 }).coerceIn(0, 2)
    }

    fun write(score: ScoreReading, title: String? = null): String {
        val divisions = divisions(score)
        val out = StringBuilder()
        out.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
        out.append("<!DOCTYPE score-partwise PUBLIC \"-//Recordare//DTD MusicXML 4.0 Partwise//EN\" \"http://www.musicxml.org/dtds/partwise.dtd\">\n")
        out.append("<score-partwise version=\"4.0\">\n")
        // the title the page writes, else the one given (the file's name)
        (score.header.title ?: title)?.let { out.append("  <work><work-title>${escape(it)}</work-title></work>\n") }
        val creators = listOfNotNull(score.header.composer?.let { "composer" to it }, score.header.lyricist?.let { "lyricist" to it })
        if (creators.isNotEmpty()) {
            out.append("  <identification>")
            creators.forEach { (type, name) -> out.append("<creator type=\"$type\">${escape(name)}</creator>") }
            out.append("</identification>\n")
        }
        staffDistance(score)?.let { out.append("  <defaults><staff-layout><staff-distance>$it</staff-distance></staff-layout></defaults>\n") }
        out.append("  <part-list>\n")
        // the groups that let Verovio hide the staves left out: around the first run of parts of
        // one staff, never around a part of several (Verovio then leaves out its brace); the second
        // one, when needed, around the first of them
        val groups = hidingGroups(score)
        val first = score.parts.indexOfFirst { it.staves == 1 }
        val run = if (first < 0) -1 else (first until score.parts.size).takeWhile { score.parts[it].staves == 1 }.last()
        val start = { g: Int -> out.append("    <part-group type=\"start\" number=\"$g\"><group-symbol>none</group-symbol><group-barline>no</group-barline></part-group>\n") }
        val stop = { g: Int -> out.append("    <part-group type=\"stop\" number=\"$g\"/>\n") }
        score.parts.forEachIndexed { p, part ->
            if (p == first) for (g in 1..groups) start(g)
            out.append("    <score-part id=\"P${p + 1}\"><part-name>${escape(part.name ?: "Part ${p + 1}")}</part-name></score-part>\n")
            if (p == first && groups >= 2) stop(2)
            if (p == run && groups >= 1) stop(1)
        }
        out.append("  </part-list>\n")
        var firstStaff = 0
        score.parts.forEachIndexed { p, part ->
            out.append("  <part id=\"P${p + 1}\">\n")
            var previous: List<MeasureStaff>? = null
            // what runs on from measure to measure on each staff: its octave line, its ties
            val running = Array(part.staves) { Running() }
            val lines = lines(score.measures)
            // numbered as the PDF numbers them (at least from the start)
            val shift = numberShift(score.measures)
            val pickup = score.measures.firstOrNull()?.let(::isPickup) == true
            score.measures.forEachIndexed { index, measure ->
                val staves = (0 until part.staves).mapNotNull { measure.staves.getOrNull(firstStaff + it) }
                // the staves the PDF draws on this line though they only rest there, at its last
                // measure: an invisible clef in a line's first measure hides the clef Verovio draws
                // at its start
                val line = lines.first { index in it }
                val resting = line.takeIf { it.last() == index }?.let { line ->
                    staves.indices.filter { s ->
                        !staves[s].hidden && line.none { i -> score.measures[i].staves.getOrNull(firstStaff + s)?.events.orEmpty().any { it.event is Chord } }
                    }.toSet()
                }.orEmpty()
                val next = score.measures.getOrNull(index + 1)?.let { m -> (0 until part.staves).mapNotNull { m.staves.getOrNull(firstStaff + it) } }
                writeMeasure(
                    out, measure, staves, previous, next, firstStaff, part.staves, divisions, running,
                    last = index == score.measures.lastIndex, resting = resting, lineStart = line.first() == index,
                    number = measure.rank + shift, implicit = pickup && index == 0 && measure.rank + shift == 0,
                )
                previous = staves
            }
            out.append("  </part>\n")
            firstStaff += part.staves
        }
        out.append("</score-partwise>\n")
        return out.toString()
    }

    /**
     * What to add to a measure's rank to number it as the PDF does. The numbers printed over the
     * first systems say it (the most of the first [SHIFT_SAMPLES] read agree, so one misread digit
     * does not count): engravers differ, some count a pickup as measure 1, others as 0. Without
     * them a pickup ([isPickup]) is measure 0, as most engravers number it, else the first is 1.
     */
    internal fun numberShift(measures: List<ScoreMeasure>): Int {
        val printed = measures.mapNotNull { m -> m.printed?.let { it - m.rank } }.filter { it >= -1 }.take(SHIFT_SAMPLES)
        val counts = printed.groupingBy { it }.eachCount()
        val best = counts.values.maxOrNull()
        return printed.firstOrNull { counts[it] == best } ?: if (measures.firstOrNull()?.let(::isPickup) == true) -1 else 0
    }

    private const val SHIFT_SAMPLES = 3

    /**
     * Whether [measure] is shorter than its time: no voice of any staff lasts the whole of it
     * (the first measure of a song begun on its last beat, a pickup).
     */
    internal fun isPickup(measure: ScoreMeasure): Boolean {
        val length = measure.staves.firstNotNullOfOrNull { it.time }?.measureLength ?: return false
        val ends = measure.staves.flatMap { staff ->
            staff.events.groupBy { it.event.voice }.values.mapNotNull { inVoice ->
                inVoice.filter { (it.event as? Chord)?.grace != true }.maxOfOrNull { it.event.onset + it.event.duration.length }
            }
        }
        return ends.isNotEmpty() && ends.all { it < length }
    }

    private fun writeMeasure(
        out: StringBuilder,
        measure: ScoreMeasure,
        staves: List<MeasureStaff>,
        previous: List<MeasureStaff>?,
        next: List<MeasureStaff>?,
        firstStaff: Int,
        staffCount: Int,
        divisions: Long,
        running: Array<Running>,
        last: Boolean,
        resting: Set<Int> = emptySet(),
        lineStart: Boolean = false,
        number: Int = measure.rank,
        implicit: Boolean = false,
    ) {
        out.append("    <measure number=\"$number\"${if (implicit) " implicit=\"yes\"" else ""} id=\"${ScoreReading.measureId(measure.rank)}\">\n")
        if (measure.rank > 1 && (measure.newPage || measure.newSystem)) {
            out.append(if (measure.newPage) "      <print new-page=\"yes\"/>\n" else "      <print new-system=\"yes\"/>\n")
        }
        // what changed since the measure before (everything in the first one)
        val first = staves.firstOrNull()
        // an ending that starts here, a repeat that starts here: one left barline
        val left = StringBuilder()
        if (first?.repeatStart == true) left.append("<bar-style>heavy-light</bar-style>")
        first?.endingStart?.let { left.append("<ending number=\"$it\" type=\"start\"/>") }
        if (first?.repeatStart == true) left.append("<repeat direction=\"forward\"/>")
        if (left.isNotEmpty()) out.append("      <barline location=\"left\">").append(left).append("</barline>\n")
        val attributes = StringBuilder()
        if (previous == null) {
            attributes.append("        <divisions>$divisions</divisions>\n")
        }
        first?.let { staff ->
            if (previous == null || previous.firstOrNull()?.key != staff.key) attributes.append(key(staff.key))
            staff.time?.takeIf { previous == null || previous.firstOrNull()?.time != it }?.let { attributes.append(time(it)) }
        }
        if (previous == null && staffCount > 1) attributes.append("        <staves>$staffCount</staves>\n")
        staves.forEachIndexed { s, staff ->
            val before = previous?.getOrNull(s)?.let { it.clefChanges.lastOrNull()?.value ?: it.clef }
            val changed = staff.clef?.takeIf { previous == null || before != it }
            changed?.let { attributes.append(clef(it, s + 1, staffCount)) }
            // after an invisible clef, Verovio draws none at the start of the lines that follow:
            // stated again, shown, at the next one the staff is drawn on (a clef keeps a staff
            // Verovio would hide)
            if (lineStart && running[s].clefHidden && !staff.hidden) {
                if (changed == null) (before ?: staff.clef)?.let { attributes.append(clef(it, s + 1, staffCount)) }
                running[s].clefHidden = false
            }
        }
        if (attributes.isNotEmpty()) out.append("      <attributes>\n").append(attributes).append("      </attributes>\n")

        val length = measureLength(staves)
        // with a time signature, a voice read longer than the measure keeps what fits in it: the
        // rest would make the measure last longer than its signature (an error of the reading
        // shifting the whole music after it, for the player)
        val fixed = staves.any { it.time != null }
        var cursor = Fraction.ZERO
        // a tempo mark changes the tempo where its text starts along the measure, in any staff:
        // with the first note or rest from its left edge on, or one it starts over (its head or
        // stem: Halleluya's scan, 105, "♩. = 50" over the first chord's stem, written after that
        // chord, half a measure late); past it, with the next, whatever note is still held (121,
        // maintainer 2026-12-28: "♩. = 42" after the dotted chord's dots, the change after the left
        // hand's eighth). It is written, for its own staff, where a staff's first voice has an
        // event starting then
        val firstVoices = staves.map { staff ->
            val first = staff.events.minOfOrNull { it.event.voice }
            staff.events.filter { it.event.voice == first && (it.event as? Chord)?.grace != true }
        }
        val tempos = staves.flatMapIndexed { s, staff ->
            staff.directions.filterIsInstance<TempoMark>().map { tempo ->
                val timed = staves.flatMap { it.events }.filter { (it.event as? Chord)?.grace != true }
                val at = (timed.filter { it.box.left >= tempo.x - TEMPO_OVER * staff.box.space }.minByOrNull { it.box.left }
                    ?: timed.maxByOrNull { it.box.left })?.event?.onset ?: Fraction.ZERO
                val host = (listOf(s) + staves.indices).firstOrNull { h -> firstVoices[h].any { it.event.onset == at } } ?: s
                Triple(tempo, s, at) to host
            }
        }
        staves.forEachIndexed { s, staff ->
            // the chord symbols over the staff, each where the music of the whole system is under it
            val harmonies = staff.directions.filterIsInstance<Harmony>()
            if (harmonies.isNotEmpty()) {
                if (cursor > Fraction.ZERO) out.append("      <backup><duration>${units(cursor, divisions)}</duration></backup>\n")
                cursor = Fraction.ZERO
                for (harmony in harmonies.sortedBy { it.x }) {
                    val at = ChordFit.harmonyOnset(harmony.x, measure.staves, length, harmony.chord)
                    if (at > cursor) out.append("      <forward><duration>${units(at - cursor, divisions)}</duration></forward>\n")
                    if (at < cursor) out.append("      <backup><duration>${units(cursor - at, divisions)}</duration></backup>\n")
                    cursor = at
                    out.append(direction(harmony, s + 1, staffCount))
                }
            }
            // an octave line ending at the barline stops right after the staff's last note: Verovio
            // ends it on the note before the stop, at the next measure's start the other staff's
            // last (Halleluya's scan, 115: the line ending before the right hand's last sixteenth)
            val nextOttava = next?.getOrNull(s)?.events?.let { events ->
                val first = events.minOfOrNull { it.event.voice }
                events.filter { it.event.voice == first }.map { it.event }.filterIsInstance<Chord>().minByOrNull { it.onset }?.ottava
            }
            val shifted = staff.events.withIndex().filter { (_, placed) -> (placed.event as? Chord)?.let { !it.grace && it.ottava != 0 } == true }
            val stopAfter = shifted.lastOrNull()?.takeIf { (_, last) -> nextOttava != null && nextOttava != (last.event as Chord).ottava }
                ?.let { shifted.maxWith(compareBy<IndexedValue<PlacedEvent>>({ it.value.event.onset }, { it.value.box.left })).index }
            val bare = sharedHeads(staff)
            val voices = staff.events.withIndex()
                .mapNotNull { (index, placed) ->
                    (if (fixed) cut(placed.event, length) else placed.event)?.let { IndexedValue(index, placed.copy(event = it)) }
                }
                .groupBy { it.value.event.voice }.toSortedMap()
            for ((voice, events) in voices) {
                if (cursor > Fraction.ZERO) out.append("      <backup><duration>${units(cursor, divisions)}</duration></backup>\n")
                cursor = Fraction.ZERO
                val changes = if (voice == voices.firstKey()) staff.clefChanges.toMutableList() else mutableListOf()
                val directions = if (voice == voices.firstKey()) staff.directions.filterNot { it is Harmony || it is TempoMark }.toMutableList() else mutableListOf()
                val carried = if (voice == voices.firstKey()) tempos.filter { it.second == s }.map { it.first }.sortedBy { it.third }.toMutableList() else mutableListOf()
                val ordered = events.sortedWith(compareBy({ it.value.event.onset }, { if ((it.value.event as? Chord)?.grace == true) 0 else 1 }))
                val tuplets = tupletMarks(ordered.map { it.value.event })
                // a tuplet starting with a rest before a beam running on past it: the rest opens the
                // beam, the tuplet in it (across the beam's start, Verovio stretched the tuplet to the
                // beam's end: Halleluya's scan, 121, the eighth after a triplet timed a triplet's)
                val restBeams = mutableSetOf<Int>()
                val reopened = mutableSetOf<Int>()
                for (p in ordered.indices) {
                    if (ordered[p].value.event !is Rest || tuplets[p]?.contains("type=\"start\"") != true) continue
                    val first = ordered.getOrNull(p + 1)?.value?.event as? Chord ?: continue
                    if (first.beams.firstOrNull() != BeamMark.BEGIN || first.duration.tuplet != ordered[p].value.event.duration.tuplet) continue
                    val stop = (p + 1 until ordered.size).firstOrNull { tuplets[it]?.contains("type=\"stop\"") == true } ?: continue
                    if ((ordered[stop].value.event as? Chord)?.beams?.firstOrNull() != BeamMark.CONTINUE) continue
                    restBeams += p
                    reopened += p + 1
                }
                for ((position, indexed) in ordered.withIndex()) {
                    val (index, placed) = indexed
                    val event = placed.event
                    while (changes.isNotEmpty() && changes.first().x < placed.box.left) {
                        out.append("      <attributes>\n").append(clef(changes.removeAt(0).value, s + 1, staffCount)).append("      </attributes>\n")
                    }
                    if (event.onset > cursor) {
                        out.append("      <forward><duration>${units(event.onset - cursor, divisions)}</duration></forward>\n")
                        cursor = event.onset
                    }
                    // what is written over the music, before the note it stands over
                    while (carried.isNotEmpty() && carried.first().third <= event.onset && !(event is Chord && event.grace)) {
                        val (tempo, own) = carried.removeAt(0)
                        out.append(direction(tempo, own + 1, staffCount))
                    }
                    while (directions.isNotEmpty() && directions.first().x <= placed.box.left + DIRECTION_REACH) {
                        out.append(direction(directions.removeAt(0), s + 1, staffCount))
                    }
                    // the octave line follows the staff's first voice
                    if (event is Chord && voice == voices.firstKey() && event.ottava != running[s].ottava) {
                        if (running[s].ottava != 0) out.append(octaveShift("stop", running[s].ottava, s + 1, staffCount))
                        if (event.ottava != 0) out.append(octaveShift(if (event.ottava > 0) "down" else "up", event.ottava, s + 1, staffCount))
                        running[s].ottava = event.ottava
                    }
                    val ids = { k: Int -> ScoreReading.noteId(measure.rank, firstStaff + s + 1, index, k) }
                    val musicXmlVoice = s * 4 + voice
                    val written = if (position in reopened && event is Chord) event.copy(beams = listOf(BeamMark.CONTINUE) + event.beams.drop(1)) else event
                    writeEvent(
                        out, written, length, divisions, musicXmlVoice, if (staffCount > 1) s + 1 else null, staff.clef, ids, running[s].tied,
                        tuplets[position].orEmpty(), bare[index].orEmpty(), restBeam = position in restBeams,
                    )
                    if (!(event is Chord && event.grace)) cursor = event.onset + duration(event, length)
                    if (index == stopAfter && running[s].ottava != 0) {
                        out.append(octaveShift("stop", running[s].ottava, s + 1, staffCount))
                        running[s].ottava = 0
                    }
                }
                changes.forEach { out.append("      <attributes>\n").append(clef(it.value, s + 1, staffCount)).append("      </attributes>\n") }
                directions.forEach { out.append(direction(it, s + 1, staffCount)) }
                carried.forEach { (tempo, own) -> out.append(direction(tempo, own + 1, staffCount)) }
            }
            // a staff with nothing read fills its measure with a rest, so the parts keep in step
            if (voices.isEmpty()) {
                if (cursor > Fraction.ZERO) out.append("      <backup><duration>${units(cursor, divisions)}</duration></backup>\n")
                out.append("      <note><rest measure=\"yes\"/><duration>${units(length, divisions)}</duration><voice>${s * 4 + 1}</voice>")
                if (staffCount > 1) out.append("<staff>${s + 1}</staff>")
                out.append("</note>\n")
                cursor = length
            }
            // a staff with no note on its line, which Verovio would hide where the PDF draws it,
            // kept by a clef it draws nothing of ("Always show staves with a clef change",
            // ScoreDefOptimizeFunctor::VisitStaff)
            if (s in resting) (staff.clefChanges.lastOrNull()?.value ?: staff.clef)?.let { kept ->
                out.append("      <attributes>\n").append(clef(kept, s + 1, staffCount, shown = false)).append("      </attributes>\n")
                running[s].clefHidden = true
            }
            // the syllables sung where no note is drawn: on hidden, silent notes of a voice of their
            // own, when their place says (between the notes around them), on the sixteenth
            val carried = carriers(staff, length)
            if (carried.isNotEmpty()) {
                val used = staff.events.map { it.event.voice }.toSet()
                val voice = (1..4).firstOrNull { it !in used }
                // a pitch no note of the measure has (its silent note may not end a note heard), on
                // the staff's middle line or near it: the lyrics are drawn under the staff
                val middle = staff.clef?.diatonicAt(4) ?: Pitch(6, 4).diatonic
                val taken = staff.events.flatMap { (it.event as? Chord)?.pitches.orEmpty() }.mapNotNull { it?.diatonic }.toSet()
                val pitch = listOf(0, 1, -1, 2, -2, 3, -3).map { middle + it }.firstOrNull { it !in taken }?.let { Pitch.ofDiatonic(it) }
                if (voice != null && pitch != null) {
                    if (cursor > Fraction.ZERO) out.append("      <backup><duration>${units(cursor, divisions)}</duration></backup>\n")
                    cursor = Fraction.ZERO
                    val on = if (staffCount > 1) "<staff>${s + 1}</staff>" else ""
                    for ((at, lyrics) in carried) {
                        if (at > cursor) out.append("      <forward><duration>${units(at - cursor, divisions)}</duration></forward>\n")
                        out.append("      <note print-object=\"no\" dynamics=\"0\">").append(pitchElement(pitch, staff.clef))
                            .append("<duration>${units(CARRIER, divisions)}</duration><voice>${s * 4 + voice}</voice><type>16th</type>$on")
                        lyrics.forEach { out.append("<lyric number=\"${it.number}\"><syllabic>${it.syllabic.musicXml}</syllabic><text>${escape(it.text)}</text></lyric>") }
                        out.append("</note>\n")
                        cursor = at + CARRIER
                    }
                }
            }
            // the sustain pedal, when the first note it is under (any voice) is struck; after the
            // last note, at the measure's end
            for (pedal in staff.pedals) {
                val at = staff.events.filter { (it.event as? Chord)?.grace != true && it.box.left + DIRECTION_REACH >= pedal.x }
                    .minOfOrNull { it.event.onset }?.coerceAtMost(length) ?: length
                if (at < cursor) out.append("      <backup><duration>${units(cursor - at, divisions)}</duration></backup>\n")
                if (at > cursor) out.append("      <forward><duration>${units(at - cursor, divisions)}</duration></forward>\n")
                cursor = at
                val on = if (staffCount > 1) "<staff>${s + 1}</staff>" else ""
                out.append("      <direction placement=\"below\"><direction-type><pedal type=\"${if (pedal.down) "start" else "stop"}\" line=\"no\" sign=\"yes\"/></direction-type>$on</direction>\n")
            }
            // a line still running at the score's end stops there
            if (last && running[s].ottava != 0) {
                out.append(octaveShift("stop", running[s].ottava, s + 1, staffCount))
                running[s].ottava = 0
            }
        }
        // a repeat's end (else a double or final barline: a plain one goes without saying) and an
        // ending that stops here: one right barline
        val right = StringBuilder()
        val style = if (first?.repeatEnd == true) BarStyle.LIGHT_HEAVY else first?.barStyle?.takeIf { it != BarStyle.REGULAR }
        style?.let { right.append("<bar-style>${it.musicXml}</bar-style>") }
        first?.endingStop?.let { (numbers, closed) -> right.append("<ending number=\"$numbers\" type=\"${if (closed) "stop" else "discontinue"}\"/>") }
        if (first?.repeatEnd == true) right.append("<repeat direction=\"backward\"/>")
        if (right.isNotEmpty()) out.append("      <barline location=\"right\">").append(right).append("</barline>\n")
        out.append("    </measure>\n")
    }

    private fun writeEvent(
        out: StringBuilder,
        event: Event,
        length: Fraction,
        divisions: Long,
        voice: Int,
        staff: Int?,
        clef: Clef?,
        id: (Int) -> String,
        tied: MutableMap<Pitch, MutableList<Boolean>>,
        tuplet: String = "",
        bare: Set<Int> = emptySet(),
        restBeam: Boolean = false,
    ) {
        val tail = StringBuilder()
        val duration = event.duration
        if (event is Rest && event.wholeMeasure) {
            out.append("      <note><rest measure=\"yes\"/><duration>${units(length, divisions)}</duration><voice>$voice</voice>")
            staff?.let { out.append("<staff>$it</staff>") }
            // held, the whole measure waits (Pas de boogie woogie, 10)
            if (event.fermata) out.append("<notations>").append(FERMATA).append("</notations>")
            out.append("</note>\n")
            return
        }
        tail.append("<voice>$voice</voice><type>${duration.type.musicXml}</type>")
        repeat(duration.dots) { tail.append("<dot/>") }
        // after the accidental, in MusicXML's order
        val after = StringBuilder()
        if (duration.tuplet != Fraction.of(1)) {
            after.append("<time-modification><actual-notes>${duration.tuplet.denominator}</actual-notes>")
            after.append("<normal-notes>${duration.tuplet.numerator}</normal-notes></time-modification>")
        }
        when (event) {
            is Rest -> {
                out.append("      <note><rest/><duration>${units(duration.length, divisions)}</duration>").append(tail).append(after)
                staff?.let { out.append("<staff>$it</staff>") }
                if (restBeam) out.append("<beam number=\"1\">begin</beam>")
                if (event.fermata || tuplet.isNotEmpty()) out.append("<notations>").append(tuplet).append(if (event.fermata) FERMATA else "").append("</notations>")
                out.append("</note>\n")
            }
            is Chord -> {
                when (event.stem) {
                    Stem.UP -> after.append("<stem>up</stem>")
                    Stem.DOWN -> after.append("<stem>down</stem>")
                    Stem.NONE -> Unit
                }
                // an x head between the stem and the staff, as MusicXML orders them
                val onStaff = staff?.let { "<staff>$it</staff>" }.orEmpty()
                // the beams once, on the chord's first note (as MuseScore writes them)
                val beams = event.beams.withIndex().joinToString("") { (level, mark) -> "<beam number=\"${level + 1}\">${mark.musicXml}</beam>" }
                val marks = listOfNotNull("<accent/>".takeIf { Articulation.ACCENT in event.articulations }, "<staccato/>".takeIf { Articulation.STACCATO in event.articulations })
                val articulations = if (marks.isEmpty()) "" else marks.joinToString("", "<articulations>", "</articulations>")
                event.pitches.forEachIndexed { k, pitch ->
                    // a tie stops on the note it was read to end on, else on the next note of its
                    // pitch (over a line break), and may start again there
                    // several ties of one pitch may be open (two voices on one note): a note a tie
                    // was read to end on takes one read to its end, any other one a tie over a line break
                    val open = pitch?.let { tied[it] }
                    val taken = when {
                        open == null || event.grace -> null
                        event.tieEnds == null -> open.indices.firstOrNull()
                        k in event.tieEnds -> open.indexOf(true).takeIf { it >= 0 } ?: open.indexOf(false).takeIf { it >= 0 }
                        else -> open.indexOf(false).takeIf { it >= 0 }
                    }
                    val stop = taken != null
                    if (taken != null && open != null) {
                        open.removeAt(taken)
                        if (open.isEmpty()) tied.remove(pitch)
                    }
                    val start = pitch != null && !event.grace && k in event.ties
                    if (start && pitch != null) tied.getOrPut(pitch) { mutableListOf() } += event.tieEnds != null && k !in event.openTies
                    val ties = listOf("stop" to stop, "start" to start).filter { it.second }.map { it.first }
                    out.append("      <note id=\"${id(k)}\">")
                    // a grace eighth alone is an acciaccatura, drawn slashed
                    if (event.grace) out.append(if (event.duration.type == NoteType.EIGHTH && event.beams.isEmpty()) "<grace slash=\"yes\"/>" else "<grace/>")
                    if (k > 0) out.append("<chord/>")
                    val cross = k in event.crossHeads
                    out.append(pitchElement(pitch, clef, unpitched = cross))
                    if (!event.grace) out.append("<duration>${units(duration.length, divisions)}</duration>")
                    ties.forEach { out.append("<tie type=\"$it\"/>") }
                    out.append(tail)
                    event.accidentals[k]?.let { alter -> ACCIDENTALS[alter]?.let { out.append("<accidental>$it</accidental>") } }
                    out.append(after)
                    if (cross) out.append("<notehead>x</notehead>") else if (k in bare) out.append("<notehead>none</notehead>")
                    out.append(onStaff)
                    if (k == 0) out.append(beams)
                    // the tuplet, the staccato, the accent and the fermata once, on the chord's first note: Verovio draws one per note
                    val notations = ties.joinToString("") { "<tied type=\"$it\"/>" } + (if (k == 0) tuplet + articulations else "") +
                        (if (event.arpeggiate) "<arpeggiate/>" else "") + (if (event.fermata && k == 0) FERMATA else "")
                    if (notations.isNotEmpty()) out.append("<notations>").append(notations).append("</notations>")
                    // the syllables once, on the chord's first note
                    if (k == 0) event.lyrics.forEach { out.append("<lyric number=\"${it.number}\"><syllabic>${it.syllabic.musicXml}</syllabic><text>${escape(it.text)}</text></lyric>") }
                    out.append("</note>\n")
                }
            }
        }
    }

    /**
     * Where the tuplets of a voice's [events] (in order) start and stop, by position: MusicXML's
     * `<tuplet>` notations, which Verovio needs to play time-modified notes at their time (else it
     * plays them at their written value). A tuplet is a run of notes and rests of one ratio; it
     * closes when what is written in it makes its actual notes of its smallest value (three eighths
     * for a triplet of eighths, a quarter and an eighth too), or when the run ends.
     */
    /**
     * The heads drawn once for two voices that are written with no head on one of their notes, by
     * the index of the event in [staff] and the place of the note in its chord: a stem up and a stem
     * down struck together on one head (their heads drawn at one place), both black or both
     * hollow, one note dotted more than the other. Verovio draws unisons of the same dots as one
     * head, but those whose dots differ side by side, a double note with two stems where the PDF
     * draws one head (Halleluya, scan, measures 39, 46, 55). The more dotted note keeps its stem
     * and dot, the other one its head, drawn where the PDF draws it.
     */
    internal fun sharedHeads(staff: MeasureStaff): Map<Int, Set<Int>> {
        val chords = staff.events.withIndex().mapNotNull { (i, placed) ->
            (placed.event as? Chord)?.takeIf { !it.grace && it.stem != Stem.NONE }?.let { Triple(i, it, placed.box) }
        }
        val bare = HashMap<Int, MutableSet<Int>>()
        for ((i, up, upBox) in chords.filter { it.second.stem == Stem.UP }) {
            for ((j, down, downBox) in chords.filter { it.second.stem == Stem.DOWN }) {
                if (up.voice == down.voice || up.onset != down.onset || up.duration.dots == down.duration.dots) continue
                if ((up.duration.type == NoteType.HALF) != (down.duration.type == NoteType.HALF)) continue
                if (kotlin.math.abs(upBox.left - downBox.left) > SHARED_HEAD * staff.box.space) continue
                val (dotted, other) = if (up.duration.dots > down.duration.dots) (i to up) to down else (j to down) to up
                dotted.second.pitches.forEachIndexed { k, pitch ->
                    if (pitch != null && pitch in other.pitches) bare.getOrPut(dotted.first) { mutableSetOf() } += k
                }
            }
        }
        return bare
    }

    internal fun tupletMarks(events: List<Event>): Map<Int, String> {
        val marks = HashMap<Int, String>()
        var start = -1
        var written = Fraction.ZERO
        var smallest = Fraction.ZERO
        fun close(last: Int) {
            // its bracket, unless one beam holds all its notes (a rest in it, or quarters, need it)
            val notes = events.subList(start, last + 1).filter { (it as? Chord)?.grace != true }
            val beamed = notes.size > 1 && notes.all { it is Chord } &&
                (notes.first() as Chord).beams.firstOrNull() == BeamMark.BEGIN && (notes.last() as Chord).beams.firstOrNull() == BeamMark.END &&
                notes.drop(1).dropLast(1).all { (it as Chord).beams.firstOrNull() == BeamMark.CONTINUE }
            val opening = if (beamed) START else START_BRACKETED
            marks[start] = if (start == last) opening + STOP else opening
            if (last != start) marks[last] = STOP
            start = -1
        }
        events.forEachIndexed { i, event ->
            if ((event as? Chord)?.grace == true) return@forEachIndexed
            val ratio = event.duration.tuplet
            if (start >= 0 && (ratio == Fraction.of(1) || ratio != events[start].duration.tuplet)) close(i - 1)
            if (ratio == Fraction.of(1)) return@forEachIndexed
            val value = Duration(event.duration.type, event.duration.dots).length
            if (start < 0) {
                start = i
                written = Fraction.ZERO
                smallest = value
            }
            written += value
            if (value < smallest) smallest = value
            if (written >= smallest * Fraction.of(ratio.denominator)) close(i)
        }
        if (start >= 0) close(events.lastIndex)
        return marks
    }

    private const val START = "<tuplet type=\"start\" bracket=\"no\"/>"
    private const val START_BRACKETED = "<tuplet type=\"start\" bracket=\"yes\"/>"
    private const val STOP = "<tuplet type=\"stop\"/>"

    /** MusicXML's accidentals by the alter they show. */
    private val ACCIDENTALS = mapOf(-2 to "flat-flat", -1 to "flat", 0 to "natural", 1 to "sharp", 2 to "double-sharp")

    /** A note's pitch, or where it sits on a percussion staff (or unknown: no clef read). */
    private fun pitchElement(pitch: Pitch?, clef: Clef?, unpitched: Boolean = false): String = when {
        pitch == null -> "<unpitched/>"
        // a drum's note (an x head) where it is drawn, with no pitch to play
        clef?.sign == Clef.Sign.PERCUSSION || unpitched ->
            "<unpitched><display-step>${Pitch.STEPS[pitch.step]}</display-step><display-octave>${pitch.octave}</display-octave></unpitched>"
        else -> "<pitch><step>${Pitch.STEPS[pitch.step]}</step>" +
            (if (pitch.alter != 0) "<alter>${pitch.alter}</alter>" else "") + "<octave>${pitch.octave}</octave></pitch>"
    }

    private const val FERMATA = "<fermata type=\"upright\"/>"

    /** The length of a hidden note carrying a syllable sung where no note is drawn. */
    private val CARRIER = Fraction.of(1, 16)

    /**
     * When the [staff]'s syllables with no note under them are sung, in a measure [length] long:
     * where they are written between the notes around them (by x, from the measure's start to its
     * end), on the sixteenth, one after the other; the syllables of several lines at one time together.
     */
    private fun carriers(staff: MeasureStaff, length: Fraction): List<Pair<Fraction, List<Lyric>>> {
        if (staff.lyrics.isEmpty() || length <= Fraction.ZERO) return emptyList()
        // the measure's time against its x: its start, its notes (time going right), its end
        val anchors = mutableListOf(staff.box.left to 0.0)
        staff.events.filter { (it.event as? Chord)?.grace != true }.sortedBy { it.box.centerX }.forEach { placed ->
            val t = placed.event.onset.let { it.numerator.toDouble() / it.denominator }
            when {
                t > anchors.last().second && placed.box.centerX > anchors.last().first -> anchors += placed.box.centerX to t
                // the measure's first note is its start (not the clef and key before it)
                t == 0.0 && anchors.size == 1 && placed.box.centerX > anchors[0].first -> anchors[0] = placed.box.centerX to 0.0
            }
        }
        val end = length.numerator.toDouble() / length.denominator
        if (staff.box.right > anchors.last().first && end > anchors.last().second) anchors += staff.box.right to end
        fun timeAt(x: Double): Double {
            val after = anchors.indexOfFirst { it.first > x }
            if (after <= 0) return if (after == 0) 0.0 else anchors.last().second
            val (x0, t0) = anchors[after - 1]
            val (x1, t1) = anchors[after]
            return t0 + (x - x0) / (x1 - x0) * (t1 - t0)
        }
        val sixteenths = (length.numerator * 16 / length.denominator).toInt()
        val at = mutableMapOf<Int, MutableList<Lyric>>()
        staff.lyrics.groupBy { it.lyric.number }.values.forEach { line ->
            var last = -1
            for (placed in line.sortedBy { it.x }) {
                val n = maxOf(Math.round(timeAt(placed.x) * 16).toInt(), last + 1)
                if (n >= sixteenths) break
                at.getOrPut(n) { mutableListOf() } += placed.lyric
                last = n
            }
        }
        return at.toSortedMap().map { (n, lyrics) -> Fraction.of(n.toLong(), 16) to lyrics.sortedBy { it.number } }
    }

    /** How far right of a note's left edge (in spaces) a tempo mark's text may start and be over it: its head or stem. */
    private const val TEMPO_OVER = 2.0

    /** How far right of a note (in points) a direction may start and still stand over it. */
    private const val DIRECTION_REACH = 5.0

    /** How far apart (in spaces) the left of two notes may be and they still be drawn on one head. */
    private const val SHARED_HEAD = 0.5

    /**
     * A direction over staff [staff]: words, or a metronome mark with the tempo it sets (MusicXML's
     * sound tempo is in quarters a minute: a dotted quarter at 40 is 60).
     */
    /** The jump words say, as MusicXML's sound attributes: "D.C." back to the start, "D.S." to the segno, "To Coda", "Fine". */
    private fun jump(text: String): String? {
        val words = text.trim().lowercase()
        return when {
            Regex("""^(d\.\s?c\.|da capo)""").containsMatchIn(words) -> "dacapo=\"yes\""
            Regex("""^(d\.\s?s\.|dal segno)""").containsMatchIn(words) -> "dalsegno=\"segno\""
            words.startsWith("to coda") -> "tocoda=\"coda\""
            words.startsWith("fine") -> "fine=\"yes\""
            else -> null
        }
    }

    /**
     * A chord's kind as written with the signs of its altered notes ("m7(♭5)", not "m7(b5)"): a
     * letter "b" shown small reads as a 0 ("Cm709").
     */
    private fun withSigns(written: String): String =
        written.replace(Regex("""b(?=\d)"""), "♭").replace(Regex("""#(?=\d)"""), "♯")

    private fun direction(direction: Direction, staff: Int, staffCount: Int): String {
        val on = if (staffCount > 1) "<staff>$staff</staff>" else ""
        return when (direction) {
            // a jump's target, and the sound a player jumps by
            is Mark -> when (direction.kind) {
                Mark.Kind.SEGNO -> "      <direction placement=\"above\"><direction-type><segno/></direction-type>$on<sound segno=\"segno\"/></direction>\n"
                Mark.Kind.CODA -> "      <direction placement=\"above\"><direction-type><coda/></direction-type>$on<sound coda=\"coda\"/></direction>\n"
            }
            // a chord symbol: its root, its kind as written, its bass
            is Harmony -> with(direction.chord) {
                "      <harmony placement=\"above\"><root><root-step>$step</root-step>" + (if (alter != 0) "<root-alter>$alter</root-alter>" else "") + "</root>" +
                    "<kind text=\"${escape(withSigns(written))}\">${kind.musicXml}</kind>" +
                    (bassStep?.let { "<bass><bass-step>$it</bass-step>" + (if (bassAlter != 0) "<bass-alter>$bassAlter</bass-alter>" else "") + "</bass>" } ?: "") +
                    "$on</harmony>\n"
            }
            is Words -> "      <direction placement=\"${if (direction.below) "below" else "above"}\"><direction-type><words>${escape(direction.text)}</words></direction-type>$on" +
                (jump(direction.text)?.let { "<sound $it/>" } ?: "") + "</direction>\n"
            is TempoMark -> {
                val quarters = Duration(direction.beat, direction.dots).length * Fraction.of(4L * direction.perMinute)
                val tempo = quarters.numerator.toDouble() / quarters.denominator
                val sound = if (tempo == Math.floor(tempo)) tempo.toLong().toString() else String.format(java.util.Locale.ROOT, "%.2f", tempo)
                "      <direction placement=\"above\"><direction-type><metronome><beat-unit>${direction.beat.musicXml}</beat-unit>" +
                    "<beat-unit-dot/>".repeat(direction.dots) + "<per-minute>${direction.perMinute}</per-minute></metronome></direction-type>" +
                    "$on<sound tempo=\"$sound\"/></direction>\n"
            }
        }
    }

    /** What runs on over barlines on a staff: the octave line in force, the pitches tied on to their next note. */
    private class Running {
        var ottava = 0
        // an invisible clef written last: the next line states its clef again
        var clefHidden = false
        val tied = mutableMapOf<Pitch, MutableList<Boolean>>()
    }

    /**
     * An octave line starting or stopping on staff [staff]: [octaves] the notes sound off what is
     * drawn; MusicXML calls an "8va" a shift down (the notes are drawn lower than heard).
     */
    private fun octaveShift(type: String, octaves: Int, staff: Int, staffCount: Int): String {
        val on = if (staffCount > 1) "<staff>$staff</staff>" else ""
        val size = 7 * kotlin.math.abs(octaves) + 1
        return "      <direction><direction-type><octave-shift type=\"$type\" size=\"$size\"/></direction-type>$on</direction>\n"
    }

    private fun key(key: Key) = "        <key><fifths>${key.fifths}</fifths></key>\n"

    private fun time(time: TimeSignature) = "        <time><beats>${time.beats}</beats><beat-type>${time.beatType}</beat-type></time>\n"

    private fun clef(clef: Clef, staff: Int, staffCount: Int, shown: Boolean = true): String {
        val number = (if (staffCount > 1) " number=\"$staff\"" else "") + if (shown) "" else " print-object=\"no\""
        val sign = when (clef.sign) {
            Clef.Sign.G -> "G"
            Clef.Sign.F -> "F"
            Clef.Sign.C -> "C"
            Clef.Sign.PERCUSSION -> "percussion"
        }
        val line = if (clef.sign == Clef.Sign.PERCUSSION) "" else "<line>${clef.line}</line>"
        val octave = if (clef.octaveShift != 0) "<clef-octave-change>${clef.octaveShift}</clef-octave-change>" else ""
        return "        <clef$number><sign>$sign</sign>$line$octave</clef>\n"
    }

    /**
     * The room between the staves of a line, in tenths of a staff space (MusicXML's staff
     * distance): the narrowest gap between two staves drawn on each line, the middle one of all
     * lines; null with one staff to a line.
     */
    internal fun staffDistance(score: ScoreReading): Int? {
        val gaps = lines(score.measures).mapNotNull { line ->
            val shown = score.measures[line.first()].staves.filterNot { it.hidden }.map { it.box }.sortedBy { it.top }
            shown.zipWithNext { a, b -> (b.top - a.bottom) / a.space }.filter { it > 0 }.minOrNull()
        }.sorted()
        return gaps.getOrNull(gaps.size / 2)?.let { Math.round(it * 10).toInt() }
    }

    /** The lines of music: the indexes of their measures, in order. */
    private fun lines(measures: List<ScoreMeasure>): List<List<Int>> {
        val out = mutableListOf<MutableList<Int>>()
        measures.forEachIndexed { i, m -> if (i == 0 || m.newSystem || m.newPage) out += mutableListOf(i) else out.last() += i }
        return out
    }

    /**
     * How long a measure is: its time signature's length, else (none drawn yet) as long as its
     * longest voice, else a whole.
     */
    private fun measureLength(staves: List<MeasureStaff>): Fraction =
        staves.firstNotNullOfOrNull { it.time }?.measureLength
            ?: staves.flatMap { it.events }.filter { (it.event as? Rest)?.wholeMeasure != true && (it.event as? Chord)?.grace != true }
                .maxOfOrNull { it.event.onset + it.event.duration.length }
            ?: Fraction.of(1)

    /**
     * [event] within a measure [length] long: as it is when it ends in time, null when it starts
     * at the end or after, shortened to the longest value that fits when it crosses the end (the
     * MusicXML plays; the PDF shows the notes as drawn).
     */
    private fun cut(event: Event, length: Fraction): Event? {
        if (event is Rest && event.wholeMeasure) return event
        if (event is Chord && event.grace) return event.takeIf { it.onset < length }
        val left = length - event.onset
        if (left <= Fraction.ZERO) return null
        if (event.duration.length <= left) return event
        val shorter = NoteType.entries.flatMap { type -> (0..2).map { Duration(type, it) } }
            .filter { it.length <= left }.maxByOrNull { it.length } ?: return null
        return when (event) {
            is Chord -> event.copy(duration = shorter)
            is Rest -> event.copy(duration = shorter)
        }
    }

    private fun duration(event: Event, length: Fraction): Fraction =
        if (event is Rest && event.wholeMeasure) length else event.duration.length

    /** Divisions per quarter note: enough for every length and onset of the score to be a whole number of them. */
    private fun divisions(score: ScoreReading): Long {
        var divisions = 1L
        fun need(length: Fraction) {
            val quarters = length * Fraction.of(4)
            divisions = lcm(divisions, quarters.denominator)
        }
        score.measures.forEach { measure ->
            measure.staves.forEach { staff ->
                staff.time?.let { need(it.measureLength) }
                staff.events.forEach { need(it.event.duration.length); need(it.event.onset) }
                // the hidden notes of the lyrics sung with no note drawn, on sixteenths
                if (staff.lyrics.isNotEmpty()) need(CARRIER)
            }
        }
        return divisions
    }

    private fun units(length: Fraction, divisions: Long): Long {
        val quarters = length * Fraction.of(4 * divisions)
        return quarters.numerator / quarters.denominator
    }

    private fun lcm(a: Long, b: Long): Long = a / gcd(a, b) * b

    private tailrec fun gcd(a: Long, b: Long): Long = if (b == 0L) a else gcd(b, a % b)

    private fun escape(text: String) = text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
}
