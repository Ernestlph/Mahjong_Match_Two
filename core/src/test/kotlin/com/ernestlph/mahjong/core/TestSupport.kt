package com.ernestlph.mahjong.core

import java.io.File

object TestLayouts {
    val dir = File(System.getProperty("layoutsDir") ?: "../app/src/main/assets/layouts")

    val all: List<Layout> by lazy {
        val ids = File(dir, "index.txt").readLines().map { it.substringBefore('#').trim() }
            .filter { it.isNotEmpty() }.map { it.split(Regex("\\s+"))[0] }
        ids.map { byId(it)!! }
    }

    fun byId(id: String): Layout? = File(dir, "$id.txt").takeIf { it.exists() }?.let { Layout.parse(id, it.readText()) }

    fun progression() = Progression.parseIndex(File(dir, "index.txt").readText())

    /** Builds a layout from a list of (x, y, z) triples. */
    fun of(vararg xyz: Int, id: String = "test"): Layout {
        require(xyz.size % 3 == 0)
        val n = xyz.size / 3
        return Layout(id, id, IntArray(n) { xyz[3 * it] }, IntArray(n) { xyz[3 * it + 1] }, IntArray(n) { xyz[3 * it + 2] })
    }
}

/**
 * Plays [plan] through the game and returns true if it wins without ever filling the tray.
 * A face-down tile on the line takes two taps: the first turns it over, the second takes it.
 */
fun playPlan(g: Game, plan: IntArray): Boolean {
    for (p in plan) {
        var ev = g.onTapTile(p)
        if (ev.singleOrNull() is GameEvent.TileFlipped) {
            if (g.isFaceDown(p)) return false
            ev = g.onTapTile(p)
        }
        if (ev.isEmpty()) return false
        if (ev.any { it is GameEvent.BlockedTap || it is GameEvent.TrayFull }) return false
        g.checkInvariants()
    }
    return g.isWon
}
