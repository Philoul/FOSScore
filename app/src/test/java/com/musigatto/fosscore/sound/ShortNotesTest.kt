package com.musigatto.fosscore.sound

import com.musigatto.fosscore.sound.MidiSong.Companion.NOTE_OFF
import com.musigatto.fosscore.sound.MidiSong.Companion.NOTE_ON
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * A note too short to sound is held long enough to be heard (J'ai encore rêvé d'elle, measure 40,
 * 2026-12-06: Verovio plays a grace note 29 ms long, and the voice's instrument never sounded it).
 */
class ShortNotesTest {
    private fun on(q: Double, key: Int) = MidiSong.Event(q, NOTE_ON, 0, key, 100)
    private fun off(q: Double, key: Int) = MidiSong.Event(q, NOTE_OFF, 0, key, 0)
    private fun List<MidiSong.Event>.text() = joinToString(" ") { "${if (it.type == NOTE_ON && it.data2 > 0) "on" else "off"}${it.data1}@${"%.3f".format(java.util.Locale.ROOT, it.quarters)}" }

    @Test
    fun aGraceNoteIsHeldLongEnoughToSound() {
        // ♩ = 100: 29 ms is 0.048 of a quarter, 80 ms 0.133
        val events = listOf(on(0.0, 63), off(0.048, 63), on(0.048, 61), off(2.0, 61))
        assertEquals("on63@0.000 on61@0.048 off63@0.133 off61@2.000", MidiSong.shortNotesHeard(events) { 0.133 }.text())
    }

    @Test
    fun aShortNoteIsNotHeldOverTheNextOfItsKey() {
        val events = listOf(on(0.0, 60), off(0.02, 60), on(0.05, 60), off(1.0, 60))
        assertEquals("on60@0.000 off60@0.050 on60@0.050 off60@1.000", MidiSong.shortNotesHeard(events) { 0.133 }.text())
    }

    @Test
    fun notesLongEnoughStayAsTheyAre() {
        val events = listOf(on(0.0, 60), off(0.5, 60), on(0.5, 62), off(1.0, 62))
        assertEquals(events.text(), MidiSong.shortNotesHeard(events) { 0.133 }.text())
    }
}
