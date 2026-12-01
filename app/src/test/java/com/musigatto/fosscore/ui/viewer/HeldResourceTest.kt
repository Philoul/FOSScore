package com.musigatto.fosscore.ui.viewer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class HeldResourceTest {
    private class Thing : AutoCloseable {
        var closed = false
        override fun close() {
            closed = true
        }
    }

    /**
     * The OCR is let go once a reading ends: kept for the life of the app, its memory left a Galaxy
     * Tab 3 too short to render the music in time, and the sound crackled from the first note.
     */
    @Test
    fun theResourceIsClosedWhenTheLastReadingEnds() {
        val opened = mutableListOf<Thing>()
        val held = HeldResource { Thing().also { opened += it } }
        val first = held.hold { held.get() }
        assertEquals(true, first?.closed)
        held.hold { held.get() }
        assertEquals(2, opened.size)
    }

    /** Two readings at once share it: the first to end leaves it to the other. */
    @Test
    fun twoReadingsShareTheResource() {
        val held = HeldResource { Thing() }
        held.hold {
            val outer = held.get()
            held.hold { assertSame(outer, held.get()) }
            assertEquals(false, outer?.closed)
        }
    }
}
