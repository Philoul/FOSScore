package com.musigatto.fosscore.musicxml

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The tempos as written, for the playback band: it showed the first tempo in quarters per minute
 * all along ("♩ = 84" for a score marked "♩. = 56", and still 84 where it slows to "♩. = 42").
 */
class TempoTest {

    // 6/8, three measures, a repeat around the first two. Measure 1: "♩. = 56" (and its sound);
    // measure 2: after its first eighth, "♩. = 42" in the second part only; measure 3: a sound
    // alone, 120 quarters a minute
    private val score = """
        <?xml version="1.0" encoding="UTF-8"?>
        <score-partwise version="4.0">
          <part-list><score-part id="P1"><part-name>Right</part-name></score-part><score-part id="P2"><part-name>Left</part-name></score-part></part-list>
          <part id="P1">
            <measure number="1">
              <attributes><divisions>2</divisions><time><beats>6</beats><beat-type>8</beat-type></time>
                <clef><sign>G</sign><line>2</line></clef></attributes>
              <barline location="left"><bar-style>heavy-light</bar-style><repeat direction="forward"/></barline>
              <direction placement="above"><direction-type><metronome><beat-unit>quarter</beat-unit><beat-unit-dot/><per-minute>56</per-minute></metronome></direction-type><sound tempo="84"/></direction>
              <note><pitch><step>C</step><octave>4</octave></pitch><duration>6</duration><voice>1</voice><type>half</type><dot/></note>
            </measure>
            <measure number="2">
              <note><pitch><step>D</step><octave>4</octave></pitch><duration>6</duration><voice>1</voice><type>half</type><dot/></note>
              <barline location="right"><bar-style>light-heavy</bar-style><repeat direction="backward"/></barline>
            </measure>
            <measure number="3">
              <direction><direction-type><words>a tempo</words></direction-type><sound tempo="120"/></direction>
              <note><pitch><step>E</step><octave>4</octave></pitch><duration>6</duration><voice>1</voice><type>half</type><dot/></note>
            </measure>
          </part>
          <part id="P2">
            <measure number="1">
              <attributes><divisions>2</divisions><time><beats>6</beats><beat-type>8</beat-type></time>
                <clef><sign>F</sign><line>4</line></clef></attributes>
              <note><pitch><step>C</step><octave>3</octave></pitch><duration>6</duration><voice>1</voice><type>half</type><dot/></note>
            </measure>
            <measure number="2">
              <note><pitch><step>D</step><octave>3</octave></pitch><duration>1</duration><voice>1</voice><type>eighth</type></note>
              <direction placement="above"><direction-type><metronome><beat-unit>quarter</beat-unit><beat-unit-dot/><per-minute>42</per-minute></metronome></direction-type><staff>1</staff><sound tempo="63"/></direction>
              <note><pitch><step>E</step><octave>3</octave></pitch><duration>5</duration><voice>1</voice><type>half</type><dot/></note>
            </measure>
            <measure number="3">
              <note><pitch><step>F</step><octave>3</octave></pitch><duration>6</duration><voice>1</voice><type>half</type><dot/></note>
            </measure>
          </part>
        </score-partwise>
    """.trimIndent()

    @Test
    fun theTemposAreReadAsWrittenWhereTheyAreInTheirMeasure() {
        val doc = MusicXmlScore.parse(score.toByteArray())
        assertEquals(
            mapOf(
                0 to listOf(WrittenTempo(0.0, 56.0, 1.5, "♩.")),
                1 to listOf(WrittenTempo(0.5, 42.0, 1.5, "♩.")),
                // no metronome mark: its sound, in quarters
                2 to listOf(WrittenTempo(0.0, 120.0, 1.0, "♩")),
            ),
            doc.tempos,
        )
    }

    @Test
    fun theTemposArePlacedEachTimeTheirMeasureIsPlayedAndReadWhereTheMusicIs() {
        val doc = MusicXmlScore.parse(score.toByteArray())
        val order = Unfold.order(score)
        assertEquals(listOf(0, 1, 0, 1, 2), order)
        val bars = listOf(0.0, 3.0, 6.0, 9.0, 12.0)
        val tempos = Playback.temposOf(order, bars, doc.tempos)
        assertEquals(
            listOf(
                PlayedTempo(0.0, 56.0, 1.5, "♩."), PlayedTempo(3.5, 42.0, 1.5, "♩."),
                PlayedTempo(6.0, 56.0, 1.5, "♩."), PlayedTempo(9.5, 42.0, 1.5, "♩."),
                PlayedTempo(12.0, 120.0, 1.0, "♩"),
            ),
            tempos,
        )
        val playback = Playback(ByteArray(0), LongArray(0), DoubleArray(0), emptyList(), bars, tempos = tempos)
        assertEquals(56.0, playback.tempoAt(3.4)?.perMinute)
        assertEquals(42.0, playback.tempoAt(3.5)?.perMinute)
        assertEquals(56.0, playback.tempoAt(7.0)?.perMinute)
        // kept in the cache as it was
        assertEquals(tempos, Playback.temposFromJson(Playback.temposJson(tempos)))
    }

    @Test
    fun anEighthIsDrawnAndOtherBeatsAreGivenInQuarters() {
        val eighth = score.replace("<beat-unit>quarter</beat-unit><beat-unit-dot/><per-minute>56", "<beat-unit>eighth</beat-unit><per-minute>168")
            .replace("<beat-unit>quarter</beat-unit><beat-unit-dot/><per-minute>42", "<beat-unit>half</beat-unit><per-minute>31.5")
        val doc = MusicXmlScore.parse(eighth.toByteArray())
        assertEquals(WrittenTempo(0.0, 168.0, 0.5, "♪"), doc.tempos[0]?.single())
        // a half has no sign every tablet draws: in quarters
        assertEquals(WrittenTempo(0.5, 63.0, 1.0, "♩"), doc.tempos[1]?.single())
    }
}
