package com.musigatto.fosscore.pdfscore.bitmap

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * A scan is read at the resolution that gives its staves the size the reader is made for: the
 * staff space found on a first drawing of the page, not its paper size, sets it (Halleluya's scan,
 * read at 300 and at its own 467 dpi: more pixels, more mistakes).
 */
class ScanReadDpiTest {
    /** A white page [w] x [h] with staves of five lines [space] pixels apart, [thickness] thick. */
    private fun page(w: Int, h: Int, space: Int, thickness: Int): GrayImage {
        val pixels = ByteArray(w * h) { 0xFF.toByte() }
        var top = 4 * space
        while (top + 4 * space + thickness < h) {
            for (line in 0 until 5) for (dy in 0 until thickness) {
                val y = top + line * space + dy
                for (x in w / 10 until w - w / 10) pixels[y * w + x] = 0
            }
            top += 12 * space
        }
        return GrayImage(w, h, pixels)
    }

    @Test
    fun theStaffSpaceIsFoundOnAQuickLook() {
        assertEquals(21.0, BitmapPage.spaceOf(page(1200, 1600, 21, 3)), 0.5)
        assertEquals(45.0, BitmapPage.spaceOf(page(2400, 3200, 45, 6)), 0.5)
    }

    @Test
    fun aPageDrawnWithLargerStavesIsReadAtALowerDpi() {
        assertEquals(212.0 * BitmapPage.READ_SPACE / 45.0, BitmapPage.readDpi(212.0, 45.0), 1e-9)
        assertEquals(300.0 * BitmapPage.READ_SPACE / 14.0, BitmapPage.readDpi(300.0, 14.0), 1e-9)
    }

    @Test
    fun aPageWhoseStavesAreNearTheSizeIsReadAsDrawn() {
        assertEquals(212.0, BitmapPage.readDpi(212.0, 20.0), 0.0)
        assertEquals(212.0, BitmapPage.readDpi(212.0, 20.9), 0.0)
    }
}
