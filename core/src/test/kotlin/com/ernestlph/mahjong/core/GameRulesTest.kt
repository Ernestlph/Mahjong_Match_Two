package com.ernestlph.mahjong.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GameRulesTest {
    /** [n] tiles far apart on one layer: every tile is free. */
    private fun spread(n: Int): Layout = TestLayouts.of(*IntArray(3 * n) { if (it % 3 == 0) (it / 3) * 8 else 0 })

    private inline fun <reified T> List<GameEvent>.one(): T = filterIsInstance<T>().single()

    @Test fun flowersMatchEachOther_seasonsMatchEachOther_notAcross() {
        val g = Game.custom(spread(4), intArrayOf(34, 38, 36, 41))
        assertTrue(g.onTapTile(0).single() is GameEvent.TilePicked)
        assertTrue("plum vs spring must not match", g.onTapTile(1).single() is GameEvent.TilePicked)
        val m = g.onTapTile(2).one<GameEvent.PairMatched>()
        assertEquals(0, m.partner); assertEquals(0, m.partnerSlot)
        val ev = g.onTapTile(3)
        assertEquals(1, ev.one<GameEvent.PairMatched>().partner)
        assertTrue(ev.last() is GameEvent.LevelWon)
        assertTrue(g.isWon)
        for (s in 34..37) assertEquals(Tiles.FLOWER_CLASS, Tiles.matchClass(s))
        for (s in 38..41) assertEquals(Tiles.SEASON_CLASS, Tiles.matchClass(s))
    }

    @Test fun eighthSlot_fillsTray_thenMatchingTapStillResolves() {
        // classes 0..9 twice each, all free
        val sprites = IntArray(20) { it % 10 }
        val g = Game.custom(spread(20), sprites)
        for (p in 0 until 7) assertTrue(g.onTapTile(p).single() is GameEvent.TilePicked)
        assertEquals(7, g.tray.size)
        // 7 held: a matching tap resolves
        assertTrue(g.onTapTile(10).single() is GameEvent.PairMatched) // class 0
        assertEquals(6, g.tray.size)
        assertTrue(g.onTapTile(7).single() is GameEvent.TilePicked)
        val ev = g.onTapTile(8)
        assertTrue(ev[0] is GameEvent.TilePicked); assertTrue(ev[1] is GameEvent.TrayFull)
        assertEquals(8, g.tray.size); assertTrue(g.isTrayFull)
        // 8 held: a new class is refused without changing state...
        val before = g.snapshot()
        assertEquals(listOf<GameEvent>(GameEvent.TrayFull), g.onTapTile(9))
        assertEquals(before, g.snapshot())
        // ...but a matching tap still resolves and frees a slot
        val m = g.onTapTile(15).one<GameEvent.PairMatched>() // class 5
        assertEquals(5, m.partner)
        assertEquals(7, g.tray.size)
        g.checkInvariants()
    }

    @Test fun rapidTaps_appendOnlyOrder_andSlotIndices() {
        val g = Game.custom(spread(8), intArrayOf(3, 1, 2, 3, 1, 2, 9, 9))
        assertEquals(0, g.onTapTile(0).one<GameEvent.TilePicked>().traySlot)
        assertEquals(1, g.onTapTile(1).one<GameEvent.TilePicked>().traySlot)
        assertEquals(2, g.onTapTile(2).one<GameEvent.TilePicked>().traySlot)
        assertEquals(listOf(0, 1, 2), g.tray)
        // match the middle one: order of the rest is preserved
        assertEquals(1, g.onTapTile(4).one<GameEvent.PairMatched>().partnerSlot)
        assertEquals(listOf(0, 2), g.tray)
        assertEquals(2, g.onTapTile(6).one<GameEvent.TilePicked>().traySlot)
        assertEquals(listOf(0, 2, 6), g.tray)
    }

    @Test fun tappingEmptyOrBlockedTile() {
        val g = Game.custom(TestLayouts.of(0, 0, 0, 4, 0, 0, 8, 0, 0, 40, 0, 0), intArrayOf(1, 2, 1, 2))
        val b = g.onTapTile(1).one<GameEvent.BlockedTap>()
        assertArrayEquals(intArrayOf(0, 2), b.blockers.sortedArray())
        assertTrue(g.tray.isEmpty())
        g.onTapTile(0)
        assertTrue(g.onTapTile(0).isEmpty())
        assertTrue(g.onTapTile(-1).isEmpty())
    }

    @Test fun undoSingleTap_restoresExactPosition() {
        val g = Game.newGame(TestLayouts.all.first(), 1, 99L)
        val before = g.snapshot()
        val free = (0 until g.tileCount).first { g.isFree(it) && !g.isFaceDown(it) }
        g.onTapTile(free)
        val u = g.undo().one<GameEvent.UndoPerformed>()
        assertArrayEquals(intArrayOf(free), u.positions)
        assertEquals(0, u.fromTraySlot)
        assertEquals(before.substringBefore("origin="), g.snapshot().substringBefore("origin="))
        assertTrue(g.undo().isEmpty())
    }

    @Test fun undoMatchedPair_restoresBothTilesToOriginalPositions() {
        val g = Game.custom(spread(6), intArrayOf(4, 7, 4, 7, 8, 8))
        val before = g.snapshot()
        g.onTapTile(0)                          // 4 into tray
        g.onTapTile(1)                          // 7 into tray
        g.onTapTile(2)                          // 4 matches
        assertEquals(listOf(1), g.tray)
        assertEquals(2, g.undoStack.size)        // pick(1) + match(2 with 0)
        val u = g.undo().one<GameEvent.UndoPerformed>()
        assertArrayEquals(intArrayOf(2, 0), u.positions)
        assertEquals(2, g.posTile[2]); assertEquals(0, g.posTile[0])
        assertEquals(listOf(1), g.tray)
        g.undo()
        assertEquals(before.substringBefore("origin="), g.snapshot().substringBefore("origin="))
        assertTrue(g.tray.isEmpty())
        assertFalse(g.canUndo())
        g.checkInvariants()
    }

    @Test fun undoAcrossManyRandomMoves_returnsToStart() {
        val rnd = java.util.Random(5)
        for (l in TestLayouts.all) {
            val g = Game.newGame(l, 1, rnd.nextLong())
            val start = g.snapshot().substringBefore("origin=")
            var moves = 0
            while (moves < 40 && !g.isWon && !g.isTrayFull) {
                val free = (0 until g.tileCount).filter { g.isFree(it) }
                g.onTapTile(free[rnd.nextInt(free.size)]); moves++
            }
            while (g.canUndo()) { g.undo(); g.checkInvariants() }
            assertEquals(start, g.snapshot().substringBefore("origin="))
        }
    }

    @Test fun hintPrefersTrayMateThenFreePair() {
        val g = Game.custom(spread(6), intArrayOf(4, 7, 7, 4, 9, 9))
        val h0 = g.hint()
        assertEquals(2, h0.positions.size)
        assertEquals(g.spriteAt(h0.positions[0]), g.spriteAt(h0.positions[1]))
        g.onTapTile(0)
        val h = g.hint()
        assertArrayEquals(intArrayOf(3), h.positions); assertEquals(0, h.traySlot)
    }

    @Test fun snapshotRoundTrip() {
        val rnd = java.util.Random(11)
        for (l in TestLayouts.all) {
            val g = Game.newGame(l, 17, rnd.nextLong())
            repeat(rnd.nextInt(12)) {
                val free = (0 until g.tileCount).filter { g.isFree(it) }
                if (!g.isTrayFull) g.onTapTile(free[rnd.nextInt(free.size)])
            }
            val snap = g.snapshot()
            val r = Game.restore(snap) { TestLayouts.byId(it) }
            assertNotNull(r)
            assertEquals(snap, r!!.snapshot())
            assertEquals(17, r.level)
            assertEquals(g.tray, r.tray)
            assertEquals(g.undoStack.size, r.undoStack.size)
            // both continue identically
            while (g.canUndo()) { g.undo(); r.undo() }
            assertEquals(g.snapshot(), r.snapshot())
        }
        assertEquals(null, Game.restore("garbage") { null })
        assertEquals(null, Game.restore("MMT3\nlevel=x") { TestLayouts.all.first() })
    }
}
