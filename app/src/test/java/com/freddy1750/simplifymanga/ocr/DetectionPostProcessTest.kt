package com.freddy1750.simplifymanga.ocr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DetectionPostProcessTest {
    @Test
    fun unclipRect_expands_proportional_to_size() {
        // 100x20 box: area=2000, perimeter=240, dist = 2000*1.6/240 ≈ 13
        val r = RectBounds(left = 100, top = 100, right = 200, bottom = 120)
        val out = unclipRect(r, ratio = 1.6f, bitmapWidth = 1000, bitmapHeight = 1000)
        assertEquals(87, out.left)
        assertEquals(87, out.top)
        assertEquals(213, out.right)
        assertEquals(133, out.bottom)
    }

    @Test
    fun unclipRect_clamps_to_bitmap_bounds() {
        val r = RectBounds(left = 5, top = 5, right = 95, bottom = 95)
        val out = unclipRect(r, ratio = 2f, bitmapWidth = 100, bitmapHeight = 100)
        assertEquals(0, out.left)
        assertEquals(0, out.top)
        assertEquals(100, out.right)
        assertEquals(100, out.bottom)
    }

    @Test
    fun shouldMergeHorizontally_merges_close_aligned_boxes() {
        val a = RectBounds(0, 0, 50, 20)
        val b = RectBounds(54, 1, 100, 21) // gap=4, height=20, overlap full
        assertTrue(shouldMergeHorizontally(a, b))
    }

    @Test
    fun shouldMergeHorizontally_rejects_far_apart_boxes() {
        val a = RectBounds(0, 0, 50, 20)
        val b = RectBounds(80, 0, 130, 20) // gap=30, > 0.4*20
        assertFalse(shouldMergeHorizontally(a, b))
    }

    @Test
    fun shouldMergeHorizontally_rejects_different_rows() {
        val a = RectBounds(0, 0, 50, 20)
        val b = RectBounds(54, 40, 100, 60) // no vertical overlap
        assertFalse(shouldMergeHorizontally(a, b))
    }
}
