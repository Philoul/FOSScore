package com.musigatto.fosscore.pdfscore.bitmap

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Halleluya, measures 42, 43, 62: a sixteenth at the start of a beamed group has a short second
 * beam, a stub from its stem; cut from the group's blob, the stub, a flat filled rectangle, was
 * named a whole rest, left out as a piece, and the sixteenth read an eighth (the rest of the
 * measure a sixteenth late). A piece of a beamed group as thick as a beam, filled, against one of
 * the group's stems and just over or under one of its beams is a beam, whatever it was named.
 */
class ScanBeamStubsTest {
    private val space = 20.0

    private fun filled(w: Int, h: Int) = InkMask(w, h).also { m -> for (x in 0 until w) for (y in 0 until h) m[x, y] = true }

    // measure 42's group: its stems, its long beam, and a stub against its first stem over the beam
    private val stems = listOf(Segment(1674, 1676, 1948, 2076, thin = true), Segment(1733, 1735, 2019, 2076, thin = true))
    private val group = Blob(1, 1674, 1879, 1961, 2076, InkMask(288, 198), stems = stems)
    private val beam = Blob(2, 1674, 2066, 1936, 2076, filled(263, 11), parent = 0)
    private val stub = Blob(2, 1674, 2050, 1700, 2061, filled(27, 12), parent = 0)
    // the same rectangle away from any stem
    private val loose = Blob(2, 1760, 2050, 1786, 2061, filled(27, 12), parent = 0)

    @Test
    fun aStubFromAStemOverTheBeamIsABeam() {
        val blobs = listOf(group, beam, stub, loose)
        val names = listOf("composite", "beam", "restWhole", "restWhole")
        assertEquals(listOf(1, 2), BitmapPage.beamPieces(blobs, names, emptySet(), space))
    }
}
