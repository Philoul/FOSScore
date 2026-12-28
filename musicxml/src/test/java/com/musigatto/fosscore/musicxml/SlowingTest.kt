package com.musigatto.fosscore.musicxml

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * "Rall." and "rit." slow the music down (J'ai encore rêvé d'elle, measure 73, 2026-12-06: read
 * and shown, they were played in time): little by little, quarter note by quarter note, to two
 * thirds of the tempo, from the words to the end of the measure after theirs, or to a new tempo or
 * "a tempo" before.
 */
class SlowingTest {

    private fun score(second: String) = """
        <?xml version="1.0" encoding="UTF-8"?>
        <score-partwise version="4.0">
          <part-list><score-part id="P1"><part-name>Piano</part-name></score-part></part-list>
          <part id="P1">
            <measure number="1">
              <attributes><divisions>1</divisions><time><beats>4</beats><beat-type>4</beat-type></time></attributes>
              <note><pitch><step>C</step><octave>4</octave></pitch><duration>2</duration><voice>1</voice><type>half</type></note>
              <direction placement="above"><direction-type><words>Rall.</words></direction-type></direction>
              <note><pitch><step>D</step><octave>4</octave></pitch><duration>2</duration><voice>1</voice><type>half</type></note>
            </measure>
            <measure number="2">$second</measure>
            <measure number="3">
              <note><pitch><step>C</step><octave>4</octave></pitch><duration>4</duration><voice>1</voice><type>whole</type></note>
            </measure>
          </part>
        </score-partwise>
    """.trimIndent()

    private val fourQuarters = (1..4).joinToString("") { """<note><pitch><step>E</step><octave>4</octave></pitch><duration>1</duration><voice>1</voice><type>quarter</type></note>""" }

    private fun step(k: Int, of: Int) = 1.0 + 0.5 * (k + 1) / of

    @Test
    fun rallSlowsDownToTheEndOfTheNextMeasure() {
        val doc = MusicXmlScore.parse(score(fourQuarters).toByteArray())
        // from beat 3 of measure 1 to the end of measure 2: six quarter notes, six steps
        assertEquals(
            mapOf(
                0 to listOf(Hold(2.0, 3.0, step(0, 6)), Hold(3.0, 4.0, step(1, 6))),
                1 to (0..3).map { Hold(it.toDouble(), it + 1.0, step(it + 2, 6)) },
            ),
            doc.slowings,
        )
    }

    @Test
    fun aTempoEndsTheSlowingDown() {
        val second = """<note><pitch><step>E</step><octave>4</octave></pitch><duration>1</duration><voice>1</voice><type>quarter</type></note>
            <direction placement="above"><direction-type><words>a tempo</words></direction-type></direction>
            <note><pitch><step>E</step><octave>4</octave></pitch><duration>3</duration><voice>1</voice><type>half</type><dot/></note>"""
        val doc = MusicXmlScore.parse(score(second).toByteArray())
        assertEquals(
            mapOf(0 to listOf(Hold(2.0, 3.0, step(0, 3)), Hold(3.0, 4.0, step(1, 3))), 1 to listOf(Hold(0.0, 1.0, step(2, 3)))),
            doc.slowings,
        )
    }

    /**
     * A slowing down leading to a fermata ends with it: what follows is in time (J'ai encore rêvé
     * d'elle, measure 41: "rit." over a fermata, the drum's lead-in to the next verse after it, and
     * that verse were played slowed down).
     */
    @Test
    fun aSlowingDownEndsWithTheFermataItLeadsTo() {
        val held = score(fourQuarters).replace(
            "<step>D</step><octave>4</octave></pitch><duration>2</duration><voice>1</voice><type>half</type></note>",
            "<step>D</step><octave>4</octave></pitch><duration>2</duration><voice>1</voice><type>half</type><notations><fermata type=\"upright\"/></notations></note>",
        )
        check(held.contains("fermata"))
        val doc = MusicXmlScore.parse(held.toByteArray())
        assertEquals(mapOf(0 to listOf(Hold(2.0, 3.0, step(0, 2)), Hold(3.0, 4.0, step(1, 2)))), doc.slowings)
    }

    /** Placed where they are played, after the fermatas, and kept in the cache with their steps. */
    @Test
    fun theSlowingsArePlayedAndKept() {
        val doc = MusicXmlScore.parse(score(fourQuarters).toByteArray())
        val holds = Playback.holdsOf(listOf(0, 1, 2), listOf(0.0, 4.0, 8.0), doc.fermatas, doc.slowings)
        assertEquals(6, holds.size)
        assertEquals(Hold(6.0, 7.0, step(4, 6)), holds[4])
        assertEquals(holds, Playback.holdsFromJson(Playback.holdsJson(holds)))
    }
}
