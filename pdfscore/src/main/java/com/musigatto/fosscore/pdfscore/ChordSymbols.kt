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

    // the signs a text reader misreads: a sharp read "*"; a flat read "’" or "'" right after the root
    private fun mended(text: String): String = text.replace('*', '#').replace(Regex("""^([A-G])[’'](?=[^/]|$)"""), "$1b")
        .replace('♯', '#').replace('♭', 'b')

    private fun alter(accidental: String) = when (accidental) {
        "#" -> 1
        "b" -> -1
        else -> 0
    }

    private fun kind(rest: String): ChordSymbol.Kind? = KINDS[rest] ?: when {
        // what is read past a known kind ("7#5", "m7b5", "add9"): a chord all the same
        Regex("""^(m|maj|min|dim|aug|sus|add|M|°|ø|\+)?\d*([#b+-]\d+|add\d+|sus\d?|\(.*\))*$""").matches(rest) -> when {
            rest.startsWith("7#5") || rest.startsWith("7+5") -> ChordSymbol.Kind.AUGMENTED_SEVENTH
            rest.startsWith("m7b5") || rest.startsWith("ø") -> ChordSymbol.Kind.HALF_DIMINISHED
            rest.startsWith("m") && !rest.startsWith("maj") -> ChordSymbol.Kind.MINOR
            rest.startsWith("7") -> ChordSymbol.Kind.DOMINANT
            else -> ChordSymbol.Kind.OTHER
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
