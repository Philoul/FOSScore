package com.musigatto.fosscore.musicxml

import java.io.ByteArrayInputStream
import java.io.StringReader
import java.io.StringWriter
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilderFactory
import javax.xml.transform.OutputKeys
import javax.xml.transform.TransformerFactory
import javax.xml.transform.dom.DOMSource
import javax.xml.transform.stream.StreamResult
import org.w3c.dom.Document
import org.w3c.dom.Element
import org.w3c.dom.NodeList
import org.xml.sax.InputSource

/**
 * A MusicXML score kept as a DOM, so it can be changed before Verovio lays it out: hide parts,
 * move lyrics, change instruments. Files exported from notation tools often hold the whole
 * arrangement (voice, piano, strings, drums...) while the musician only wants to read one part.
 *
 * At parsing, notes the author hid are cleaned up (see [hideInvisibleNotes]).
 *
 * Not thread-safe: [prepare] changes the DOM and puts it back.
 */
class MusicXmlScore private constructor(private val doc: Document) {

    private val root: Element = doc.documentElement

    /** False for `score-timewise` files: they are laid out as they are, without [prepare]'s changes. */
    val partwise: Boolean = root.tagName == "score-partwise"

    /** The room the file asks between the staves of a line, in staff spaces (its defaults' staff distance); null when it says none. */
    val staffDistance: Double? = root.child("defaults")?.child("staff-layout")?.child("staff-distance")?.text()?.toDoubleOrNull()?.let { it / 10 }

    val parts: List<Part> = run {
        val hidden = root.children("part").filter { it.allStavesHidden() }.map { it.getAttribute("id") }.toSet()
        root.child("part-list")?.children("score-part").orEmpty().map {
            val id = it.getAttribute("id")
            val instrument = it.child("midi-instrument")
            Part(
                id = id,
                name = it.child("part-name")?.text().orEmpty(),
                visibleInFile = id !in hidden,
                program = instrument?.child("midi-program")?.text()?.toIntOrNull(),
                drums = instrument?.child("midi-channel")?.text() == "10"
            )
        }
    }

    /**
     * The number of staves of each part, in the order of the parts in the file: Verovio numbers
     * the staves in this order, and puts staff n on MIDI track n.
     */
    internal val staffCounts: List<Pair<String, Int>> = root.children("part").map { it.getAttribute("id") to it.staves() }

    val info: ScoreInfo = readInfo()

    /**
     * The tempos as written, by measure (0 the first), each where it is in its measure: what the
     * playback band shows. A metronome mark as written, its beat drawn when every tablet has its
     * sign (a quarter, an eighth, dotted or not), else given in quarters; a sound alone in quarters.
     * Every part's, one per place.
     */
    val tempos: Map<Int, List<WrittenTempo>> by lazy { readTempos() }

    private fun readTempos(): Map<Int, List<WrittenTempo>> =
        root.children("part").flatMap(::tempoMarks).mapNotNull { mark -> writtenTempo(mark.element, mark.quarters)?.let { mark.measure to it } }
            .distinctBy { (measure, tempo) -> measure to tempo.at }
            .groupBy({ it.first }, { it.second })
            .mapValues { (_, tempos) -> tempos.sortedBy { it.at } }
            .toSortedMap()

    private fun writtenTempo(e: Element, at: Double): WrittenTempo? {
        val sound = (if (e.tagName == "sound") e else e.child("sound"))?.getAttribute("tempo")?.toDoubleOrNull()?.takeIf { it > 0 }
        val metronome = e.getElementsByTagName("metronome").item(0) as? Element
        val units = metronome?.children("beat-unit").orEmpty()
        val perMinute = metronome?.child("per-minute")?.text()?.let { NUMBER.find(it)?.value?.toDoubleOrNull() }?.takeIf { it > 0 }
        val length = units.singleOrNull()?.text()?.trim()?.let { BEAT_UNITS[it] }
        if (perMinute == null || length == null) return sound?.let { WrittenTempo(at, it, 1.0, "♩") }
        val dots = metronome.children("beat-unit-dot").size
        val beat = length * (2 - Math.pow(0.5, dots.toDouble()))
        val drawn = DRAWN_UNITS[length]?.takeIf { dots <= 2 }
        return if (drawn != null) WrittenTempo(at, perMinute, beat, drawn + ".".repeat(dots)) else WrittenTempo(at, perMinute * beat, 1.0, "♩")
    }

    /**
     * The notes and rests held by a fermata, by measure (0 up, as the parts have them): where each
     * starts in its measure and where it ends, in quarter notes. Every part's: one fermata holds
     * the whole music.
     */
    val fermatas: Map<Int, List<Hold>> by lazy { readFermatas() }

    private fun readFermatas(): Map<Int, List<Hold>> {
        val out = sortedMapOf<Int, MutableList<Hold>>()
        for (part in root.children("part")) {
            var divisions = 1
            part.children("measure").forEachIndexed { index, measure ->
                var time = 0
                var onset = 0
                for (e in measure.children()) {
                    val duration = e.child("duration")?.text()?.toIntOrNull() ?: 0
                    when (e.tagName) {
                        "attributes" -> e.child("divisions")?.text()?.toIntOrNull()?.takeIf { it > 0 }?.let { divisions = it }
                        "backup" -> time -= duration
                        "forward" -> time += duration
                        "note" -> {
                            // a grace note takes no time: nothing to hold
                            if (e.child("grace") != null) continue
                            if (e.child("chord") == null) {
                                onset = time
                                time += duration
                            }
                            val held = e.child("notations")?.child("fermata") != null
                            if (held && duration > 0) {
                                out.getOrPut(index) { mutableListOf() } +=
                                    Hold(onset.toDouble() / divisions, (onset + duration).toDouble() / divisions)
                            }
                        }
                    }
                }
            }
        }
        return out
    }

    /**
     * The music slowed down by "rall.", "rit." (and their kin), by measure (0 up, as the parts have
     * them): from the words to the end of the measure after theirs, or to a new tempo or "a tempo"
     * before, little by little, a step a quarter note ([Hold.stretch]), to two thirds of the tempo.
     * A slowing down leading to a fermata ends with it: the music after it is in time again (a
     * "rit." over a fermata, then the drum's lead-in to the next verse, J'ai encore rêvé d'elle,
     * measure 41).
     */
    val slowings: Map<Int, List<Hold>> by lazy { readSlowings() }

    private fun readSlowings(): Map<Int, List<Hold>> {
        // where each measure starts and how long it is, in quarter notes (the first part's), and
        // where the words slowing down and those back in time are
        val starts = mutableListOf<Double>()
        val ends = mutableListOf<Double>()
        val slow = sortedSetOf<Double>()
        val back = sortedSetOf<Double>()
        // where the notes held by a fermata end
        val held = sortedSetOf<Double>()
        root.children("part").forEachIndexed { p, part ->
            var divisions = 1
            var at = 0.0
            part.children("measure").forEach { measure ->
                if (p == 0) starts += at
                var time = 0
                var onset = 0
                var length = 0
                for (e in measure.children()) {
                    val duration = e.child("duration")?.text()?.toIntOrNull() ?: 0
                    when (e.tagName) {
                        "attributes" -> e.child("divisions")?.text()?.toIntOrNull()?.takeIf { it > 0 }?.let { divisions = it }
                        "backup" -> time -= duration
                        "forward" -> time += duration
                        "note" -> if (e.child("grace") == null) {
                            if (e.child("chord") == null) {
                                onset = time
                                time += duration
                            }
                            if (e.child("notations")?.child("fermata") != null && duration > 0) held += at + (onset + duration).toDouble() / divisions
                        }
                        "direction" -> {
                            val q = at + time.toDouble() / divisions
                            val words = e.children("direction-type").flatMap { it.children("words") }.joinToString(" ") { it.text().trim() }
                            when {
                                SLOWING.containsMatchIn(words) -> slow += q
                                BACK_IN_TIME.containsMatchIn(words) || e.child("sound")?.hasAttribute("tempo") == true -> back += q
                            }
                        }
                    }
                    length = maxOf(length, time)
                }
                at += length.toDouble() / divisions
                if (p == 0) ends += at
            }
        }
        if (starts.isEmpty()) return emptyMap()
        val out = sortedMapOf<Int, MutableList<Hold>>()
        for (from in slow) {
            val m = starts.indexOfLast { it <= from + 1e-9 }.takeIf { it >= 0 } ?: continue
            // to the end of the measure after its own (its own, the last), or to the music back in
            // time, or to the end of the fermata it leads to
            val to = minOf(
                ends.getOrElse(m + 1) { ends[m] },
                back.firstOrNull { it > from + 1e-9 } ?: Double.MAX_VALUE,
                held.firstOrNull { it > from + 1e-9 } ?: Double.MAX_VALUE,
            )
            if (to <= from) continue
            val n = kotlin.math.ceil(to - from - 1e-9).toInt().coerceAtLeast(1)
            val step = (to - from) / n
            for (k in 0 until n) {
                val a = from + k * step
                val b = from + (k + 1) * step
                val i = starts.indexOfLast { it <= a + 1e-9 }
                out.getOrPut(i) { mutableListOf() } += Hold(a - starts[i], b - starts[i], 1.0 + SLOWED * (k + 1) / n)
            }
        }
        return out
    }

    /** True when most lyrics of the file ask to be drawn above the staff. */
    private val lyricsAboveInFile: Boolean = doc.getElementsByTagName("lyric").let { lyrics ->
        val places = (0 until lyrics.length).map { (lyrics.item(it) as Element).getAttribute("placement") }
        places.count { it == "above" } > places.size / 2
    }

    /** Whether lyrics end up above the staff with [placement]. */
    fun lyricsAbove(placement: LyricsPlacement): Boolean = when (placement) {
        LyricsPlacement.FILE -> lyricsAboveInFile
        LyricsPlacement.ABOVE -> true
        LyricsPlacement.BELOW, LyricsPlacement.BOTTOM -> false
    }

    /**
     * Size of each first-page credit (title, composer...), in percent of the file's default word
     * font, in the order Verovio turns them into page-header lines. Null where the file gives none.
     */
    val creditSizes: List<Int?> = run {
        val wordSize = root.child("defaults")?.child("word-font")?.getAttribute("font-size")?.toFloatOrNull()
            ?.takeIf { it > 0 } ?: 10f
        root.children("credit").filter { it.getAttribute("page").ifEmpty { "1" } == "1" }
            .flatMap { it.children("credit-words") }
            .map { words -> words.getAttribute("font-size").toFloatOrNull()?.let { Math.round(it / wordSize * 100) } }
    }

    /**
     * The score changed as [filter] asks, as MusicXML text for Verovio. [played]: the copy the
     * music is made from, never drawn, with its articulations written as they sound
     * ([strikeAccents], [detachStaccatos]).
     */
    fun prepare(filter: ScoreFilter = ScoreFilter(), played: Boolean = false): String {
        // Android's DOM cannot clone a Document, and parsing it again takes more than a second
        // on slow tablets: change the DOM in place, serialize, then undo every change in reverse.
        val undo = mutableListOf<() -> Unit>()
        try {
            if (partwise) {
                // the lyrics of the voices left out move first, while their parts are still there
                if (filter.hiddenLyrics) keepHiddenLyrics(filter.parts, lyricsAbove(filter.lyrics), undo)
                keepParts(filter.parts, undo)
                if (filter.lyrics == LyricsPlacement.BOTTOM) {
                    lyricsUnderScore(undo)
                    lyricsUnderSystem(undo)
                }
                setPrograms(filter.programs, undo)
                if (played) {
                    strikeAccents(undo)
                    detachStaccatos(undo)
                }
            }
            return serialize()
        } finally {
            undo.asReversed().forEach { it() }
        }
    }

    /**
     * Verovio's MIDI plays every note at one velocity, whatever its articulations. Here a note
     * (or chord) with an accent is struck [ACCENT] times as loud as written: its `dynamics`, or
     * Verovio's default (100) when it has none.
     */
    private fun strikeAccents(undo: MutableList<() -> Unit>) {
        for (measure in root.children("part").flatMap { it.children("measure") }) {
            var accented = false
            for (note in measure.children("note")) {
                // a chord's accent is written on its first note: its other notes, marked <chord/>, have it too
                if (note.child("chord") == null) accented = note.isAccented()
                if (!accented) continue
                val written = note.getAttribute("dynamics")
                val loudness = written.toDoubleOrNull() ?: DEFAULT_DYNAMICS
                if (loudness <= 0.0) continue
                note.setAttribute("dynamics", Math.round(loudness * ACCENT).toString())
                undo += { if (written.isEmpty()) note.removeAttribute("dynamics") else note.setAttribute("dynamics", written) }
            }
        }
    }

    private fun Element.isAccented(): Boolean =
        child("notations")?.children("articulations").orEmpty()
            .any { a -> a.child("accent") != null || a.child("strong-accent") != null }

    /**
     * Verovio's MIDI plays a staccato note for all its value. Here a note (or chord) with a
     * staccato or staccatissimo sounds a quarter of its value (half when its duration cannot be
     * split in four); the rest of it is silence in its voice, written as invisible rests: a
     * `<forward>` at the end of a measure is dropped by Verovio, which then plays the measure
     * short. Left as written: a grace note, a note whose tie goes on, a tuplet's note, a value
     * with no shorter type or an odd duration.
     */
    private fun detachStaccatos(undo: MutableList<() -> Unit>) {
        for (measure in root.children("part").flatMap { it.children("measure") }) {
            val elements = measure.children()
            var i = 0
            while (i < elements.size) {
                val first = elements[i]
                // the chord: this note and the notes marked <chord/> after it
                var last = i
                while (last + 1 < elements.size && elements[last + 1].tagName == "note" && elements[last + 1].child("chord") != null) last++
                val chord = elements.subList(i, last + 1)
                i = last + 1
                if (first.tagName != "note" || first.child("chord") != null) continue
                if (chord.none { it.isDetached() }) continue
                if (chord.any { n ->
                        n.child("grace") != null || n.child("time-modification") != null ||
                            n.children("tie").any { it.getAttribute("type") == "start" }
                    }) continue
                val duration = first.child("duration")?.text()?.toIntOrNull() ?: continue
                val type = first.child("type")?.text() ?: continue
                val half = SHORTER[type] ?: continue
                val quarter = SHORTER[half]
                if (duration <= 0 || duration % 2 != 0) continue
                // sounding, then silent: a quarter, then a half and a quarter; or two halves
                val (sound, silences) = if (quarter != null && duration % 4 == 0) {
                    (duration / 4 to quarter) to listOf(duration / 2 to half, duration / 4 to quarter)
                } else {
                    (duration / 2 to half) to listOf(duration / 2 to half)
                }
                for (note in chord) {
                    note.child("duration")?.let { setText(it, sound.first.toString(), undo) }
                    note.child("type")?.let { setText(it, sound.second, undo) }
                }
                val after = chord.last().nextSibling
                for ((length, value) in silences) {
                    val rest = silentRest(first, length, value)
                    measure.insertBefore(rest, after)
                    undo += { measure.removeChild(rest) }
                }
            }
        }
    }

    /** An invisible rest of [duration] and [type], in [note]'s voice and staff, with its dots. */
    private fun silentRest(note: Element, duration: Int, type: String): Element {
        val rest = doc.createElement("note")
        rest.setAttribute("print-object", "no")
        rest.appendChild(doc.createElement("rest"))
        rest.appendChild(doc.createElement("duration").apply { textContent = duration.toString() })
        note.child("voice")?.let { rest.appendChild(it.cloneNode(true)) }
        rest.appendChild(doc.createElement("type").apply { textContent = type })
        note.children("dot").forEach { rest.appendChild(it.cloneNode(true)) }
        note.child("staff")?.let { rest.appendChild(it.cloneNode(true)) }
        return rest
    }

    private fun Element.isDetached(): Boolean =
        child("notations")?.children("articulations").orEmpty()
            .any { a -> a.child("staccato") != null || a.child("staccatissimo") != null }

    private fun serialize(): String {
        val out = StringWriter()
        TransformerFactory.newInstance().newTransformer().apply {
            setOutputProperty(OutputKeys.ENCODING, "UTF-8")
        }.transform(DOMSource(doc), StreamResult(out))
        return out.toString()
    }

    private fun keepParts(keep: Set<String>, undo: MutableList<() -> Unit>) {
        val all = root.children("part")
        if (keep.isEmpty() || all.all { it.getAttribute("id") in keep }) return
        val kept = all.filter { it.getAttribute("id") in keep }
        val removed = all.filter { it.getAttribute("id") !in keep }
        // Some exporters write tempo marks in the first part only, often the hidden voice.
        kept.firstOrNull()?.let { if (kept.none(::hasTempo)) copyTempo(removed, it, undo) }
        root.child("part-list")?.let { list ->
            detach(list, undo) {
                // Brackets and braces would point at removed parts.
                it.tagName == "part-group" || (it.tagName == "score-part" && it.getAttribute("id") !in keep)
            }
        }
        detach(root, undo) { it.tagName == "part" && it.getAttribute("id") !in keep }
    }

    /**
     * The lyrics of the one-staff parts (voices) left out of [keep] stay: an invisible copy of each
     * voice, with its lyrics, joins the next part kept (the previous one at the end of the score).
     * The accompanist reads the words without the tune. They go on its top staff when they are
     * drawn [above], on its lowest staff otherwise: on the outside of the part, never between two
     * staves, where the notes run into the words.
     */
    private fun keepHiddenLyrics(keep: Set<String>, above: Boolean, undo: MutableList<() -> Unit>) {
        val all = root.children("part")
        if (keep.isEmpty() || all.all { it.getAttribute("id") in keep }) return
        all.forEachIndexed { i, part ->
            if (part.getAttribute("id") in keep || !part.oneStaff() || !part.hasLyrics()) return@forEachIndexed
            val into = all.drop(i + 1).firstOrNull { it.getAttribute("id") in keep }
                ?: all.take(i).lastOrNull { it.getAttribute("id") in keep }
                ?: return@forEachIndexed
            carryLyrics(part, into, staff = if (above) 1 else into.staves(), undo)
        }
    }

    /**
     * The lyrics of the one-staff parts (voices) go under the whole score: an invisible copy of each
     * voice, with its lyrics, joins the lowest staff of the last part, and the voice keeps its
     * notes without lyrics. With a choir, each voice brings its own verse numbers, so the lines of
     * lyrics stack instead of drawing over each other.
     */
    private fun lyricsUnderScore(undo: MutableList<() -> Unit>) {
        val parts = root.children("part")
        val last = parts.lastOrNull() ?: return
        for (part in parts) {
            if (part === last || !part.oneStaff() || !part.hasLyrics()) continue
            if (!carryLyrics(part, last, staff = last.staves(), undo)) continue
            part.children("measure").flatMap { it.children("note") }.forEach { note ->
                detach(note, undo) { it.tagName == "lyric" }
            }
        }
    }

    /**
     * Copies the notes of the one-staff part [from], invisible and with their lyrics, into [staff]
     * of [into], as a voice of its own. This is how notation tools keep the lyrics of a hidden vocal
     * line, and Verovio draws them under that staff. Returns false, changing nothing, when the
     * parts do not line up (another number of measures, durations that do not convert).
     */
    private fun carryLyrics(from: Element, into: Element, staff: Int, undo: MutableList<() -> Unit>): Boolean {
        val fromMeasures = from.children("measure")
        val intoMeasures = into.children("measure")
        if (fromMeasures.size != intoMeasures.size) return false
        val voice = (into.getElementsByTagName("voice").texts().mapNotNull { it.toIntOrNull() }.maxOrNull() ?: 0)
            .plus(1).coerceAtLeast(FIRST_LYRICS_VOICE).toString()
        // the verses already on [into] stay first; this voice's come after them
        val verses = into.getElementsByTagName("lyric").elements()
            .maxOfOrNull { it.getAttribute("number").toIntOrNull() ?: 1 } ?: 0
        var fromDivisions = 1
        var intoDivisions = 1
        // everything is worked out first, so a part that does not line up changes nothing
        val plan = mutableListOf<Pair<Element, List<Element>>>()
        for ((fm, im) in fromMeasures.zip(intoMeasures)) {
            fromDivisions = fm.divisions() ?: fromDivisions
            intoDivisions = im.divisions() ?: intoDivisions
            fun convert(e: Element): Int? {
                val d = e.child("duration")?.text()?.toIntOrNull() ?: return 0
                return if (d * intoDivisions % fromDivisions == 0) d * intoDivisions / fromDivisions else null
            }
            val copies = mutableListOf<Element>()
            var length = 0
            for (e in fm.children()) {
                if (e.tagName !in setOf("note", "forward", "backup") || e.child("grace") != null) continue
                val d = convert(e) ?: return false
                when (e.tagName) {
                    "note" -> if (e.child("chord") == null) length += d
                    "forward" -> length += d
                    "backup" -> length -= d
                }
                copies += hiddenCopy(e, d, voice, staff, verses)
            }
            if (copies.none { it.tagName == "note" }) continue
            // back to the start of the measure, from the end of what [into] holds
            val back = doc.createElement("backup").apply {
                appendChild(doc.createElement("duration").apply { textContent = length.toString() })
            }
            plan += im to listOf(back) + copies
        }
        for ((measure, nodes) in plan) {
            // before a closing barline, which MusicXML wants last
            val end = measure.children().lastOrNull()?.takeIf { it.tagName == "barline" }
            nodes.forEach { node ->
                measure.insertBefore(node, end)
                undo += { measure.removeChild(node) }
            }
        }
        return plan.isNotEmpty()
    }

    // [e] (a note, forward or backup) for a voice of lyrics: invisible, without marks or id, its
    // duration in the divisions of the part it joins, its verses after the [verses] already there
    private fun hiddenCopy(e: Element, duration: Int, voice: String, staff: Int, verses: Int): Element =
        (e.cloneNode(true) as Element).apply {
            removeAttribute("id")
            child("duration")?.textContent = duration.toString()
            if (tagName == "backup") return@apply
            children().filter { it.tagName in LYRICS_VOICE_DROPS }.forEach { removeChild(it) }
            appendChild(doc.createElement("voice").apply { textContent = voice })
            appendChild(doc.createElement("staff").apply { textContent = staff.toString() })
            if (tagName != "note") return@apply
            setAttribute("print-object", "no")
            children("lyric").forEach { lyric ->
                lyric.removeAttribute("id")
                lyric.setAttribute("number", ((lyric.getAttribute("number").toIntOrNull() ?: 1) + verses).toString())
            }
        }

    private fun Element.staves(): Int =
        child("measure")?.children("attributes").orEmpty()
            .firstNotNullOfOrNull { it.child("staves")?.text()?.toIntOrNull() } ?: 1

    private fun Element.oneStaff(): Boolean = staves() == 1

    private fun Element.hasLyrics(): Boolean = getElementsByTagName("lyric").length > 0

    private fun Element.divisions(): Int? =
        children("attributes").firstNotNullOfOrNull { it.child("divisions")?.text()?.toIntOrNull() }

    // Detach in document order so that, restored in reverse, each node's next sibling is back.
    private fun detach(parent: Element, undo: MutableList<() -> Unit>, drop: (Element) -> Boolean) {
        parent.children().filter(drop).forEach { child ->
            val next = child.nextSibling
            parent.removeChild(child)
            undo += { parent.insertBefore(child, next) }
        }
    }

    private fun setText(element: Element, text: String, undo: MutableList<() -> Unit>) {
        val old = element.textContent
        element.textContent = text
        undo += { element.textContent = old }
    }

    /**
     * Moves the hidden voices that carry lyrics to the lowest staff of their part. Their notes
     * are invisible, so only the lyrics move; the visible notes stay where they are.
     *
     * Above or below the staff is set later, in the MEI ([MeiFixes]): Verovio's MusicXML import
     * ignores `<lyric placement>`.
     */
    private fun lyricsUnderSystem(undo: MutableList<() -> Unit>) {
        for (part in root.children("part")) {
            val staves = part.child("measure")?.children("attributes").orEmpty()
                .firstNotNullOfOrNull { it.child("staves")?.text()?.toIntOrNull() } ?: 1
            if (staves < 2) continue
            val hiddenNotes = part.children("measure").flatMap { it.children("note") }
                .filter { it.getAttribute("print-object") == "no" }
            val voices = hiddenNotes.filter { it.child("lyric") != null }.mapNotNull { it.child("voice")?.text() }.toSet()
            hiddenNotes.filter { it.child("voice")?.text() in voices }.forEach { note ->
                note.child("staff")?.let { setText(it, staves.toString(), undo) }
            }
        }
    }

    private fun setPrograms(programs: Map<String, Int>, undo: MutableList<() -> Unit>) {
        if (programs.isEmpty()) return
        root.child("part-list")?.children("score-part").orEmpty().forEach { scorePart ->
            val program = programs[scorePart.getAttribute("id")]?.coerceIn(1, 128) ?: return@forEach
            scorePart.children("midi-instrument").forEach { instrument ->
                instrument.child("midi-program")?.let { setText(it, program.toString(), undo) }
            }
        }
    }

    private fun isTempo(e: Element): Boolean = when (e.tagName) {
        "sound" -> e.hasAttribute("tempo")
        "direction" -> e.child("sound")?.hasAttribute("tempo") == true || e.getElementsByTagName("metronome").length > 0
        else -> false
    }

    private fun hasTempo(part: Element) = part.children("measure").any { m -> m.children().any(::isTempo) }

    /**
     * Copies the tempo marks of [from] into [to], at the same measure and beat, so the tempo and
     * its mark survive hiding the part that holds them.
     */
    private fun copyTempo(from: List<Element>, to: Element, undo: MutableList<() -> Unit>) {
        val marks = from.flatMap(::tempoMarks).distinctBy { it.measure to it.quarters }
        if (marks.isEmpty()) return
        var divisions = 1
        to.children("measure").forEachIndexed { index, measure ->
            measure.children("attributes").forEach { a ->
                a.child("divisions")?.text()?.toIntOrNull()?.let { divisions = it }
            }
            for (mark in marks.filter { it.measure == index }) {
                val copy = mark.element.cloneNode(true) as Element
                if (copy.tagName == "direction") {
                    copy.children().filter { it.tagName in setOf("staff", "voice", "offset") }.forEach { copy.removeChild(it) }
                    val offset = Math.round(mark.quarters * divisions).toInt()
                    if (offset > 0) {
                        val element = doc.createElement("offset").apply { textContent = offset.toString() }
                        // Schema order: direction-type+, offset?, ..., voice?, staff?, sound?
                        copy.insertBefore(element, copy.children().firstOrNull { it.tagName != "direction-type" })
                    }
                }
                // At the start of the measure, after its attributes and print settings.
                measure.insertBefore(copy, measure.children().firstOrNull { it.tagName !in setOf("attributes", "print") })
                undo += { measure.removeChild(copy) }
            }
        }
    }

    private class TempoMark(val measure: Int, val quarters: Double, val element: Element)

    private fun tempoMarks(part: Element): List<TempoMark> {
        val out = mutableListOf<TempoMark>()
        var divisions = 1
        part.children("measure").forEachIndexed { index, measure ->
            var time = 0
            for (e in measure.children()) {
                val duration = e.child("duration")?.text()?.toIntOrNull() ?: 0
                when (e.tagName) {
                    "attributes" -> e.child("divisions")?.text()?.toIntOrNull()?.let { divisions = it }
                    "note" -> if (e.child("chord") == null) time += duration
                    "backup" -> time -= duration
                    "forward" -> time += duration
                    else -> if (isTempo(e)) out += TempoMark(index, time.toDouble() / divisions, e)
                }
            }
        }
        return out
    }

    private fun readInfo(): ScoreInfo {
        val credits = root.children("credit").groupBy(
            { it.child("credit-type")?.text() },
            { c -> c.children("credit-words").joinToString(" ") { it.text() }.trim() }
        )
        fun credit(type: String) = credits[type]?.firstOrNull { it.isNotEmpty() }
        fun creator(vararg types: String) = root.child("identification")?.children("creator").orEmpty()
            .firstOrNull { it.getAttribute("type") in types }?.text()?.takeIf { it.isNotEmpty() }

        val title = credit("title")
            ?: root.child("work")?.child("work-title")?.text()?.takeIf { it.isNotEmpty() }
            ?: root.child("movement-title")?.text()?.takeIf { it.isNotEmpty() }
        val firstPart = root.child("part")
        val attributes = firstPart?.children("measure")?.firstOrNull()?.children("attributes").orEmpty()
        val key = attributes.firstNotNullOfOrNull { it.child("key") }?.let { k ->
            k.child("fifths")?.text()?.toIntOrNull()?.let { KeySignature(it, k.child("mode")?.text()) }
        }
        val time = attributes.firstNotNullOfOrNull { it.child("time") }?.let { t ->
            val beats = t.child("beats")?.text()
            val type = t.child("beat-type")?.text()
            if (beats != null && type != null) "$beats/$type" else null
        }
        return ScoreInfo(
            title = title,
            subtitle = credit("subtitle"),
            composer = credit("composer") ?: creator("composer"),
            lyricist = credit("lyricist") ?: creator("lyricist", "poet"),
            arranger = credit("arranger") ?: creator("arranger"),
            key = key,
            time = time,
            tempo = firstTempo(),
            measures = firstPart?.children("measure")?.size ?: 0
        )
    }

    // A <sound tempo> is the played tempo; a metronome mark in quarter notes is the next best.
    private fun firstTempo(): Double? {
        val sounds = doc.getElementsByTagName("sound")
        (0 until sounds.length).map { sounds.item(it) as Element }
            .firstNotNullOfOrNull { it.getAttribute("tempo").toDoubleOrNull()?.takeIf { t -> t > 0 } }
            ?.let { return it }
        val metronomes = doc.getElementsByTagName("metronome")
        return (0 until metronomes.length).map { metronomes.item(it) as Element }.firstNotNullOfOrNull { m ->
            val perMinute = m.child("per-minute")?.text()?.toDoubleOrNull() ?: return@firstNotNullOfOrNull null
            val unit = m.child("beat-unit")?.text() ?: return@firstNotNullOfOrNull null
            val dotted = m.child("beat-unit-dot") != null
            BEAT_UNITS[unit]?.let { perMinute * it * (if (dotted) 1.5 else 1.0) }
        }
    }

    companion object {
        /** The number of a metronome mark's beats a minute ("c. 60" is 60). */
        private val NUMBER = Regex("""[0-9]+(\.[0-9]+)?""")

        /** The beats drawn as they are written: the signs every tablet's fonts have (Android 7 included). */
        private val DRAWN_UNITS = mapOf(1.0 to "♩", 0.5 to "♪")

        // the words that slow the music down, and those that bring it back in time
        private val SLOWING = Regex("""\b(rall|rit|ritard|ritardando|rallentando|ralent|allarg)""", RegexOption.IGNORE_CASE)
        private val BACK_IN_TIME = Regex("""\b(a tempo|tempo i|tempo primo)\b""", RegexOption.IGNORE_CASE)

        // a slowing down's last step lasts half as long again: the tempo down to two thirds
        private const val SLOWED = 0.5

        // an accent played: the note struck this many times as loud (Verovio's velocity 90 for 100, 117)
        private const val ACCENT = 1.3

        // a note's loudness when the file gives none: Verovio's velocity 90
        private const val DEFAULT_DYNAMICS = 100.0

        // a note value and the one half as long, for a staccato played (its dots stay)
        private val SHORTER = mapOf(
            "breve" to "whole", "whole" to "half", "half" to "quarter", "quarter" to "eighth",
            "eighth" to "16th", "16th" to "32nd", "32nd" to "64th", "64th" to "128th",
        )

        // Length of each beat unit in quarter notes.
        private val BEAT_UNITS = mapOf(
            "whole" to 4.0, "half" to 2.0, "quarter" to 1.0, "eighth" to 0.5, "16th" to 0.25
        )

        /**
         * Parses plain MusicXML or compressed .mxl. Never touches the network: the DOCTYPE that
         * MusicXML files carry points to a DTD online, which is not loaded.
         */
        fun parse(bytes: ByteArray): MusicXmlScore {
            val factory = DocumentBuilderFactory.newInstance().apply {
                isValidating = false
                isNamespaceAware = false
                isExpandEntityReferences = false
                runCatching { setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true) }
            }
            val builder = factory.newDocumentBuilder().apply {
                setEntityResolver { _, _ -> InputSource(StringReader("")) }
            }
            val doc = builder.parse(ByteArrayInputStream(MusicXmlFiles.scoreBytes(bytes)))
            require(doc.documentElement.tagName.startsWith("score-")) { "not a MusicXML score" }
            hideInvisibleNotes(doc)
            rankMeasures(doc)
            nameNotes(doc)
            giveChannels(doc)
            return MusicXmlScore(doc)
        }

        /**
         * Gives every part that names no MIDI channel one of its own, the first free one (never the
         * drums' 10, and again from 1 past 16). Verovio plays such parts on the first channel, all
         * together, and the player gives a channel one instrument: a flute chosen for the voice
         * played every part (the music read from a PDF names none).
         */
        private fun giveChannels(doc: Document) {
            val scoreParts = doc.documentElement.child("part-list")?.children("score-part").orEmpty()
            val used = scoreParts.flatMap { p ->
                p.children("midi-instrument").mapNotNull { it.child("midi-channel")?.textContent?.trim()?.toIntOrNull() }
            }.toMutableSet()
            val melodic = (1..MIDI_CHANNELS).filter { it != DRUM_CHANNEL }
            val free = melodic.filter { it !in used }.toMutableList()
            var shared = 0
            for (part in scoreParts) {
                if (part.children("midi-instrument").any { it.child("midi-channel") != null }) continue
                // more parts than channels: they share them again from the first
                val channel = free.removeFirstOrNull() ?: melodic[shared++ % melodic.size]
                val instrument = part.children("midi-instrument").firstOrNull()
                    ?: doc.createElement("midi-instrument").also {
                        it.setAttribute("id", part.getAttribute("id") + "-I1")
                        part.appendChild(it)
                    }
                // midi-channel comes first in a midi-instrument
                instrument.insertBefore(doc.createElement("midi-channel").apply { textContent = channel.toString() }, instrument.firstChild)
            }
        }

        private const val MIDI_CHANNELS = 16
        private const val DRUM_CHANNEL = 10

        /**
         * Gives every note without an id one from its place (part, measure, note, 1 up): the music
         * is played from a copy of the score in the order it is played ([Unfold]), shown from the
         * score itself, and the cursor finds the notes played on the pages drawn by their ids.
         */
        private fun nameNotes(doc: Document) {
            doc.documentElement.children("part").forEachIndexed { p, part ->
                part.children("measure").forEachIndexed { m, measure ->
                    measure.children("note").forEachIndexed { k, note ->
                        if (!note.hasAttribute("id")) note.setAttribute("id", "fosscore-n${p + 1}-${m + 1}-${k + 1}")
                    }
                }
            }
        }

        /**
         * Gives every measure its place in its part as id ([PageGeometry.measureId]), which Verovio
         * keeps on the measure it draws: the key of a measure, as its `number` is free text ("12a",
         * "X1") and may repeat. The same place in every part is the same measure. The number shown
         * does not change.
         */
        private fun rankMeasures(doc: Document) {
            doc.documentElement.children("part").forEach { part ->
                part.children("measure").forEachIndexed { i, measure ->
                    measure.setAttribute("id", PageGeometry.measureId(i + 1))
                }
            }
        }

        /**
         * A notation tool hides a note either with `print-object="no"` or, for a vocal line kept only for
         * its lyrics, with no notehead and no stem. Verovio still draws the beams, ledger lines,
         * ties, slurs and accidentals of such notes: mark them invisible and drop what hangs on
         * them. The lyrics stay.
         */
        private fun hideInvisibleNotes(doc: Document) {
            val notes = doc.getElementsByTagName("note")
            for (i in 0 until notes.length) {
                val note = notes.item(i) as Element
                val headless = note.child("notehead")?.text() == "none" && note.child("stem")?.text() == "none"
                if (!headless && note.getAttribute("print-object") != "no") continue
                note.setAttribute("print-object", "no")
                note.children().filter { it.tagName in HIDDEN_NOTE_MARKS }.forEach { note.removeChild(it) }
                note.children("notations").forEach { notations ->
                    notations.children().filter { it.tagName in HIDDEN_NOTE_MARKS }.forEach { notations.removeChild(it) }
                }
            }
        }

        private val HIDDEN_NOTE_MARKS = setOf("beam", "tie", "tied", "slur", "accidental")

        // a voice carrying lyrics into another part: what its notes lose, and its first number
        // (some tools number the voices of a two-staff part 1 to 8)
        private val LYRICS_VOICE_DROPS = setOf("beam", "tie", "notations", "accidental", "stem", "notehead", "voice", "staff")
        private const val FIRST_LYRICS_VOICE = 9

        private fun NodeList.elements(): List<Element> = (0 until length).map { item(it) as Element }

        private fun NodeList.texts(): List<String> = elements().map { it.textContent.trim() }

        /** True when the first measure marks every staff of this part invisible. */
        private fun Element.allStavesHidden(): Boolean {
            val attributes = child("measure")?.children("attributes").orEmpty()
            val staves = attributes.firstNotNullOfOrNull { it.child("staves")?.text()?.toIntOrNull() } ?: 1
            val hidden = attributes.flatMap { it.children("staff-details") }
                .filter { it.getAttribute("print-object") == "no" }
                .map { it.getAttribute("number").toIntOrNull() }
            return null in hidden || (1..staves).all { it in hidden }
        }

        private fun Element.children(tag: String? = null): List<Element> {
            val out = mutableListOf<Element>()
            var n = firstChild
            while (n != null) {
                if (n is Element && (tag == null || n.tagName == tag)) out += n
                n = n.nextSibling
            }
            return out
        }

        private fun Element.child(tag: String): Element? {
            var n = firstChild
            while (n != null) {
                if (n is Element && n.tagName == tag) return n
                n = n.nextSibling
            }
            return null
        }

        private fun Element.text(): String = textContent.trim()
    }
}
