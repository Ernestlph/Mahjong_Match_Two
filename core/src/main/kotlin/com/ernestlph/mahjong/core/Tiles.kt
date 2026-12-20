package com.ernestlph.mahjong.core

/**
 * Tile faces.
 *
 * There are 42 distinct pictures ("sprites") but only 36 match classes: the four Flowers all
 * match each other, and so do the four Seasons.
 *
 * Sprite indices (also the atlas cell order produced by tools/build_atlas.py):
 *   0..8   Dots 1-9           (match classes 0..8)
 *   9..17  Bamboo 1-9         (match classes 9..17)
 *   18..26 Characters 1-9     (match classes 18..26)
 *   27..30 Winds E S W N      (match classes 27..30)
 *   31..33 Dragons Red Green White (match classes 31..33)
 *   34..37 Flowers plum orchid chrysanthemum bamboo (all match class 34)
 *   38..41 Seasons spring summer autumn winter      (all match class 35)
 *   42     the crimson tile back shown on face-down tiles (atlas only, never dealt)
 */
object Tiles {
    const val SPRITE_COUNT = 42
    /** Atlas cell of the face-down tile back. */
    const val BACK = 42
    /** Sprites per atlas state (42 faces + the back). */
    const val ATLAS_SPRITES = 43
    const val CLASS_COUNT = 36
    const val FLOWER_CLASS = 34
    const val SEASON_CLASS = 35
    const val FIRST_FLOWER = 34
    const val FIRST_SEASON = 38

    @JvmStatic
    fun matchClass(sprite: Int): Int = when {
        sprite < FIRST_FLOWER -> sprite
        sprite < FIRST_SEASON -> FLOWER_CLASS
        else -> SEASON_CLASS
    }

    /** The four sprites that make up one four-tile set of [matchClass]. */
    @JvmStatic
    fun spritesOfClass(matchClass: Int): IntArray = when (matchClass) {
        FLOWER_CLASS -> intArrayOf(34, 35, 36, 37)
        SEASON_CLASS -> intArrayOf(38, 39, 40, 41)
        else -> intArrayOf(matchClass, matchClass, matchClass, matchClass)
    }

    private val NAMES = arrayOf(
        "1 Dot", "2 Dots", "3 Dots", "4 Dots", "5 Dots", "6 Dots", "7 Dots", "8 Dots", "9 Dots",
        "1 Bamboo", "2 Bamboo", "3 Bamboo", "4 Bamboo", "5 Bamboo", "6 Bamboo", "7 Bamboo", "8 Bamboo", "9 Bamboo",
        "1 Wan", "2 Wan", "3 Wan", "4 Wan", "5 Wan", "6 Wan", "7 Wan", "8 Wan", "9 Wan",
        "East", "South", "West", "North", "Red Dragon", "Green Dragon", "White Dragon",
        "Plum", "Orchid", "Chrysanthemum", "Bamboo Flower", "Spring", "Summer", "Autumn", "Winter",
    )

    @JvmStatic
    fun name(sprite: Int): String = NAMES[sprite]

    /**
     * Builds the multiset of tiles (as sprites) for a board of [tileCount] tiles.
     *
     * Whole four-tile sets are used wherever possible; if [tileCount] % 4 == 2 one extra
     * two-tile pair is added. Classes are chosen at random, so small boards show a varied
     * subset of the 36 classes. Returned as a list of pairs, each pair a 2-element IntArray of
     * sprites that match each other.
     */
    @JvmStatic
    fun dealPairs(tileCount: Int, rnd: java.util.Random): MutableList<IntArray> {
        require(tileCount % 2 == 0 && tileCount > 0) { "tile count must be even: $tileCount" }
        val pairs = ArrayList<IntArray>(tileCount / 2)
        val fullSets = tileCount / 4
        val extraPair = tileCount % 4 == 2
        val classes = ArrayList<Int>()
        // Repeat the 36 classes as often as needed (boards above 144 tiles reuse classes).
        while (classes.size < fullSets + 1) {
            val round = (0 until CLASS_COUNT).toMutableList()
            round.shuffle(rnd)
            classes.addAll(round)
        }
        for (i in 0 until fullSets) {
            val s = spritesOfClass(classes[i]).toMutableList()
            s.shuffle(rnd)
            pairs.add(intArrayOf(s[0], s[1]))
            pairs.add(intArrayOf(s[2], s[3]))
        }
        if (extraPair) {
            val s = spritesOfClass(classes[fullSets]).toMutableList()
            s.shuffle(rnd)
            pairs.add(intArrayOf(s[0], s[1]))
        }
        pairs.shuffle(rnd)
        return pairs
    }
}
