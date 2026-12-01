package com.musigatto.fosscore.ui.viewer

import com.musigatto.fosscore.ocr.GrayCrop
import com.musigatto.fosscore.pdfscore.Box
import com.musigatto.fosscore.pdfscore.OutlineText
import org.junit.Assert.assertEquals
import org.junit.Test

class SpreadPictureTest {
    /**
     * Each syllable of a line of lyrics is copied apart, by the line's height, so the reader takes
     * each for a word ("un peu" close together was read "unpeu"): its columns, at the place
     * [OutlineText.spread] gives it after the margin, the rest white.
     */
    @Test
    fun theSyllablesAreCopiedApart() {
        // a line drawn from x = 10, a pixel a point: each column's gray is its number
        val line = GrayCrop(20, 2, ByteArray(40) { (it % 20).toByte() })
        val spot = OutlineText.Spot(Box(12.0, 0.0, 22.0, 2.0), OutlineText.Kind.LYRICS, listOf(Box(12.0, 0.0, 15.0, 2.0), Box(20.0, 0.0, 22.0, 2.0)))
        val picture = spreadPicture(line, 10.0, 1.0, spot, 1.0)
        val w: Byte = -1
        val row = listOf<Byte>(w, 2, 3, 4, w, w, 10, 11, w, w)
        assertEquals(10, picture.width)
        assertEquals(row + row, picture.pixels.toList())
    }
}
