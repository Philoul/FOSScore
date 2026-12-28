package com.musigatto.fosscore.ui.viewer

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The tempo field of the playback options showed "♩ =" and the first tempo in quarters, whatever
 * the score writes ("♩. = 56" shown "♩ = 84"): it shows the beat as written where the music is.
 */
class TempoPrefixTest {
    @Test
    fun theBeatAsWrittenElseAQuarterDottedInACompoundMeter() {
        assertEquals("♩. =", tempoPrefix("♩.", compound = false))
        assertEquals("♪ =", tempoPrefix("♪", compound = true))
        assertEquals("♩ =", tempoPrefix(null, compound = false))
        assertEquals("♩. =", tempoPrefix(null, compound = true))
    }
}
