// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.ui.loops

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MapSightTest {
    private val density = 2.625f
    /** A phone 411 wide, with what is above and below the map taken off. */
    private val width = 411 * density
    private val height = 560 * density
    private val edge = 24 * density
    private fun step(x: Float, y: Float) = (x * density to y * density) to (148 * density to 62 * density)
    private fun event(x: Float, y: Float) = (x * density to y * density) to (48 * density to 48 * density)
    private val blank = MapSight.area(listOf(event(40f, 150f), step(170f, 120f), event(420f, 150f)))!!

    private fun assertWhole(a: MapArea, s: MapSight) {
        val (l, t) = s.toScreen(a.left, a.top); val (r, b) = s.toScreen(a.right, a.bottom)
        assertTrue("$l $t $r $b", l >= edge - 1 && t >= edge - 1 && r <= width - edge + 1 && b <= height - edge + 1)
        assertEquals("in the middle", l, width - r, 1f); assertEquals(t, height - b, 1f)
    }

    @Test fun `a loop opens whole and in the middle, a long one too`() {
        assertWhole(blank, MapSight.fit(blank, width, height, edge))
        val long = MapSight.area((0..23).map { step(190f * it, if (it % 2 == 0) 0f else 300f) })!!
        assertWhole(long, MapSight.fit(long, width, height, edge))
        val small = MapSight.area(listOf(step(1_000f, -400f)))!!
        MapSight.fit(small, width, height, edge).let { assertWhole(small, it); assertEquals("nothing is made larger than it is", 1f, it.zoom) }
        assertEquals(MapSight.PLAIN, MapSight.fit(null, width, height, edge)); assertEquals(MapSight.PLAIN, MapSight.fit(blank, 0f, 0f, edge))
    }

    @Test fun `a place on screen and the same place on the map lead to each other`() {
        val s = MapSight(0.5f, 30f, -10f)
        assertEquals(80f to 40f, s.toScreen(100f, 100f)); assertEquals(100f to 100f, s.toMap(80f, 40f))
    }

    @Test fun `what is under the fingers stays there while it grows and shrinks, within the limits`() {
        val s = MapSight(1f, 40f, 60f)
        val under = s.toMap(300f, 200f)
        for (by in listOf(1.3f, 0.7f, 100f, 0.001f)) {
            val z = s.zoomed(by, 300f, 200f)
            assertTrue(z.zoom in MapSight.LEAST..MapSight.MOST)
            val (x, y) = z.toScreen(under.first, under.second); assertEquals(300f, x, 0.01f); assertEquals(200f, y, 0.01f)
        }
        for (odd in listOf(0f, -1f, Float.NaN, Float.POSITIVE_INFINITY)) assertEquals(s, s.zoomed(odd, 0f, 0f))
    }

    @Test fun `a long loop that opened small doesn't jump at the first touch`() {
        val s = MapSight(0.1f, 0f, 0f)
        assertEquals(0.1f, s.zoomed(1f, 5f, 5f).zoom, 0f); assertEquals(0.1f, s.zoomed(0.5f, 5f, 5f).zoom, 0f); assertEquals(0.2f, s.zoomed(2f, 5f, 5f).zoom, 0.001f)
    }

    @Test fun `it can't be moved away until nothing is left`() {
        val s = MapSight.fit(blank, width, height, edge)
        for ((dx, dy) in listOf(9e5f to 0f, -9e5f to 0f, 0f to 9e5f, 0f to -9e5f)) {
            val m = s.moved(dx, dy).within(blank, width, height, 48 * density)
            val (l, t) = m.toScreen(blank.left, blank.top); val (r, b) = m.toScreen(blank.right, blank.bottom)
            assertTrue(l <= width - 47 * density && r >= 47 * density && t <= height - 47 * density && b >= 47 * density)
        }
        assertEquals("a small move is left alone", s.moved(9f, 5f), s.moved(9f, 5f).within(blank, width, height, 48 * density))
    }

    @Test fun `the dot a way is drawn from is as easy to hit at any size, and leaves room to take hold of the step`() {
        assertEquals(22f, MapSight(1f, 0f, 0f).reach(22f, 44f), 0f); assertEquals(11f, MapSight(2f, 0f, 0f).reach(22f, 44f), 0f)
        assertEquals(44f, MapSight(0.5f, 0f, 0f).reach(22f, 44f), 0f); assertEquals(44f, MapSight(0.2f, 0f, 0f).reach(22f, 44f), 0f)
    }

    @Test fun `it knows when it was moved`() {
        val s = MapSight.fit(blank, width, height, edge)
        assertTrue(s.isAt(s.moved(0.4f, 0f))); assertFalse(s.isAt(s.moved(20f, 0f))); assertFalse(s.isAt(s.zoomed(1.1f, 0f, 0f)))
    }
}
