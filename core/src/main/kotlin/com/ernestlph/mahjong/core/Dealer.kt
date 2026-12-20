package com.ernestlph.mahjong.core

import java.util.Random

/**
 * Solution-first dealing.
 *
 * Both the initial deal and the shuffle work the same way: walk a legal removal order over the
 * *empty* geometry first (each step removes a position that is free at that moment), then pour
 * tile faces into that order so that consecutive positions hold matching tiles. Playing the
 * order back is then a winning line by construction, so every deal and every shuffle is
 * solvable. This is the classic "reverse-play" generator expressed forwards.
 */
object Dealer {
    /** Result of a deal: sprite for each position plus the winning tap order. */
    class Deal(val spriteAt: IntArray, val plan: IntArray)

    private const val STRICT_ATTEMPTS = 60

    /**
     * Deals [geo] so that it can be cleared by removing free *pairs* (both tiles free at the
     * same time), which also means it can be won with the tray never holding more than one tile.
     */
    fun deal(geo: BoardGeometry, rnd: Random): Deal {
        val order = removalOrder(BoardState(geo), IntArray(0), geo.size, rnd)
        val pairs = Tiles.dealPairs(geo.size, rnd)
        val spriteAt = IntArray(geo.size) { -1 }
        for (i in pairs.indices) {
            spriteAt[order[2 * i]] = pairs[i][0]
            spriteAt[order[2 * i + 1]] = pairs[i][1]
        }
        return Deal(spriteAt, order)
    }

    /**
     * Picks which positions start face-down ("mystery" tiles): about 14 % of the board on the
     * first level (4–6 tiles), rising gently to 22 % on later levels.
     *
     * A few of them are free from the start so the player meets one right away, but most of
     * the board's free tiles stay face-up; the rest are inner, covered or flanked positions,
     * spread out so no two face-down tiles touch on one layer where that can be avoided.
     * Face-down tiles never change solvability: any free tile can be flipped and then taken.
     */
    fun chooseFaceDown(geo: BoardGeometry, level: Int, rnd: Random): BooleanArray {
        val n = geo.size
        val down = BooleanArray(n)
        val frac = minOf(0.22, 0.135 + 0.006 * (level.coerceAtLeast(1) - 1))
        val want = (Math.round(n * frac).toInt() + rnd.nextInt(3) - 1).coerceIn(minOf(4, n / 4), n / 3)
        if (want <= 0) return down
        val st = BoardState(geo)
        val free = ArrayList<Int>()
        val inner = ArrayList<Int>()
        for (p in 0 until n) (if (st.isFree(p)) free else inner).add(p)
        free.shuffle(rnd); inner.shuffle(rnd)
        // free ones: about a quarter of the face-down set, never more than 35 % of the free tiles
        val wantFree = minOf(maxOf(1, Math.round(want * 0.25f)), free.size * 35 / 100).coerceAtLeast(if (free.size >= 3) 1 else 0)
        var placed = 0
        fun touches(p: Int): Boolean {
            for (q in 0 until n) if (down[q] && geo.z[q] == geo.z[p] &&
                Math.abs(geo.x[q] - geo.x[p]) <= 4 && Math.abs(geo.y[q] - geo.y[p]) <= 4) return true
            return false
        }
        fun fill(from: List<Int>, limit: Int, spread: Boolean): Int {
            var k = 0
            for (p in from) {
                if (k >= limit || placed >= want) break
                if (down[p] || (spread && touches(p))) continue
                down[p] = true; k++; placed++
            }
            return k
        }
        val gotFree = fill(free, wantFree, true)
        fill(free, wantFree - gotFree, false)
        fill(inner, want - placed, true)
        fill(inner, want - placed, false)
        return down
    }

    /**
     * Tray-aware smart shuffle.
     *
     * @param state current board occupancy (not modified)
     * @param posTile position → tile id (-1 = empty); rewritten in place with the new arrangement
     * @param spriteOf tile id → sprite
     * @param tray tile ids currently held in the tray (each a different match class)
     * @return the winning tap order (board positions) for the new arrangement
     *
     * Guarantees: exactly the same tiles stay on the board (only their positions change); for
     * every tray tile one board tile of its class is placed on a position that is free right
     * now or that the plan frees before anything else is added to the tray, so the tray only
     * ever shrinks until it is empty, and the rest are laid out as consecutive pairs.
     */
    fun smartShuffle(state: BoardState, posTile: IntArray, spriteOf: IntArray, tray: IntArray, rnd: Random): IntArray {
        val geo = state.geo
        val boardTiles = ArrayList<Int>()
        for (p in 0 until geo.size) if (state.alive[p]) boardTiles.add(posTile[p])
        boardTiles.shuffle(rnd)

        // 1. Choose one mate on the board for every tray tile.
        val mates = IntArray(tray.size)
        val used = HashSet<Int>()
        for ((i, t) in tray.withIndex()) {
            val c = Tiles.matchClass(spriteOf[t])
            val m = boardTiles.firstOrNull { it !in used && Tiles.matchClass(spriteOf[it]) == c }
                ?: error("tray tile $t (class $c) has no partner on the board")
            used.add(m); mates[i] = m
        }
        // 2. Pair the rest by class.
        val byClass = HashMap<Int, ArrayList<Int>>()
        for (t in boardTiles) if (t !in used) byClass.getOrPut(Tiles.matchClass(spriteOf[t])) { ArrayList() }.add(t)
        val pairs = ArrayList<IntArray>()
        for ((c, list) in byClass) {
            check(list.size % 2 == 0) { "class $c has an odd number of unpaired board tiles" }
            for (k in list.indices step 2) pairs.add(intArrayOf(list[k], list[k + 1]))
        }
        pairs.shuffle(rnd)

        // 3. Removal order: mates first (one at a time), then pairs.
        val order = removalOrder(state.copy(), mates, boardTiles.size, rnd)
        for (i in mates.indices) posTile[order[i]] = mates[i]
        for (i in pairs.indices) {
            posTile[order[mates.size + 2 * i]] = pairs[i][0]
            posTile[order[mates.size + 2 * i + 1]] = pairs[i][1]
        }
        return order
    }

    /**
     * A removal order over the live positions of [state]: first [singles].size single positions,
     * then pairs. Pairs are chosen as two simultaneously free positions when possible
     * (retrying a few random orders); otherwise the second tile of a pair may be one that only the
     * first one frees, which is still a win through the tray.
     */
    private fun removalOrder(state: BoardState, singles: IntArray, count: Int, rnd: Random): IntArray {
        val free = IntArray(state.geo.size)
        repeat(STRICT_ATTEMPTS) {
            tryOrder(state.copy(), singles.size, count, rnd, free, strict = true)?.let { return it }
        }
        return tryOrder(state.copy(), singles.size, count, rnd, free, strict = false)!!
    }

    private fun tryOrder(s: BoardState, singles: Int, count: Int, rnd: Random, free: IntArray, strict: Boolean): IntArray? {
        val order = IntArray(count)
        var n = 0
        while (n < count) {
            val single = n < singles
            var nf = s.freePositions(free)
            if (nf == 0) return null // cannot happen on a non-empty board, kept for safety
            if (!single && strict && nf < 2) return null
            val a = pickWeighted(s, free, nf, rnd)
            s.remove(a); order[n++] = a
            if (single) continue
            if (strict) {
                // second tile must have been free together with the first one
                var m = 0
                for (k in 0 until nf) if (free[k] != a) free[m++] = free[k]
                nf = m
            } else {
                nf = s.freePositions(free)
            }
            val b = pickWeighted(s, free, nf, rnd)
            s.remove(b); order[n++] = b
        }
        return order
    }

    /** Random choice biased toward high, heavily-blocking tiles, which keeps stacks from stranding. */
    private fun pickWeighted(s: BoardState, free: IntArray, n: Int, rnd: Random): Int {
        var total = 0
        val geo = s.geo
        for (k in 0 until n) total += weight(s, geo, free[k])
        var r = rnd.nextInt(total)
        for (k in 0 until n) {
            r -= weight(s, geo, free[k])
            if (r < 0) return free[k]
        }
        return free[n - 1]
    }

    private fun weight(s: BoardState, geo: BoardGeometry, p: Int) = 2 + 3 * geo.z[p] + s.blockingWeight(p)
}

/**
 * Depth-first solver for the tray game. Returns a tap order that clears the board without the
 * tray ever reaching [capacity] tiles, or null if none was found within [budget] node visits.
 */
object Solver {
    fun solve(
        state: BoardState,
        classAt: IntArray, // position → match class (-1 empty)
        trayClasses: IntArray,
        capacity: Int = Game.TRAY_CAPACITY,
        budget: Int = 40_000,
    ): IntArray? {
        val s = state.copy()
        var trayMask = 0L
        for (c in trayClasses) trayMask = trayMask or (1L shl c)
        val ctx = Ctx(s, classAt, capacity, budget)
        val path = IntArray(s.aliveCount)
        return if (ctx.dfs(trayMask, trayClasses.size, path, 0)) path else null
    }

    private class Ctx(val s: BoardState, val classAt: IntArray, val capacity: Int, var budget: Int) {
        val geo = s.geo
        val visited = HashSet<Long>()
        val zobrist = LongArray(geo.size) { splitmix(it.toLong() + 0x1234567L) }
        var hash = 0L

        init {
            for (p in 0 until geo.size) if (s.alive[p]) hash = hash xor zobrist[p]
        }

        fun dfs(trayMask: Long, traySize: Int, path: IntArray, depth: Int): Boolean {
            if (s.aliveCount == 0) return traySize == 0
            if (--budget < 0) return false
            if (!visited.add(hash xor (trayMask * -0x61c8864680b583ebL))) return false

            val free = IntArray(geo.size)
            val nf = s.freePositions(free)
            // Candidate moves, best first.
            // 1) a free tile whose mate is in the tray
            for (k in 0 until nf) {
                val p = free[k]
                val c = classAt[p]
                if (trayMask and (1L shl c) != 0L) {
                    if (step(p, trayMask xor (1L shl c), traySize - 1, path, depth)) return true
                    if (budget < 0) return false
                    return false // taking a free mate is (practically) always right; don't branch
                }
            }
            // 2) a free pair
            val order = sortedByWeight(free, nf)
            for (i in 0 until nf) {
                val a = order[i]
                for (j in i + 1 until nf) {
                    val b = order[j]
                    if (classAt[a] != classAt[b]) continue
                    if (traySize + 1 >= capacity) continue
                    remove(a); path[depth] = a
                    remove(b); path[depth + 1] = b
                    if (dfs(trayMask, traySize, path, depth + 2)) return true
                    restore(b); restore(a)
                    if (budget < 0) return false
                }
            }
            // 3) park a single tile in the tray
            if (traySize + 1 < capacity) {
                for (i in 0 until nf) {
                    val a = order[i]
                    val c = classAt[a]
                    if (step(a, trayMask or (1L shl c), traySize + 1, path, depth)) return true
                    if (budget < 0) return false
                }
            }
            return false
        }

        private fun step(p: Int, mask: Long, size: Int, path: IntArray, depth: Int): Boolean {
            remove(p); path[depth] = p
            if (dfs(mask, size, path, depth + 1)) return true
            restore(p)
            return false
        }

        private fun remove(p: Int) { s.remove(p); hash = hash xor zobrist[p] }
        private fun restore(p: Int) { s.restore(p); hash = hash xor zobrist[p] }

        private fun sortedByWeight(free: IntArray, n: Int): IntArray {
            val arr = free.copyOf(n).toTypedArray()
            arr.sortByDescending { 3 * geo.z[it] + s.blockingWeight(it) }
            return arr.toIntArray()
        }
    }

    internal fun splitmix(seed: Long): Long {
        var z = seed + -0x61c8864680b583ebL
        z = (z xor (z ushr 30)) * -0x40a7b892e31b1a47L
        z = (z xor (z ushr 27)) * -0x6b2fb644ecceee15L
        return z xor (z ushr 31)
    }
}
