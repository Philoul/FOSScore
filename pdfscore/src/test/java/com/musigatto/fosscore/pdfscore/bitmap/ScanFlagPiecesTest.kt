package com.musigatto.fosscore.pdfscore.bitmap

import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * Halleluya, measure 82: an eighth whose short stem's flag curls up to touch its head is one blob
 * with them, cut into pieces: the head, the flag's thin curve, and its thick root against the stem,
 * a few pixels apart where the stem was taken out. The root, apart, was left out: the flag stood
 * off the stem and the note was read a quarter; and the curve alone, crossed twice by a column,
 * counted two hooks. Pieces of the same blob that touch but for a stem's gap join, and their
 * hooks are counted on the whole flag.
 */
class ScanFlagPiecesTest {
    private val space = 20.0

    private fun mask(vararg rows: String): InkMask {
        val m = InkMask(rows[0].length, rows.size)
        rows.forEachIndexed { y, row -> row.forEachIndexed { x, c -> if (c == '#') m[x, y] = true } }
        return m
    }

    // measure 82's pieces, as the scan cut them (the blob at 60..88 x 97..179, its stem at 60..62)
    private val curve = mask(
        "...##......", "...###.....", "....###....", "....###....", "....####...", ".....###...", ".....####..",
        "......###..", "......###..", ".......##..", ".......###.", ".......###.", ".......###.", "........###",
        "........###", ".......####", ".......####", ".......####", ".......####", ".......####", ".......####",
        ".......####", "......####.", "......####.", ".....#####.", "....#####..", "....#####..", "...######..",
        "..######...", ".#######...", "#######....", "######.....", "#####......", "####.......", "###........",
        "##.........", "##.........", "##.........", "##.........",
    )
    private val root = mask(
        "..........#", ".........##", "###########", "###########", "###########", "###########", "###########",
        "###########", "###########", "##########.", "##########.", "#########..", "########...", "########...",
        "########...", "#######....", "#######....", "######.....", "######.....",
    )
    private val head = InkMask(29, 23).also { m -> for (x in 0 until 29) for (y in 0 until 23) m[x, y] = true }

    @Test
    fun aFlagCutFromItsRootAtTheStemIsOneFlagFromTheStem() {
        val model = Golden.model
        assumeTrue(model != null)
        val blobs = listOf(
            Blob(1, 60, 97, 88, 179, InkMask(29, 83), stems = listOf(Segment(60, 62, 107, 179, thin = true))),
            Blob(2, 60, 97, 88, 119, head, parent = 0),
            Blob(2, 75, 120, 85, 158, curve, parent = 0),
            Blob(2, 60, 154, 70, 172, root, parent = 0),
        )
        val staff = BitmapStaff(doubleArrayOf(100.0, 120.0, 140.0, 160.0, 180.0), 20, 380, 40, IntArray(10))
        val rules = SymbolRules(blobs, listOf(staff), space, 3.0, InkMask(400, 400), model ?: return)
        val prediction = Prediction(listOf("composite", "noteheadBlack", "flag8thDown", "other"), doubleArrayOf(1.0, 1.0, 0.6, 0.8))
        val flags = rules.symbols(prediction, rules.select(prediction)).filter { it.name.startsWith("flag") }
        assertEquals(listOf("flag8thDown"), flags.map { it.name })
        assertEquals(60, flags.single().x0)
    }
}
