package com.musigatto.fosscore.musicxml

import java.io.ByteArrayInputStream
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Test
import org.w3c.dom.Element

/**
 * Verovio's MIDI plays every note at one velocity, whatever its articulations: an accent was not
 * heard (Né en 17 à Leidenstadt). In the copy played, an accented note, or chord, is struck louder.
 */
class AccentPlayedTest {

    // an accented chord (the accent on its first note only), a plain note, an accented note whose
    // loudness the file already gives
    private val score = """
        <?xml version="1.0" encoding="UTF-8"?>
        <score-partwise version="4.0">
          <part-list><score-part id="P1"><part-name>Piano</part-name></score-part></part-list>
          <part id="P1">
            <measure number="1">
              <attributes><divisions>1</divisions><time><beats>3</beats><beat-type>4</beat-type></time></attributes>
              <note><pitch><step>C</step><octave>4</octave></pitch><duration>1</duration><voice>1</voice><type>quarter</type>
                <notations><articulations><accent/></articulations></notations></note>
              <note><chord/><pitch><step>E</step><octave>4</octave></pitch><duration>1</duration><voice>1</voice><type>quarter</type></note>
              <note><pitch><step>D</step><octave>4</octave></pitch><duration>1</duration><voice>1</voice><type>quarter</type></note>
              <note dynamics="50"><pitch><step>F</step><octave>4</octave></pitch><duration>1</duration><voice>1</voice><type>quarter</type>
                <notations><articulations><accent/></articulations></notations></note>
            </measure>
          </part>
        </score-partwise>
    """.trimIndent()

    private fun notes(xml: String): List<Element> {
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(ByteArrayInputStream(xml.toByteArray()))
        return (0 until doc.getElementsByTagName("note").length).map { doc.getElementsByTagName("note").item(it) as Element }
    }

    @Test
    fun anAccentedChordIsStruckLouder() {
        val doc = MusicXmlScore.parse(score.toByteArray())
        val played = notes(doc.prepare(played = true))
        assertEquals(listOf("130", "130", "", "65"), played.map { it.getAttribute("dynamics") })
    }

    @Test
    fun theScoreDrawnKeepsItsLoudness() {
        val doc = MusicXmlScore.parse(score.toByteArray())
        doc.prepare(played = true)
        assertEquals(listOf("", "", "", "50"), notes(doc.prepare()).map { it.getAttribute("dynamics") })
    }
}
