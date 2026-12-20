package com.ernestlph.mahjong.core

import java.util.Random

/** Everything the UI needs to animate, in the order it happened. */
sealed class GameEvent {
    /** [tile] left board position [fromPos] and now sits in tray slot [traySlot]. */
    data class TilePicked(val tile: Int, val fromPos: Int, val traySlot: Int) : GameEvent()

    /** [tile] left [fromPos] and matched [partner], which was in tray slot [partnerSlot]. */
    data class PairMatched(val tile: Int, val fromPos: Int, val partner: Int, val partnerSlot: Int) : GameEvent()

    /**
     * The tile at [pos] turned over in place: face-up ([faceUp], a free face-down tile was tapped)
     * or back face-down (Undo of a flip). It stays on the board either way.
     */
    data class TileFlipped(val pos: Int, val sprite: Int, val faceUp: Boolean = true) : GameEvent()

    /** Tapped a tile that is not free; [blockers] are the live tiles in its way. */
    class BlockedTap(val pos: Int, val blockers: IntArray) : GameEvent()

    /** The tray holds [Game.TRAY_CAPACITY] unmatched tiles; the player needs a rescue. */
    data object TrayFull : GameEvent()

    data object LevelWon : GameEvent()

    /** Tiles put back on the board: parallel arrays of tile id and board position. */
    class UndoPerformed(val tiles: IntArray, val positions: IntArray, val fromTraySlot: Int) : GameEvent()

    /** Board positions (and optionally a tray slot) to glow. Empty positions = no move, try a shuffle. */
    class HintFound(val positions: IntArray, val traySlot: Int) : GameEvent()

    data object Shuffled : GameEvent()

    /** Tiles returned from the tray to the board, and whether a smart shuffle was also needed. */
    class Rescued(val tiles: IntArray, val positions: IntArray, val shuffled: Boolean) : GameEvent()
}

/**
 * One undoable move: a pick, a match (which swallows the partner's earlier pick so one Undo
 * restores both tiles) or a flip of a face-down tile ([isFlip]; the tile stays at [boardSlot]).
 */
class Move(
    val tile: Int,
    val boardSlot: Int,
    val wasMatch: Boolean,
    val partnerTile: Int,
    val partnerBoardSlot: Int,
    val trayIndexBefore: Int,
    val isFlip: Boolean = false,
) {
    val isPick: Boolean get() = !wasMatch && !isFlip
}

/**
 * Synchronous game state machine. Every call commits immediately and returns the events to
 * animate; the view never holds game truth.
 */
class Game private constructor(
    val layout: Layout,
    val geo: BoardGeometry,
    val level: Int,
    val seed: Long,
    /** tile id → sprite */
    val spriteOf: IntArray,
    /** board position → tile id, -1 when empty */
    val posTile: IntArray,
    /** tile id → the board position it last left (where Undo/Rescue puts it back) */
    val originOf: IntArray,
    val state: BoardState,
    /** tile id → still face-down (a "mystery" tile: one tap turns it over, the next takes it) */
    val faceDown: BooleanArray = BooleanArray(spriteOf.size),
) {
    companion object {
        const val TRAY_CAPACITY = 8
        const val TRAY_ROWS = 1
        const val RESCUE_RETURN = 3
        /** MMT3 changes position IDs and support geometry for shingled layouts. */
        private const val SNAPSHOT_VERSION = "MMT3"

        fun savedLevel(snapshot: String?): Int =
            snapshot?.lineSequence()?.firstOrNull { it.startsWith("level=") }
                ?.substringAfter('=')?.toIntOrNull()?.coerceAtLeast(1) ?: 1

        fun newGame(layout: Layout, level: Int, seed: Long, rule: FreeRule = FreeRule.CLASSIC, mystery: Boolean = true): Game {
            val geo = BoardGeometry(layout, rule)
            val rnd = Random(seed)
            val deal = Dealer.deal(geo, rnd)
            // tile ids equal their starting positions, so the per-position choice is per tile too
            val down = if (mystery) Dealer.chooseFaceDown(geo, level, rnd) else BooleanArray(geo.size)
            val g = Game(layout, geo, level, seed, deal.spriteAt.copyOf(), IntArray(geo.size) { it }, IntArray(geo.size) { -1 }, BoardState(geo), down)
            g.plan = deal.plan
            return g
        }

        /** A game with an explicit sprite per position (tests and tools). */
        fun custom(layout: Layout, spriteAt: IntArray, rule: FreeRule = FreeRule.CLASSIC, level: Int = 1, faceDownAt: IntArray = IntArray(0)): Game {
            val geo = BoardGeometry(layout, rule)
            require(spriteAt.size == geo.size)
            val down = BooleanArray(geo.size)
            for (p in faceDownAt) down[p] = true
            return Game(layout, geo, level, 0L, spriteAt.copyOf(), IntArray(geo.size) { it }, IntArray(geo.size) { -1 }, BoardState(geo), down)
        }

        /** Rebuilds a game from [snapshot]; [layoutById] resolves the layout id it names. */
        fun restore(snapshot: String, layoutById: (String) -> Layout?): Game? = runCatching {
            val f = HashMap<String, String>()
            val lines = snapshot.lines()
            if (lines.firstOrNull() != SNAPSHOT_VERSION) return null
            for (l in lines.drop(1)) if ('=' in l) f[l.substringBefore('=')] = l.substringAfter('=')
            val layout = layoutById(f.getValue("layout")) ?: return null
            val rule = FreeRule.valueOf(f.getValue("rule"))
            val geo = BoardGeometry(layout, rule)
            fun ints(k: String) = f.getValue(k).let { if (it.isEmpty()) IntArray(0) else it.split(',').map(String::toInt).toIntArray() }
            val sprites = ints("sprites")
            val posTile = ints("board")
            val origin = ints("origin")
            require(sprites.size == geo.size && posTile.size == geo.size && origin.size == geo.size)
            val st = BoardState(geo)
            for (p in 0 until geo.size) if (posTile[p] < 0) st.remove(p)
            val down = BooleanArray(geo.size)
            for (t in ints("down")) down[t] = true
            val g = Game(layout, geo, f.getValue("level").toInt(), f.getValue("seed").toLong(), sprites, posTile, origin, st, down)
            for (t in ints("tray")) g.tray.add(t)
            val undo = f["undo"].orEmpty()
            if (undo.isNotEmpty()) for (m in undo.split(';')) {
                val a = m.split(':').map(String::toInt)
                g.undoStack.add(Move(a[0], a[1], a[2] == 1, a[3], a[4], a[5], a[6] == 1))
            }
            g.checkInvariants()
            g
        }.getOrNull()
    }

    val tray = ArrayList<Int>(TRAY_CAPACITY)
    val undoStack = ArrayList<Move>()

    /** Last known winning line (from the deal, a shuffle or the solver). Informational. */
    var plan: IntArray = IntArray(0)
        private set

    val tileCount: Int get() = geo.size
    val boardCount: Int get() = state.aliveCount
    val isWon: Boolean get() = state.aliveCount == 0 && tray.isEmpty()
    val isTrayFull: Boolean get() = tray.size >= TRAY_CAPACITY

    fun classOfTile(t: Int) = Tiles.matchClass(spriteOf[t])
    fun spriteAt(pos: Int) = posTile[pos].let { if (it < 0) -1 else spriteOf[it] }
    fun isFree(pos: Int) = state.isFree(pos)
    fun isFaceDown(pos: Int) = posTile[pos].let { it >= 0 && faceDown[it] }
    /** What the player sees at [pos]: its face, [Tiles.BACK] while face-down, -1 when empty. */
    fun visibleSprite(pos: Int) = posTile[pos].let { if (it < 0) -1 else if (faceDown[it]) Tiles.BACK else spriteOf[it] }

    // ------------------------------------------------------------------ taps

    fun onTapTile(pos: Int): List<GameEvent> {
        if (pos < 0 || pos >= geo.size || posTile[pos] < 0) return emptyList()
        if (!state.isFree(pos)) return listOf(GameEvent.BlockedTap(pos, state.blockers(pos)))
        val t = posTile[pos]
        if (faceDown[t]) {
            // first tap on a free mystery tile only turns it over; it stays where it is
            faceDown[t] = false
            undoStack.add(Move(t, pos, false, -1, -1, -1, isFlip = true))
            return listOf(GameEvent.TileFlipped(pos, spriteOf[t], true))
        }
        val c = classOfTile(t)
        // A match resolves before the capacity check, so a matching tap always works.
        val k = tray.indexOfFirst { classOfTile(it) == c }
        if (k >= 0) {
            val partner = tray[k]
            takeFromBoard(pos)
            tray.removeAt(k)
            val pick = undoStack.indexOfLast { it.isPick && it.tile == partner }
            if (pick >= 0) undoStack.removeAt(pick)
            undoStack.add(Move(t, pos, true, partner, originOf[partner], k))
            val ev = ArrayList<GameEvent>(2)
            ev.add(GameEvent.PairMatched(t, pos, partner, k))
            if (isWon) ev.add(GameEvent.LevelWon)
            return ev
        }
        if (isTrayFull) return listOf(GameEvent.TrayFull)
        takeFromBoard(pos)
        tray.add(t)
        undoStack.add(Move(t, pos, false, -1, -1, tray.size - 1))
        val ev = ArrayList<GameEvent>(2)
        ev.add(GameEvent.TilePicked(t, pos, tray.size - 1))
        if (isTrayFull) ev.add(GameEvent.TrayFull)
        return ev
    }

    private fun takeFromBoard(pos: Int) {
        val t = posTile[pos]
        state.remove(pos)
        posTile[pos] = -1
        originOf[t] = pos
    }

    private fun putOnBoard(t: Int, pos: Int) {
        check(posTile[pos] < 0) { "position $pos is occupied" }
        state.restore(pos)
        posTile[pos] = t
    }

    // ------------------------------------------------------------------ boosters

    fun canUndo() = undoStack.isNotEmpty()

    fun undo(): List<GameEvent> {
        val m = undoStack.removeLastOrNull() ?: return emptyList()
        if (m.isFlip) {
            check(posTile[m.boardSlot] == m.tile && !faceDown[m.tile]) { "undo: flipped tile ${m.tile} is not face-up at ${m.boardSlot}" }
            faceDown[m.tile] = true
            return listOf(GameEvent.TileFlipped(m.boardSlot, spriteOf[m.tile], false))
        }
        return if (m.wasMatch) {
            putOnBoard(m.tile, m.boardSlot)
            putOnBoard(m.partnerTile, m.partnerBoardSlot)
            listOf(GameEvent.UndoPerformed(intArrayOf(m.tile, m.partnerTile), intArrayOf(m.boardSlot, m.partnerBoardSlot), -1))
        } else {
            val slot = tray.indexOf(m.tile)
            check(slot >= 0) { "undo: tile ${m.tile} is not in the tray" }
            tray.removeAt(slot)
            putOnBoard(m.tile, m.boardSlot)
            listOf(GameEvent.UndoPerformed(intArrayOf(m.tile), intArrayOf(m.boardSlot), slot))
        }
    }

    /**
     * Suggests a move using only what the player can see: a free face-up tile whose mate is
     * waiting in the tray, else a free face-up pair, else a free face-down tile to turn over,
     * else the first step of a solver line. Empty positions mean "shuffle".
     */
    fun hint(): GameEvent.HintFound {
        val free = IntArray(geo.size)
        val nf = state.freePositions(free)
        for (k in 0 until nf) {
            if (isFaceDown(free[k])) continue
            val c = classOfTile(posTile[free[k]])
            val slot = tray.indexOfFirst { classOfTile(it) == c }
            if (slot >= 0) return GameEvent.HintFound(intArrayOf(free[k]), slot)
        }
        val seen = IntArray(Tiles.CLASS_COUNT) { -1 }
        for (k in 0 until nf) {
            if (isFaceDown(free[k])) continue
            val c = classOfTile(posTile[free[k]])
            if (seen[c] >= 0) return GameEvent.HintFound(intArrayOf(seen[c], free[k]), -1)
            seen[c] = free[k]
        }
        for (k in 0 until nf) if (isFaceDown(free[k])) return GameEvent.HintFound(intArrayOf(free[k]), -1)
        val line = solve(budget = 8_000)
        if (line != null && line.isNotEmpty()) return GameEvent.HintFound(intArrayOf(line[0]), -1)
        return GameEvent.HintFound(IntArray(0), -1)
    }

    /** Smart shuffle of the board (tray kept, partners of tray tiles placed where they can be reached). */
    fun shuffle(rnd: Random = Random(seed xor System.nanoTime())): List<GameEvent> {
        if (state.aliveCount == 0) return emptyList()
        smartShuffle(rnd)
        return listOf(GameEvent.Shuffled)
    }

    private fun smartShuffle(rnd: Random) {
        plan = Dealer.smartShuffle(state, posTile, spriteOf, tray.toIntArray(), rnd)
        undoStack.clear() // board tiles moved; old undo positions no longer describe them
    }

    /**
     * Full-tray "Continue": the last [RESCUE_RETURN] tiles put in the tray go back to where they
     * came from, then a smart shuffle runs if the solver cannot find a winning line.
     */
    fun rescueContinue(rnd: Random = Random(seed xor System.nanoTime()), solverBudget: Int = 40_000): List<GameEvent> {
        val n = minOf(RESCUE_RETURN, tray.size)
        val tiles = IntArray(n)
        val positions = IntArray(n)
        for (i in 0 until n) {
            val t = tray.removeAt(tray.size - 1)
            val pos = originOf[t]
            putOnBoard(t, pos)
            val pick = undoStack.indexOfLast { it.isPick && it.tile == t }
            if (pick >= 0) undoStack.removeAt(pick)
            tiles[i] = t; positions[i] = pos
        }
        val line = if (solverBudget > 0) solve(solverBudget) else null
        val shuffled = line == null
        if (shuffled) smartShuffle(rnd) else plan = line!!
        return listOf(GameEvent.Rescued(tiles, positions, shuffled))
    }

    /** A winning tap order from the current state, or null if the solver did not find one. */
    fun solve(budget: Int = 40_000): IntArray? {
        val classAt = IntArray(geo.size) { if (posTile[it] < 0) -1 else classOfTile(posTile[it]) }
        return Solver.solve(state, classAt, IntArray(tray.size) { classOfTile(tray[it]) }, TRAY_CAPACITY, budget)
    }

    // ------------------------------------------------------------------ persistence

    fun snapshot(): String = buildString {
        append(SNAPSHOT_VERSION).append('\n')
        append("level=").append(level).append('\n')
        append("seed=").append(seed).append('\n')
        append("layout=").append(layout.id).append('\n')
        append("rule=").append(geo.rule.name).append('\n')
        append("sprites=").append(spriteOf.joinToString(",")).append('\n')
        append("board=").append(posTile.joinToString(",")).append('\n')
        append("origin=").append(originOf.joinToString(",")).append('\n')
        append("tray=").append(tray.joinToString(",")).append('\n')
        append("down=").append(faceDown.indices.filter { faceDown[it] }.joinToString(",")).append('\n')
        append("undo=").append(undoStack.joinToString(";") {
            "${it.tile}:${it.boardSlot}:${if (it.wasMatch) 1 else 0}:${it.partnerTile}:${it.partnerBoardSlot}:${it.trayIndexBefore}:${if (it.isFlip) 1 else 0}"
        }).append('\n')
    }

    /** Throws if the state is inconsistent (used by restore and by tests). */
    fun checkInvariants() {
        val seen = BooleanArray(geo.size)
        for (p in 0 until geo.size) {
            val t = posTile[p]
            check((t >= 0) == state.alive[p]) { "alive flag mismatch at $p" }
            if (t >= 0) { check(!seen[t]); seen[t] = true }
        }
        check(tray.size <= TRAY_CAPACITY)
        val classes = HashSet<Int>()
        for (t in tray) {
            check(!seen[t]) { "tile $t both on board and in tray" }
            seen[t] = true
            check(classes.add(classOfTile(t))) { "two tray tiles share a class" }
            check(posTile[originOf[t]] < 0) { "tray tile $t origin is occupied" }
            check(!faceDown[t]) { "tray tile $t is face-down" }
        }
        for (t in faceDown.indices) if (faceDown[t]) check(t !in tray && posTile.contains(t)) { "face-down tile $t is not on the board" }
        // Every tray tile must have an odd number of same-class tiles left on the board.
        val count = IntArray(Tiles.CLASS_COUNT)
        for (p in 0 until geo.size) if (posTile[p] >= 0) count[classOfTile(posTile[p])]++
        for (t in tray) check(count[classOfTile(t)] % 2 == 1) { "tray tile $t has no partner on the board" }
    }
}
