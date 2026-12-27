package com.musigatto.fosscore.pdfscore.bitmap

import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.math.abs

/**
 * A chord's heads stacked on a stem down, the root of its flag hanging under the lowest head (the
 * rest of the flag cut off by a staff line): the stack is cut into its heads, the flag's thin
 * stroke set aside first. Counted in the stack, it made it a head taller, cut into one band more,
 * each across two heads (Halleluya's scan, measure 102: a chord's E and G sharp read D and F).
 */
class StackTailTest {
    private val space = 20.0

    @Test
    fun aFlagsRootUnderAStackIsNoHead() {
        val img = InkMask(100, 200)
        val centres = listOf(40, 60, 80)
        // black heads 27 pixels wide, a space tall and a pixel more, touching
        for (cy in centres) for (y in cy - 11..cy + 11) for (x in 21..47) {
            val u = (x - 34.0) / 13.5
            val v = (y - cy) / 10.6
            if (u * u + v * v <= 1.0) img[x, y] = true
        }
        for (y in 20..160) for (x in 20..22) img[x, y] = true // the stem down the heads' left side
        for (y in 90..103) for (x in 38..40) img[x, y] = true // the flag's root, the rest cut off
        val blobs = Blobs.find(img, listOf(Segment(20, 22, 20, 160, true)), emptyList(), space, 2.0)
        val heads = blobs.filter { it.pass == 2 && it.y1 - it.y0 + 1 >= 0.7 * space }
        assertEquals(3, heads.size)
        heads.sortedBy { it.y0 }.zip(centres).forEach { (b, cy) ->
            val centre = (b.y0 + b.y1) / 2.0
            assertEquals("a head centred at $centre for $cy", true, abs(centre - cy) <= 3.0)
        }
    }
}
