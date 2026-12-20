package com.ernestlph.mahjong.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random

/**
 * Drives games into a full tray with a deliberately bad player (who avoids matches), then
 * checks that "Continue" always leaves a position with a legal winning line, and that the
 * shuffle keeps the exact tile inventory and is always winnable from any tray state.
 */
class RescueStressTest {
    private fun inventory(g: Game): List<Int> =
        (0 until g.tileCount).filter { g.posTile[it] >= 0 }.map { g.spriteAt(it) }.sorted()

    /** Plays badly until the tray is full. Returns false if the game ended another way. */
    private fun fillTray(g: Game, rnd: Random): Boolean {
        var guard = 0
        while (!g.isTrayFull && !g.isWon && guard++ < 1000) {
            val free = (0 until g.tileCount).filter { g.isFree(it) }
            if (free.isEmpty()) return false
            val trayClasses = g.tray.map { g.classOfTile(it) }.toSet()
            val nonMatching = free.filter { g.classOfTile(g.posTile[it]) !in trayClasses }
            val pick = if (nonMatching.isNotEmpty() && rnd.nextInt(10) < 9) nonMatching[rnd.nextInt(nonMatching.size)]
            else free[rnd.nextInt(free.size)]
            g.onTapTile(pick)
        }
        return g.isTrayFull
    }

    @Test fun fullTrayRescue_alwaysLeavesWinningLine() = rescueStress(Random(2024), 40_000)

    /** Same, but with the solver disabled so every rescue goes through the tray-aware shuffle. */
    @Test fun fullTrayRescue_viaSmartShuffle_alwaysLeavesWinningLine() = rescueStress(Random(4048), 0)

    private fun rescueStress(rnd: Random, solverBudget: Int) {
        val layouts = TestLayouts.all
        var stuck = 0
        var shuffled = 0
        var attempts = 0
        val t0 = System.nanoTime()
        var worstRescueMs = 0.0
        while (stuck < 1_200) {
            attempts++
            val g = Game.newGame(layouts[rnd.nextInt(layouts.size)], 1 + rnd.nextInt(50), rnd.nextLong())
            if (!fillTray(g, rnd)) continue
            stuck++
            val invBefore = inventory(g).toMutableList().apply { addAll(g.tray.map { g.spriteOf[it] }) }.sorted()
            val r0 = System.nanoTime()
            val ev = g.rescueContinue(Random(rnd.nextLong()), solverBudget)
            worstRescueMs = maxOf(worstRescueMs, (System.nanoTime() - r0) / 1e6)
            val rescued = ev.single() as GameEvent.Rescued
            if (rescued.shuffled) shuffled++
            assertEquals(3, rescued.tiles.size)
            assertEquals(5, g.tray.size)
            g.checkInvariants()
            val invAfter = inventory(g).toMutableList().apply { addAll(g.tray.map { g.spriteOf[it] }) }.sorted()
            assertEquals("rescue must keep the exact tiles", invBefore, invAfter)
            // prove it: replay the stored winning line on a restored copy
            val copy = Game.restore(g.snapshot()) { id -> layouts.first { it.id == id } }!!
            assertTrue("no winning continuation after rescue", playPlan(copy, g.plan))
        }
        val ms = (System.nanoTime() - t0) / 1e6
        if (solverBudget == 0) assertEquals(stuck, shuffled)
        println("stuck states: $stuck (from $attempts games), rescued by shuffle: $shuffled, total ${"%.0f".format(ms)} ms, worst rescue ${"%.1f".format(worstRescueMs)} ms")
    }

    @Test fun smartShuffle_fromAnyTrayState_keepsInventoryAndIsWinnable() {
        val rnd = Random(77)
        val layouts = TestLayouts.all
        var n = 0
        while (n < 1_500) {
            val g = Game.newGame(layouts[rnd.nextInt(layouts.size)], 1, rnd.nextLong())
            val target = rnd.nextInt(8) // tray size 0..7
            var guard = 0
            while (g.tray.size < target && !g.isWon && guard++ < 500) {
                val free = (0 until g.tileCount).filter { g.isFree(it) }
                val trayClasses = g.tray.map { g.classOfTile(it) }.toSet()
                val nm = free.filter { g.classOfTile(g.posTile[it]) !in trayClasses }
                g.onTapTile((nm.ifEmpty { free })[rnd.nextInt(nm.ifEmpty { free }.size)])
            }
            if (g.isWon || g.isTrayFull) continue
            val inv = inventory(g)
            val tray = g.tray.toList()
            val positions = (0 until g.tileCount).filter { g.posTile[it] >= 0 }
            assertEquals(listOf<GameEvent>(GameEvent.Shuffled), g.shuffle(Random(rnd.nextLong())))
            g.checkInvariants()
            assertEquals(inv, inventory(g))
            assertEquals(tray, g.tray)
            assertEquals(positions, (0 until g.tileCount).filter { g.posTile[it] >= 0 })
            // every tray tile's mate is reachable before the tray has to grow
            assertTrue(playPlan(g, g.plan))
            n++
        }
    }

    @Test fun rescueWithMatchesInUndoHistory() {
        // Undo history ending in matches must not break Continue.
        val rnd = Random(3)
        repeat(300) {
            val g = Game.newGame(TestLayouts.all[rnd.nextInt(TestLayouts.all.size)], 1, rnd.nextLong())
            if (!fillTray(g, rnd)) return@repeat
            // a few undos and re-taps to mix the history
            repeat(rnd.nextInt(4)) { g.undo() }
            fillTray(g, rnd)
            if (!g.isTrayFull) return@repeat
            g.rescueContinue(Random(rnd.nextLong()))
            g.checkInvariants()
            val copy = Game.restore(g.snapshot()) { id -> TestLayouts.byId(id) }!!
            assertTrue(playPlan(copy, g.plan))
            while (g.canUndo()) { g.undo(); g.checkInvariants() }
        }
    }
}
