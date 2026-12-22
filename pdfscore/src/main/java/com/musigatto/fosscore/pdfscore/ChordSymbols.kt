package com.musigatto.fosscore.pdfscore

/**
 * A chord symbol written over the music ("Gb/Ab", "Bbm", "D"): its root ([step], [alter] in
 * semitones), what follows it as written ([written]: "m7", "sus") and the [kind] that says, and
 * the bass after a slash, if any.
 */
data class ChordSymbol(
    val step: Char,
    val alter: Int,
    val written: String,
    val kind: Kind,
    val bassStep: Char? = null,
    val bassAlter: Int = 0,
) {
    /** MusicXML's kinds of chord. */
    enum class Kind(val musicXml: String) {
        MAJOR("major"),
        MINOR("minor"),
        AUGMENTED("augmented"),
        DIMINISHED("diminished"),
        DOMINANT("dominant"),
        MAJOR_SEVENTH("major-seventh"),
        MINOR_SEVENTH("minor-seventh"),
        DIMINISHED_SEVENTH("diminished-seventh"),
        AUGMENTED_SEVENTH("augmented-seventh"),
        HALF_DIMINISHED("half-diminished"),
        MAJOR_SIXTH("major-sixth"),
        MINOR_SIXTH("minor-sixth"),
        DOMINANT_NINTH("dominant-ninth"),
        SUSPENDED_SECOND("suspended-second"),
        SUSPENDED_FOURTH("suspended-fourth"),
        OTHER("other"),
    }
}

/**
 * Reads chord symbols, and tells a row of them from a line of lyrics:
 * - a root (A to G) and its sharp or flat, what follows it (m, 7, maj7, sus, dim...), a bass after
 *   a slash;
 * - what a text reader (OCR) makes of their small signs is put back: a sharp read "*", a flat read
 *   "’" between the root and the rest;
 * - a row is of chords when half its words or more are (a lone capital "D" among them), a
 *   measure's number before it set aside.
 */
object ChordSymbols {
    /** The chord [text] writes, or null for a word that is none. */
    fun parse(text: String): ChordSymbol? {
        val match = CHORD.matchEntire(mended(text.trim())) ?: return null
        val (root, accidental, rest, bass, bassAccidental) = match.destructured
        return ChordSymbol(
            root[0], alter(accidental), rest, kind(rest) ?: return null,
            bass.firstOrNull(), alter(bassAccidental),
        )
    }

    /**
     * Whether [words] (a row of them, left to right) are chord symbols: half of them or more, a
     * measure's number at its start set aside; at least one chord.
     */
    fun isRow(words: List<String>): Boolean {
        val counted = words.dropWhile { word -> word.all { it.isDigit() } }.mapIndexed { i, w -> if (i == 0) withoutNumber(w) else w }
        val chords = counted.filter { isChordLike(it) }
        // a lone capital is a word as well ("A toi"): a chord only beside another chord
        val lone = chords.count { it.length == 1 }
        return chords.isNotEmpty() && 2 * chords.size >= counted.size && (lone < chords.size || lone >= 2)
    }

    /** A chord symbol, or one misread (a sign read as "?" after it: "Ebm?"). */
    private fun isChordLike(word: String): Boolean = parse(word) != null || parse(word.trimEnd(*MISREAD_TAIL)) != null

    /** A measure's number written against the first chord ("25D"): the chord alone. */
    fun withoutNumber(word: String): String = word.dropWhile { it.isDigit() }.ifEmpty { word }

    // The signs a text reader misreads, small and raised over the chord's line: a flat read "’", "P",
    // ">" or "'" right after the root; the 4 of a sus read "*", its 2 read "?", a sharp read "*" elsewhere; a 7 read "?",
    // "’" or "'" after the root's sign or the chord's kind (read twice, as a mark and as itself:
    // the mark goes); a sharp read "4" and a flat read "6"
    // between the 7 and the note they alter (Bb745 for Bb7#5, Cm765 for Cm7(b5)), and a flat read
    // ">" there with its "(" (Cm7>5)), a ")" then left alone, or within the parentheses; a 7 read
    // "1" before such an alteration (Cm1(>5)): no chord has a 1
    private fun mended(text: String): String = text.replace('♯', '#').replace('♭', 'b')
        .replace(Regex("""^([A-G])[’'](?=[^/]|$)"""), "$1b")
        .replace(Regex("""^([A-G])[P>]"""), "$1b")
        .replace("sus*", "sus4").replace("sus?", "sus2").replace('*', '#')
        .replace(Regex("""^([A-G][b#]?(?:maj|min|dim|aug|m|M)?)[?’'](?=\d)"""), "$1")
        .replace(Regex("""^([A-G][b#]?(?:maj|min|dim|aug|m|M)?)[?’']"""), "$17")
        .replace(Regex("""^([A-G][b#]?(?:maj|min|dim|aug|m|M)?)1(?=\(?[#b>’'64](?:5|9|11|13)\)?(?:$|/))"""), "$17")
        .replace(Regex("""(?<=7\(?)4(?=(?:5|9|11|13)\)?(?:$|/))"""), "#")
        .replace(Regex("""(?<=7\(?)[6>’'](?=(?:5|9|11|13)\)?(?:$|/))"""), "b")
        .let { if (it.count { c -> c == ')' } > it.count { c -> c == '(' }) it.replaceFirst(")", "") else it }

    private fun alter(accidental: String) = when (accidental) {
        "#" -> 1
        "b" -> -1
        else -> 0
    }

    private fun kind(rest: String): ChordSymbol.Kind? = KINDS[rest] ?: when {
        // what is read past a known kind ("7#5", "m7b5", "add9"): a chord all the same; its
        // alterations in parentheses or not ("m7(b5)" is "m7b5")
        Regex("""^(m|maj|min|dim|aug|sus|add|M|°|ø|\+)?\d*([#b+-]\d+|add\d+|sus\d?|\(.*\))*$""").matches(rest) -> {
            val plain = rest.replace("(", "").replace(")", "")
            KINDS[plain] ?: when {
                plain.startsWith("7#5") || plain.startsWith("7+5") -> ChordSymbol.Kind.AUGMENTED_SEVENTH
                plain.startsWith("m7b5") || plain.startsWith("ø") -> ChordSymbol.Kind.HALF_DIMINISHED
                plain.startsWith("m") && !plain.startsWith("maj") -> ChordSymbol.Kind.MINOR
                plain.startsWith("7") -> ChordSymbol.Kind.DOMINANT
                else -> ChordSymbol.Kind.OTHER
            }
        }
        else -> null
    }

    private val KINDS = mapOf(
        "" to ChordSymbol.Kind.MAJOR,
        "M" to ChordSymbol.Kind.MAJOR,
        "maj" to ChordSymbol.Kind.MAJOR,
        "m" to ChordSymbol.Kind.MINOR,
        "min" to ChordSymbol.Kind.MINOR,
        "-" to ChordSymbol.Kind.MINOR,
        "aug" to ChordSymbol.Kind.AUGMENTED,
        "+" to ChordSymbol.Kind.AUGMENTED,
        "dim" to ChordSymbol.Kind.DIMINISHED,
        "°" to ChordSymbol.Kind.DIMINISHED,
        "7" to ChordSymbol.Kind.DOMINANT,
        "maj7" to ChordSymbol.Kind.MAJOR_SEVENTH,
        "M7" to ChordSymbol.Kind.MAJOR_SEVENTH,
        "m7" to ChordSymbol.Kind.MINOR_SEVENTH,
        "dim7" to ChordSymbol.Kind.DIMINISHED_SEVENTH,
        "°7" to ChordSymbol.Kind.DIMINISHED_SEVENTH,
        "7#5" to ChordSymbol.Kind.AUGMENTED_SEVENTH,
        "m7b5" to ChordSymbol.Kind.HALF_DIMINISHED,
        "ø" to ChordSymbol.Kind.HALF_DIMINISHED,
        "6" to ChordSymbol.Kind.MAJOR_SIXTH,
        "m6" to ChordSymbol.Kind.MINOR_SIXTH,
        "9" to ChordSymbol.Kind.DOMINANT_NINTH,
        "sus2" to ChordSymbol.Kind.SUSPENDED_SECOND,
        "sus" to ChordSymbol.Kind.SUSPENDED_FOURTH,
        "sus4" to ChordSymbol.Kind.SUSPENDED_FOURTH,
        "4" to ChordSymbol.Kind.SUSPENDED_FOURTH,
    )

    private val CHORD = Regex("""([A-G])([#b]?)([^/\s]*)(?:/([A-G])([#b]?))?""")

    private val MISREAD_TAIL = charArrayOf('?', '’', '\'', ')', '.')
}
