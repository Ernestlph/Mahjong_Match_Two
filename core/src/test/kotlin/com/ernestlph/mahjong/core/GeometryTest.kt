package com.ernestlph.mahjong.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class GeometryTest {
    private fun state(l: Layout, rule: FreeRule = FreeRule.CLASSIC) = BoardState(BoardGeometry(l, rule))

    @Test fun rowOfThree_endsFree_middleBlockedByBoth() {
        val s = state(TestLayouts.of(0, 0, 0, 4, 0, 0, 8, 0, 0, 40, 0, 0))
        assertTrue(s.isFree(0)); assertFalse(s.isFree(1)); assertTrue(s.isFree(2))
        assertArrayEquals(intArrayOf(0, 2), s.blockers(1).sortedArray())
        s.remove(0)
        assertTrue("left side open after removing left neighbour", s.isFree(1))
        assertEquals(0, s.blockers(1).size)
        s.restore(0)
        assertFalse(s.isFree(1))
    }

    @Test fun threeQuarterTileVerticalOffset_stillNeighbours() {
        // middle tile is three quarters lower; |dy| = 3 < 4 so both sides still block it
        val s = state(TestLayouts.of(0, 0, 0, 4, 3, 0, 8, 0, 0, 40, 0, 0))
        assertFalse(s.isFree(1))
        assertArrayEquals(intArrayOf(0, 2), s.blockers(1).sortedArray())
    }

    @Test fun fullTileVerticalOffset_notNeighbours() {
        // |dy| == 4 means the rows do not touch: everything is free
        val s = state(TestLayouts.of(0, 0, 0, 4, 4, 0, 8, 0, 0, 40, 0, 0))
        assertTrue(s.isFree(0)); assertTrue(s.isFree(1)); assertTrue(s.isFree(2))
    }

    @Test fun gapOfOneHalfTile_notNeighbours() {
        // dx == 6: there is a half-tile gap, so the middle tile can slide out
        val s = state(TestLayouts.of(0, 0, 0, 6, 0, 0, 12, 0, 0, 40, 0, 0))
        assertTrue(s.isFree(1))
    }

    @Test fun verticalCover_includingHalfOffsetsAndTwoLayersUp() {
        val l = TestLayouts.of(
            0, 0, 0, 4, 0, 0, // base pair
            2, 0, 1, // bridges both, half-tile offset
            3, 3, 2, // two layers up, offset in x and y
        )
        val s = state(l)
        assertFalse(s.isFree(0)); assertFalse(s.isFree(1)); assertFalse(s.isFree(2))
        assertTrue(s.isFree(3))
        assertArrayEquals(intArrayOf(2, 3), s.blockers(0).sortedArray())
        assertArrayEquals(intArrayOf(3), s.blockers(2))
        s.remove(3)
        assertTrue(s.isFree(2)); assertFalse(s.isFree(0))
        s.remove(2)
        assertTrue(s.isFree(0)); assertTrue(s.isFree(1))
    }

    @Test fun coverRequiresOverlap() {
        // dx == 4 on a higher layer does not overlap
        val s = state(TestLayouts.of(0, 0, 0, 4, 0, 1))
        assertTrue(s.isFree(0))
    }

    @Test fun coveredTileReportsCoverNotSides() {
        val s = state(TestLayouts.of(0, 0, 0, 4, 0, 0, 8, 0, 0, 4, 0, 1))
        assertArrayEquals(intArrayOf(3), s.blockers(1))
    }

    @Test fun topOnlyRuleIgnoresSides() {
        val s = state(TestLayouts.of(0, 0, 0, 4, 0, 0, 8, 0, 0, 4, 0, 1), FreeRule.TOP_ONLY)
        assertFalse(s.isFree(1))
        s.remove(3)
        assertTrue(s.isFree(1))
    }

    @Test fun drawOrder_zThenDiagonal() {
        val g = BoardGeometry(TestLayouts.of(4, 0, 0, 0, 0, 0, 0, 4, 0, 2, 1, 1))
        assertArrayEquals(intArrayOf(1, 2, 0, 3), g.drawOrder)
    }

    @Test(expected = IllegalArgumentException::class)
    fun overlappingSameLayerRejected() {
        BoardGeometry(TestLayouts.of(0, 0, 0, 2, 0, 0))
    }

    @Test fun allBundledLayoutsBuild() {
        val all = TestLayouts.all
        assertTrue("expected at least 16 formations, got ${all.size}", all.size >= 16)
        for (l in all) {
            val g = BoardGeometry(l)
            assertEquals(0, l.size % 2)
            val s = BoardState(g)
            val free = IntArray(g.size)
            assertTrue("${l.id} has no free tile", s.freePositions(free) >= 2)
        }
    }

    @Test fun progressionTiers() {
        val prog = TestLayouts.progression()
        val byId = TestLayouts.all.associateBy { it.id }
        for (lvl in 1..5) assertTrue(byId.getValue(prog.layoutIdFor(lvl)).size in 36..56)
        for (lvl in 6..20) assertTrue(byId.getValue(prog.layoutIdFor(lvl)).size in 64..88)
        for (lvl in 21..400) {
            val l = byId.getValue(prog.layoutIdFor(lvl))
            assertTrue("level $lvl -> ${l.id}", l.size in 64..144)
            if ((lvl - 21) % 4 == 3) assertTrue("level $lvl should be a breather", l.size <= 88)
        }
        // Level 1 is the gentlest board.
        assertEquals(TestLayouts.all.minOf { it.size }, byId.getValue(prog.layoutIdFor(1)).size)
    }

    /**
     * Every formation has a sculpted outline: its base layer never fills its bounding box, and
     * the visible top-down footprint differs from a plain rectangle too.
     */
    @Test fun bundledLayouts_haveSculptedNonRectangularSilhouettes() {
        val shapes = HashSet<String>()
        for (l in TestLayouts.all) {
            val base = HashSet<Long>()
            for (i in 0 until l.size) if (l.zs[i] == 0) for (dx in 0..3) for (dy in 0..3)
                base.add(((l.xs[i] + dx).toLong() shl 32) or (l.ys[i] + dy).toLong())
            val area = l.widthUnits * l.heightUnits
            assertTrue("${l.id} base is a plain rectangle", base.size < area)
            assertTrue("${l.id} must cut away at least 6% of its box, got ${area - base.size}/$area", (area - base.size) * 100 >= area * 6)
            assertTrue("${l.id} should stack at least 3 layers", l.layers >= 3)
            // distinct silhouettes across the roster
            val key = (0 until l.size).filter { l.zs[it] == 0 }.map { l.xs[it] to l.ys[it] }.sortedWith(compareBy({ it.first }, { it.second })).toString()
            assertTrue("${l.id} repeats another formation's outline", shapes.add(key))
        }
        assertTrue(TestLayouts.all.size >= 19)
    }

    /** Mirrors GameView's board metrics: every formation fits a 360 x 800 dp screen at >= 43 dp per tile. */
    @Test fun bundledLayouts_fitAtLeast43dpTilesOnA360x800Screen() {
        val tierW = mapOf("starter" to 55.0, "mid" to 49.0, "full7" to 49.0, "full8" to 43.0)
        val tiers = File(TestLayouts.dir, "index.txt").readLines().map { it.substringBefore('#').trim() }
            .filter { it.isNotEmpty() }.associate { it.split(Regex("\\s+")).let { p -> p[0] to p[1] } }
        for (l in TestLayouts.all) {
            val w = tierW.getValue(tiers.getValue(l.id))
            assertTrue(w >= 43.0)
            val h = w * 1.18; val zs = w * 0.08; val d = w * 0.11
            var minX = Double.MAX_VALUE; var maxX = -Double.MAX_VALUE; var minY = Double.MAX_VALUE; var maxY = -Double.MAX_VALUE
            for (i in 0 until l.size) {
                val x = l.xs[i] * w / 4 - l.zs[i] * zs
                val y = l.ys[i] * h / 4 - l.zs[i] * zs
                minX = minOf(minX, x); maxX = maxOf(maxX, x + w + d); minY = minOf(minY, y); maxY = maxOf(maxY, y + h + d)
            }
            assertTrue("${l.id} is ${maxX - minX} dp wide at $w dp tiles", maxX - minX <= 356.0)
            assertTrue("${l.id} is ${maxY - minY} dp tall at $w dp tiles", maxY - minY <= 528.0)
        }
    }
}
