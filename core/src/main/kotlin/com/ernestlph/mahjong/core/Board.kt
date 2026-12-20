package com.ernestlph.mahjong.core

enum class FreeRule {
    /**
     * Classic rule: a tile is free when no tile on a higher layer overlaps it
     * (|dx| < 4 && |dy| < 4) AND its left side (same z, dx == -4, |dy| < 4) or its right side
     * (same z, dx == +4, |dy| < 4) is completely open.
     */
    CLASSIC,

    /** Only vertical cover matters. */
    TOP_ONLY,
}

/**
 * Immutable geometry of a layout: struct-of-arrays positions, precomputed adjacency in CSR
 * form (so a free check is O(1) using live counters in [BoardState]) and the painter's order.
 */
class BoardGeometry(val layout: Layout, val rule: FreeRule = FreeRule.CLASSIC) {
    val size = layout.size
    val x: IntArray = layout.xs
    val y: IntArray = layout.ys
    val z: IntArray = layout.zs

    // CSR adjacency. coveredBy[i] = higher tiles overlapping i; covers[j] = tiles that j covers.
    val coveredByStart: IntArray
    val coveredBy: IntArray
    val coversStart: IntArray
    val covers: IntArray
    // left[i] = same-layer tiles directly left of i; right[i] = directly right of i.
    val leftStart: IntArray
    val left: IntArray
    val rightStart: IntArray
    val right: IntArray

    /** Painter's order: z ascending, then x + y ascending, then x ascending. */
    val drawOrder: IntArray

    init {
        val cb = Array(size) { ArrayList<Int>(4) }
        val cv = Array(size) { ArrayList<Int>(4) }
        val lf = Array(size) { ArrayList<Int>(2) }
        val rt = Array(size) { ArrayList<Int>(2) }
        for (i in 0 until size) for (j in 0 until size) {
            if (i == j) continue
            val dx = x[j] - x[i]
            val dy = y[j] - y[i]
            if (z[j] > z[i]) {
                if (dx > -4 && dx < 4 && dy > -4 && dy < 4) { cb[i].add(j); cv[j].add(i) }
            } else if (z[j] == z[i]) {
                require(!(dx > -4 && dx < 4 && dy > -4 && dy < 4)) {
                    "layout ${layout.id}: tiles $i and $j overlap on layer ${z[i]}"
                }
                if (dy > -4 && dy < 4) {
                    if (dx == -4) lf[i].add(j)
                    if (dx == 4) rt[i].add(j)
                }
            }
        }
        fun csr(a: Array<ArrayList<Int>>): Pair<IntArray, IntArray> {
            val start = IntArray(size + 1)
            for (i in 0 until size) start[i + 1] = start[i] + a[i].size
            val flat = IntArray(start[size])
            for (i in 0 until size) for ((k, v) in a[i].withIndex()) flat[start[i] + k] = v
            return start to flat
        }
        csr(cb).let { coveredByStart = it.first; coveredBy = it.second }
        csr(cv).let { coversStart = it.first; covers = it.second }
        csr(lf).let { leftStart = it.first; left = it.second }
        csr(rt).let { rightStart = it.first; right = it.second }
        drawOrder = (0 until size).sortedWith(
            compareBy<Int>({ z[it] }, { x[it] + y[it] }, { x[it] })
        ).toIntArray()
    }
}

/** Live occupancy with O(1) free checks. Cheap to copy for solvers. */
class BoardState private constructor(
    val geo: BoardGeometry,
    val alive: BooleanArray,
    private val coverCount: IntArray,
    private val leftCount: IntArray,
    private val rightCount: IntArray,
    aliveCount: Int,
) {
    var aliveCount: Int = aliveCount
        private set

    constructor(geo: BoardGeometry) : this(
        geo, BooleanArray(geo.size) { true },
        IntArray(geo.size) { geo.coveredByStart[it + 1] - geo.coveredByStart[it] },
        IntArray(geo.size) { geo.leftStart[it + 1] - geo.leftStart[it] },
        IntArray(geo.size) { geo.rightStart[it + 1] - geo.rightStart[it] },
        geo.size,
    )

    fun copy() = BoardState(geo, alive.copyOf(), coverCount.copyOf(), leftCount.copyOf(), rightCount.copyOf(), aliveCount)

    fun isFree(p: Int): Boolean {
        if (!alive[p] || coverCount[p] != 0) return false
        return geo.rule == FreeRule.TOP_ONLY || leftCount[p] == 0 || rightCount[p] == 0
    }

    fun remove(p: Int) {
        check(alive[p]) { "position $p already empty" }
        alive[p] = false
        aliveCount--
        val g = geo
        for (k in g.coversStart[p] until g.coversStart[p + 1]) coverCount[g.covers[k]]--
        // p is the left neighbour of everything on its right, and vice versa.
        for (k in g.rightStart[p] until g.rightStart[p + 1]) leftCount[g.right[k]]--
        for (k in g.leftStart[p] until g.leftStart[p + 1]) rightCount[g.left[k]]--
    }

    fun restore(p: Int) {
        check(!alive[p]) { "position $p already occupied" }
        alive[p] = true
        aliveCount++
        val g = geo
        for (k in g.coversStart[p] until g.coversStart[p + 1]) coverCount[g.covers[k]]++
        for (k in g.rightStart[p] until g.rightStart[p + 1]) leftCount[g.right[k]]++
        for (k in g.leftStart[p] until g.leftStart[p + 1]) rightCount[g.left[k]]++
    }

    /**
     * Live tiles that keep [p] from being free: its live cover tiles if it is covered,
     * otherwise its live left and right neighbours. Empty when [p] is free.
     */
    fun blockers(p: Int): IntArray {
        if (!alive[p] || isFree(p)) return IntArray(0)
        val g = geo
        val out = ArrayList<Int>()
        if (coverCount[p] > 0) {
            for (k in g.coveredByStart[p] until g.coveredByStart[p + 1]) if (alive[g.coveredBy[k]]) out.add(g.coveredBy[k])
        } else {
            for (k in g.leftStart[p] until g.leftStart[p + 1]) if (alive[g.left[k]]) out.add(g.left[k])
            for (k in g.rightStart[p] until g.rightStart[p + 1]) if (alive[g.right[k]]) out.add(g.right[k])
        }
        return out.toIntArray()
    }

    fun freePositions(out: IntArray): Int {
        var n = 0
        for (p in 0 until geo.size) if (isFree(p)) out[n++] = p
        return n
    }

    /** Number of live tiles directly blocked by [p] (covered by it or beside it). */
    fun blockingWeight(p: Int): Int {
        val g = geo
        var w = 0
        for (k in g.coversStart[p] until g.coversStart[p + 1]) if (alive[g.covers[k]]) w += 2
        for (k in g.rightStart[p] until g.rightStart[p + 1]) if (alive[g.right[k]]) w++
        for (k in g.leftStart[p] until g.leftStart[p + 1]) if (alive[g.left[k]]) w++
        return w
    }
}
