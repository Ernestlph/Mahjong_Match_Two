package com.ernestlph.mahjong.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random

/** Face-down "mystery" tiles: one tap turns a free one over in place, the next tap takes it. */
class FaceDownTest {
    /** [n] tiles far apart on one layer: every tile is free. */
    private fun spread(n: Int): Layout = TestLayouts.of(*IntArray(3 * n) { if (it % 3 == 0) (it / 3) * 8 else 0 })

    private inline fun <reified T> List<GameEvent>.one(): T = filterIsInstance<T>().single()

    private fun board(g: Game) = g.snapshot().substringBefore("origin=") + g.snapshot().substringAfter("tray=")

    @Test fun freeTap_flipsInPlace_thenSecondTapPicks() {
        val g = Game.custom(spread(4), intArrayOf(1, 2, 1, 2), faceDownAt = intArrayOf(0))
        assertTrue(g.isFaceDown(0))
        assertEquals(Tiles.BACK, g.visibleSprite(0))
        val f = g.onTapTile(0).single() as GameEvent.TileFlipped
        assertEquals(GameEvent.TileFlipped(0, 1, true), f)
        assertFalse(g.isFaceDown(0))
        assertEquals(1, g.visibleSprite(0))
        assertEquals("flip must not move the tile", 0, g.posTile[0])
        assertTrue("flip must not enter the tray", g.tray.isEmpty())
        assertTrue(g.canUndo())
        val pick = g.onTapTile(0).one<GameEvent.TilePicked>()
        assertEquals(0, pick.fromPos); assertEquals(0, pick.traySlot)
        assertEquals(listOf(0), g.tray)
        g.checkInvariants()
    }

    @Test fun blockedFaceDownTile_doesNotFlip() {
        val g = Game.custom(TestLayouts.of(0, 0, 0, 4, 0, 0, 8, 0, 0, 40, 0, 0), intArrayOf(1, 2, 1, 2), faceDownAt = intArrayOf(1))
        val b = g.onTapTile(1).one<GameEvent.BlockedTap>()
        assertArrayEquals(intArrayOf(0, 2), b.blockers.sortedArray())
        assertTrue(g.isFaceDown(1))
        assertFalse(g.canUndo())
        // covered tiles do not flip either
        val c = Game.custom(TestLayouts.of(0, 0, 0, 0, 0, 1), intArrayOf(5, 5), faceDownAt = intArrayOf(0, 1))
        assertTrue(c.onTapTile(0).single() is GameEvent.BlockedTap)
        assertTrue(c.isFaceDown(0))
        assertTrue(c.onTapTile(1).single() is GameEvent.TileFlipped)
    }

    @Test fun flipWorksEvenWithAFullTray() {
        val sprites = IntArray(18) { it % 9 }
        val g = Game.custom(spread(18), sprites, faceDownAt = intArrayOf(17))
        for (p in 0 until 8) g.onTapTile(p)
        assertTrue(g.isTrayFull)
        assertTrue(g.onTapTile(17).single() is GameEvent.TileFlipped)
        // the revealed tile (class 8) matches nothing in the tray (0..7) and is refused
        assertEquals(listOf<GameEvent>(GameEvent.TrayFull), g.onTapTile(17))
        g.checkInvariants()
    }

    @Test fun undo_reversesFlip_backToFaceDown() {
        val g = Game.custom(spread(4), intArrayOf(1, 2, 1, 2), faceDownAt = intArrayOf(0, 3))
        val start = board(g)
        g.onTapTile(0)
        val u = g.undo().single() as GameEvent.TileFlipped
        assertEquals(GameEvent.TileFlipped(0, 1, false), u)
        assertTrue(g.isFaceDown(0))
        assertFalse(g.canUndo())
        assertEquals(start, board(g))
        // flip + pick: Undo returns the tile face-up, a second Undo turns it face-down again
        g.onTapTile(0); g.onTapTile(0)
        assertTrue(g.undo().single() is GameEvent.UndoPerformed)
        assertFalse(g.isFaceDown(0)); assertEquals(0, g.posTile[0])
        assertTrue((g.undo().single() as GameEvent.TileFlipped).let { !it.faceUp })
        assertEquals(start, board(g))
        g.checkInvariants()
    }

    @Test fun undo_flipFlipMatch_unwindsInOrder() {
        val g = Game.custom(spread(4), intArrayOf(6, 6, 7, 7), faceDownAt = intArrayOf(0, 1))
        val start = board(g)
        g.onTapTile(0); g.onTapTile(0)        // flip, pick
        g.onTapTile(1)                        // flip
        assertTrue(g.onTapTile(1).single() is GameEvent.PairMatched)
        assertEquals(3, g.undoStack.size)     // flip 0, flip 1, match (pick 0 swallowed)
        val m = g.undo().one<GameEvent.UndoPerformed>()
        assertArrayEquals(intArrayOf(1, 0), m.positions)
        assertFalse(g.isFaceDown(0)); assertFalse(g.isFaceDown(1))
        assertTrue(g.tray.isEmpty())
        assertEquals(1, (g.undo().single() as GameEvent.TileFlipped).pos)
        assertEquals(0, (g.undo().single() as GameEvent.TileFlipped).pos)
        assertEquals(start, board(g))
        g.checkInvariants()
    }

    @Test fun hint_usesOnlyVisibleFaces_thenPointsAtAFaceDownTile() {
        // tray holds class 4; its free mate is face-down; a face-up 9/9 pair is free
        val g = Game.custom(spread(6), intArrayOf(4, 4, 9, 9, 4, 4), faceDownAt = intArrayOf(1, 4, 5))
        g.onTapTile(0)
        val h = g.hint()
        assertArrayEquals("must not reveal the hidden mate", intArrayOf(2, 3), h.positions.sortedArray())
        // only face-down tiles free and no visible match: point at a face-down tile
        val d = Game.custom(spread(4), intArrayOf(3, 8, 3, 8), faceDownAt = intArrayOf(0, 1, 2, 3))
        val hd = d.hint()
        assertEquals(1, hd.positions.size)
        assertTrue(d.isFaceDown(hd.positions[0]))
        assertEquals(-1, hd.traySlot)
        // after one visible tile goes to the tray, a revealed mate is hinted with its tray slot
        d.onTapTile(0); d.onTapTile(0); d.onTapTile(2)
        val hm = d.hint()
        assertArrayEquals(intArrayOf(2), hm.positions)
        assertEquals(0, hm.traySlot)
    }

    @Test fun newGames_haveGentleFaceDownCounts() {
        val prog = TestLayouts.progression()
        // Level 1: 4–6 mystery tiles, at least one free to try straight away, most free tiles face-up
        for (gen in 0 until 200) {
            val l = TestLayouts.byId(prog.layoutIdFor(1))!!
            val g = Game.newGame(l, 1, prog.seedFor(1, gen))
            val down = (0 until g.tileCount).count { g.isFaceDown(it) }
            assertTrue("level 1 has $down face-down tiles", down in 4..6)
            val free = (0 until g.tileCount).filter { g.isFree(it) }
            val freeDown = free.count { g.isFaceDown(it) }
            assertTrue("a face-down tile should be free on level 1", freeDown >= 1)
            assertTrue("plenty of free face-up tiles", free.size - freeDown >= 6)
        }
        // later levels: roughly 15–25 %
        for (level in listOf(25, 40, 60, 100)) {
            val l = TestLayouts.byId(prog.layoutIdFor(level))!!
            val g = Game.newGame(l, level, prog.seedFor(level))
            val frac = (0 until g.tileCount).count { g.isFaceDown(it) }.toDouble() / g.tileCount
            assertTrue("level $level: $frac", frac in 0.15..0.25)
        }
        // never more than a quarter on any formation and level
        val rnd = Random(9)
        for (l in TestLayouts.all) for (level in listOf(1, 5, 12, 30, 80)) {
            val g = Game.newGame(l, level, rnd.nextLong())
            val down = (0 until g.tileCount).count { g.isFaceDown(it) }
            assertTrue("${l.id} level $level: $down", down >= 4 && down <= g.tileCount / 4)
            val freeUp = (0 until g.tileCount).count { g.isFree(it) && !g.isFaceDown(it) }
            assertTrue("${l.id} level $level has only $freeUp free face-up tiles", freeUp >= 4)
        }
    }

    @Test fun snapshot_roundTripsFaceDownStateAndFlipMoves() {
        val rnd = Random(21)
        for (l in TestLayouts.all) {
            val g = Game.newGame(l, 9, rnd.nextLong())
            repeat(6 + rnd.nextInt(14)) {
                val free = (0 until g.tileCount).filter { g.isFree(it) }
                if (!g.isTrayFull && free.isNotEmpty()) g.onTapTile(free[rnd.nextInt(free.size)])
            }
            val snap = g.snapshot()
            val r = Game.restore(snap) { TestLayouts.byId(it) }
            assertNotNull(r)
            assertEquals(snap, r!!.snapshot())
            for (p in 0 until g.tileCount) assertEquals(g.isFaceDown(p), r.isFaceDown(p))
            assertEquals(g.undoStack.map { it.isFlip }, r.undoStack.map { it.isFlip })
            while (g.canUndo()) { g.undo(); r.undo(); r.checkInvariants() }
            assertEquals(g.snapshot(), r.snapshot())
        }
        // a flip is the last move: it survives a save and can be undone afterwards
        val g = Game.custom(spread(2), intArrayOf(3, 3), level = 13, faceDownAt = intArrayOf(0, 1))
        g.onTapTile(1)
        val r = Game.restore(g.snapshot()) { if (it == "test") spread(2) else null }!!
        assertFalse(r.isFaceDown(1)); assertTrue(r.isFaceDown(0))
        assertEquals(GameEvent.TileFlipped(1, 3, false), r.undo().single())
        // older snapshot formats start a fresh game instead
        val old = g.snapshot().replaceFirst("MMT3", "MMT2")
        assertEquals(g.level, Game.savedLevel(old))
        assertNull(Game.restore(old) { spread(2) })
    }

    @Test fun shuffleAndRescue_keepFaceDownTilesAndStaySolvable() {
        val rnd = Random(606)
        val layouts = TestLayouts.all
        var rescues = 0
        var shuffles = 0
        while (rescues < 400 || shuffles < 400) {
            val g = Game.newGame(layouts[rnd.nextInt(layouts.size)], 1 + rnd.nextInt(60), rnd.nextLong())
            // play badly, flipping as we go
            var guard = 0
            val stopAt = rnd.nextInt(9)
            while (!g.isTrayFull && !g.isWon && g.tray.size < stopAt + 1 && guard++ < 400) {
                val free = (0 until g.tileCount).filter { g.isFree(it) }
                val trayClasses = g.tray.map { g.classOfTile(it) }.toSet()
                val nm = free.filter { g.classOfTile(g.posTile[it]) !in trayClasses }.ifEmpty { free }
                g.onTapTile(nm[rnd.nextInt(nm.size)])
            }
            if (g.isWon) continue
            val downBefore = g.faceDown.indices.filter { g.faceDown[it] }.toSet()
            if (g.isTrayFull) {
                val ev = g.rescueContinue(Random(rnd.nextLong()), if (rnd.nextBoolean()) 0 else 20_000).single() as GameEvent.Rescued
                for (t in ev.tiles) assertFalse("returned tiles come back face-up", g.faceDown[t])
                rescues++
            } else {
                g.shuffle(Random(rnd.nextLong()))
                shuffles++
            }
            g.checkInvariants()
            assertEquals("face-down tiles keep their state", downBefore, g.faceDown.indices.filter { g.faceDown[it] }.toSet())
            for (t in downBefore) assertTrue(g.posTile.contains(t))
            val copy = Game.restore(g.snapshot()) { id -> TestLayouts.byId(id) }!!
            assertTrue("no winning line after rescue/shuffle", playPlan(copy, g.plan))
        }
        println("face-down rescue checks: $rescues, shuffle checks: $shuffles")
    }

    @Test fun everyDealWithMysteryTiles_isWonByItsPlan() {
        val prog = TestLayouts.progression()
        var n = 0
        for (level in 1..120) for (gen in 0 until 12) {
            val g = Game.newGame(TestLayouts.byId(prog.layoutIdFor(level))!!, level, prog.seedFor(level, gen))
            assertTrue("level $level gen $gen", playPlan(g, g.plan.copyOf()))
            n++
        }
        println("mystery deals won by plan: $n")
    }
}
