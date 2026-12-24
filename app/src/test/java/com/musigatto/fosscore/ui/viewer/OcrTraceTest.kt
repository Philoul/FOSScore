package com.musigatto.fosscore.ui.viewer

import org.junit.Assert.assertEquals
import org.junit.Test

class OcrTraceTest {
    /** One line per text read: where, what kind, what the recognition gave, and what was kept of it. */
    @Test
    fun eachTextReadIsOneLineWithItsPlaceAndWhatWasKept() {
        val trace = OcrTrace()
        trace.add(page = 2, kind = "METRONOME", left = 10.0, top = 20.25, right = 40.5, bottom = 30.0, raw = "J = 96", kept = "= 96")
        trace.add(page = 2, kind = "LYRICS", left = 1.0, top = 2.0, right = 3.0, bottom = 4.0, raw = "cò\ttés\nlà", kept = null)
        assertEquals(
            "page\tkind\tleft\ttop\tright\tbottom\tread\tkept\n" +
                "2\tMETRONOME\t10.0\t20.3\t40.5\t30.0\tJ = 96\t= 96\n" +
                "2\tLYRICS\t1.0\t2.0\t3.0\t4.0\tcò tés là\t\n",
            trace.text(),
        )
    }
}
