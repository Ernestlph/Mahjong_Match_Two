package com.ernestlph.mahjong.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random

class DealTest {
    @Test fun tenThousandSeededDeals_allSolvable_exactCounts() {
        val layouts = TestLayouts.all
        val perLayout = 10_000 / layouts.size + 1
        var total = 0
        var strict = 0
        for (l in layouts) for (i in 0 until perLayout) {
            val seed = l.id.hashCode().toLong() * 1_000_003L + i
            val g = Game.newGame(l, 1, seed)
            // exact inventory
            assertEquals(l.size, g.tileCount)
            val counts = IntArray(Tiles.CLASS_COUNT)
            val spriteCounts = IntArray(Tiles.SPRITE_COUNT)
            for (p in 0 until g.tileCount) {
                val s = g.spriteAt(p)
                counts[Tiles.matchClass(s)]++; spriteCounts[s]++
            }
            for (c in counts) assertTrue("class count $c must be even and <= 4", c % 2 == 0 && c <= 4)
            for (s in Tiles.FIRST_FLOWER until Tiles.SPRITE_COUNT) assertTrue(spriteCounts[s] <= 1)
            // the plan is a legal winning line
            val plan = g.plan.copyOf()
            assertEquals(l.size, plan.size)
            var pairsFreeTogether = true
            run {
                val st = BoardState(g.geo)
                var k = 0
                while (k < plan.size) {
                    if (!st.isFree(plan[k]) || !st.isFree(plan[k + 1])) pairsFreeTogether = false
                    st.remove(plan[k]); st.remove(plan[k + 1]); k += 2
                }
            }
            if (pairsFreeTogether) strict++
            assertTrue("deal ${l.id}/$seed not won by its plan", playPlan(g, plan))
            total++
        }
        println("deals verified: $total, classic-pair-solvable: $strict")
        assertTrue(total >= 10_000)
        assertTrue("almost every deal should be pair-solvable", strict >= total * 0.98)
    }

    @Test fun solverIndependentlySolvesFreshDeals() {
        val rnd = Random(7)
        for (l in TestLayouts.all) repeat(15) {
            val g = Game.newGame(l, 1, rnd.nextLong())
            val line = g.solve()
            assertNotNull("solver failed on ${l.id}", line)
            assertTrue(playPlan(g, line!!))
        }
    }

    @Test fun deterministicForSeed() {
        val l = TestLayouts.all.last()
        val a = Game.newGame(l, 3, 42L).snapshot()
        val b = Game.newGame(l, 3, 42L).snapshot()
        assertEquals(a, b)
    }
}
