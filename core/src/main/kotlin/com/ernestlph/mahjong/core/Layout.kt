package com.ernestlph.mahjong.core

/**
 * A board formation: tile positions on a quarter-tile integer grid.
 *
 * A tile at (x, y, z) occupies `[x, x+4) × [y, y+4)` on layer z; neighbouring tiles on
 * the same layer sit 4 units apart, and a 1-unit offset exposes a quarter of a tile.
 *
 * Text format (one file per layout in app/src/main/assets/layouts/):
 * ```
 * # comment
 * name: Pagoda
 * tiles:
 * 0 0 0
 * 4 0 0
 * ...
 * ```
 */
class Layout(val id: String, val name: String, val xs: IntArray, val ys: IntArray, val zs: IntArray) {
    val size: Int get() = xs.size

    init {
        require(xs.size == ys.size && ys.size == zs.size)
        require(size % 2 == 0) { "layout $id has odd tile count $size" }
    }

    /** Width in quarter-tile units (max x + 4), so tile columns = widthUnits / 4. */
    val widthUnits: Int get() = (xs.maxOrNull() ?: 0) + 4
    val heightUnits: Int get() = (ys.maxOrNull() ?: 0) + 4
    val layers: Int get() = (zs.maxOrNull() ?: 0) + 1

    companion object {
        fun parse(id: String, text: String): Layout {
            var name = id
            val xs = ArrayList<Int>()
            val ys = ArrayList<Int>()
            val zs = ArrayList<Int>()
            for (raw in text.lineSequence()) {
                val line = raw.substringBefore('#').trim()
                if (line.isEmpty()) continue
                if (line.startsWith("name:")) {
                    name = line.removePrefix("name:").trim(); continue
                }
                if (line.endsWith(":")) continue
                val parts = line.split(' ', ',', '\t').filter { it.isNotEmpty() }
                require(parts.size == 3) { "bad layout line in $id: '$raw'" }
                xs.add(parts[0].toInt()); ys.add(parts[1].toInt()); zs.add(parts[2].toInt())
            }
            return Layout(id, name, xs.toIntArray(), ys.toIntArray(), zs.toIntArray())
        }
    }
}

/**
 * Level → layout mapping.
 *
 * Index file lines: `<id> <tier>` where tier is starter / mid / full7 / full8.
 *  - Levels 1..5: starter formations in order (36–56 tiles, ≤ 6 columns).
 *  - Levels 6..20: mid formations (64–88 tiles, ≤ 7 columns), cycling.
 *  - Levels 21+: alternate full7 (88–108 tiles) and full8 (112–144 tiles) formations,
 *    with a lighter "breather" (a mid formation) every 4th level. Endless; each level has
 *    its own seed so repeats are dealt freshly.
 */
class Progression(private val tiers: Map<String, List<String>>) {
    private fun tier(name: String) = tiers[name].orEmpty().ifEmpty { tiers.values.first { it.isNotEmpty() } }

    fun layoutIdFor(level: Int): String {
        val l = level.coerceAtLeast(1)
        if (l <= 5) {
            val s = tier("starter"); return s[(l - 1) % s.size]
        }
        if (l <= 20) {
            val m = tier("mid"); return m[(l - 6) % m.size]
        }
        val k = l - 21
        if (k % 4 == 3) {
            val m = tier("mid"); return m[(k / 4 * 3 + 7) % m.size]
        }
        val heavyIndex = k - k / 4 // count of non-breather levels before this one
        return if (heavyIndex % 2 == 0) {
            val f = tier("full7"); f[(heavyIndex / 2) % f.size]
        } else {
            val f = tier("full8"); f[(heavyIndex / 2) % f.size]
        }
    }

    /** A deterministic per-level seed, so "Restart" re-deals the very same board. */
    fun seedFor(level: Int, generation: Int = 0): Long =
        (level.toLong() * 0x9E3779B97F4A7C15uL.toLong()) xor (generation.toLong() * 0xBF58476D1CE4E5B9uL.toLong()) xor 0x5DEECE66DL

    companion object {
        fun parseIndex(text: String): Progression {
            val map = LinkedHashMap<String, MutableList<String>>()
            for (raw in text.lineSequence()) {
                val line = raw.substringBefore('#').trim()
                if (line.isEmpty()) continue
                val (id, tier) = line.split(Regex("\\s+")).let { it[0] to it[1] }
                map.getOrPut(tier) { ArrayList() }.add(id)
            }
            return Progression(map)
        }
    }
}
