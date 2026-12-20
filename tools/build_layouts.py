#!/usr/bin/env python3
"""Generates the portrait board formations in app/src/main/assets/layouts/.

Coordinates are on a quarter-tile grid: a tile at (x, y, z) covers [x,x+4), [y,y+4) on
layer z. Every formation is validated here:
  * no two tiles overlap on one layer,
  * every raised tile rests at least halfway on tiles one layer below,
  * the tile count is even (and a multiple of 4 wherever possible),
  * the outline is sculpted (the base layer never fills its bounding box),
  * the formation fits the on-screen board area at its tier's tile size (see screen metrics below, kept in
    step with GameView's metrics), so tiles never render narrower than 43 dp.

Run:  python3 tools/build_layouts.py
"""
import os
import sys

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
OUT = os.path.join(ROOT, "app", "src", "main", "assets", "layouts")

# --- Screen metrics (dp), mirrored in GameView.kt ---------------------------------------
BOARD_W = 356.0        # 360 dp screen minus 2 dp side margins
BOARD_H = 528.0        # space between the tray and the booster bar on a 360x800 dp screen
ASPECT = 1.18          # face height / face width
DEPTH = 0.11           # 3D side depth as a fraction of face width (ivory bevel + red rim)
ZSHIFT = 0.08          # per-layer up-left shift as a fraction of face width
TIER_W = {"starter": 55, "mid": 49, "full7": 49, "full8": 43}   # face width in dp per tier
TIER_TILES = {"starter": (36, 56), "mid": (64, 88), "full7": (88, 108), "full8": (112, 144)}
TIER_COLS = {"starter": 6, "mid": 7, "full7": 7, "full8": 8}


def rows_centered(cx, y0, widths, z, dy=2):
    """One row per width, each centred on half-unit cx."""
    out = []
    for r, w in enumerate(widths):
        for i in range(w):
            out.append((cx - w + 2 * i, y0 + dy * r, z))
    return out


def mirror_x(tiles, width_units):
    return [(width_units - 2 - x, y, z) for (x, y, z) in tiles]


def uniq(tiles):
    seen, out = set(), []
    for t in tiles:
        if t not in seen:
            seen.add(t)
            out.append(t)
    return out


LAYOUTS = []  # (id, name, tier, tiles)


def add(lid, name, tier, *parts, offsets):
    # Draft silhouettes on a half-tile grid. Slide each raised layer by its
    # (dx, dy) in quarter tiles, optionally mirrored inward for paired wings.
    tiles = []
    center = TIER_COLS[tier] * 2 - 2
    for x, y, z in uniq([t for p in parts for t in p]):
        x, y = 2 * x, 2 * y
        if z:
            dx, dy, *mirror = offsets[z - 1]
            if mirror and mirror[0]:
                dx *= (x < center) - (x > center)
            x, y = x + dx, y + dy
        tiles.append((x, y, z))
    LAYOUTS.append((lid, name, tier, tiles))


def grid(z, rows, x0=0, y0=0):
    """One layer drawn as text: each character is one tile column ('#' = tile), each string one
    tile row. (x0, y0) shift the whole picture in half-tile units, so a layer can sit half a tile
    over the one below."""
    return [(x0 + 2 * i, y0 + 2 * j, z) for j, row in enumerate(rows) for i, ch in enumerate(row) if ch == "#"]


def pts(z, *xy):
    return [(xy[k], xy[k + 1], z) for k in range(0, len(xy), 2)]


def sym(tiles, width_units):
    """Tiles plus their left-right mirror image."""
    return tiles + mirror_x(tiles, width_units)


# Every formation has a sculpted outline (no plain rectangles) and its own stacking profile.
# Widths in half units: 6 columns = 12, 7 columns = 14, 8 columns = 16.

# ---------------------------------------------------------------- Starter (6 columns)
# Level 1: two raised wings either side of a slender body, notched where the wings meet.
add("s1_butterfly", "Butterfly Wings", "starter",
    sym(grid(0, ["##", "##"]) + grid(0, ["##"], 1, 4)
        + grid(0, ["##"], 1, 8) + grid(0, ["##"], 0, 10), 12),
    grid(0, ["#"] * 6, 5, 2),
    sym(pts(1, 1, 1, 1, 3, 1, 9), 12),
    sym(pts(2, 2, 1, 2, 9), 12), offsets=[(0, -1), (0, -1)])
add("s2_diamond", "Stepped Diamond", "starter",
    rows_centered(6, 0, [2, 4, 6, 6, 6, 4, 2], 0),
    rows_centered(6, 3, [2, 4, 4, 2], 1),
    rows_centered(6, 6, [2], 2), offsets=[(2, 0), (1, 1)])
add("s3_temple_cross", "Temple Cross", "starter",
    grid(0, ["..##..", "..##..", "######", "######", "######", "..##..", "..##.."]),
    grid(1, ["##"] * 6, 4, 1),
    sym(pts(1, 0, 5, 2, 5, 0, 7, 2, 7), 12),
    pts(2, 5, 4, 5, 8), offsets=[(0, 1), (0, 2)])
add("s4_twin_pagodas", "Twin Pagodas", "starter",
    sym(pts(0, 1, 0) + grid(0, ["##"] * 5, 0, 2), 12),
    grid(0, ["######"], 0, 12),
    pts(0, 5, 4, 5, 6, 5, 8),
    sym(pts(1, 1, 3, 1, 5, 1, 7, 1, 9), 12), pts(1, 5, 5, 5, 7),
    sym(pts(2, 1, 4, 1, 6, 1, 8), 12),
    sym(pts(3, 1, 5, 1, 7), 12),
    sym(pts(4, 1, 6), 12),
    pts(2, 5, 6), offsets=[(0, 0), (1, 0, True), (2, 0, True), (3, 0, True)])
add("s5_lantern", "Lantern", "starter",
    grid(0, [".####.", "######", ".####.", "..##..", ".####.", "######", ".####."]),
    rows_centered(6, 1, [3, 3], 1), rows_centered(6, 5, [2, 2], 1), rows_centered(6, 9, [3, 3], 1),
    rows_centered(6, 2, [2], 2), rows_centered(6, 6, [2], 2), rows_centered(6, 10, [2], 2),
    pts(3, 5, 2, 5, 10), pts(4, 5, 2, 5, 10), offsets=[(0, 0), (-1, 0), (0, -1), (1, -2)])

# ---------------------------------------------------------------- Mid (7 columns)
add("m1_diamond", "Diamond", "mid",
    rows_centered(7, 0, [1, 3, 5, 7, 7, 5, 3, 1], 0),
    rows_centered(7, 2, [1, 3, 5, 5, 3, 1], 1),
    rows_centered(7, 4, [1, 3, 3, 1], 2),
    rows_centered(7, 6, [3, 3], 3), offsets=[(-1, 0), (-2, 0), (-3, 0)])
add("m2_twin_pillars", "Twin Pillars", "mid",
    sym(grid(0, ["###"]) + grid(0, ["##"] * 6, 1, 2) + grid(0, ["###"], 0, 14), 14),
    grid(0, ["#"] * 4, 6, 4),
    sym(pts(1, 1, 0, 3, 0, 1, 14, 3, 14) + grid(1, ["#"] * 5, 2, 3), 14),
    pts(1, 6, 6, 6, 8),
    sym(pts(2, 2, 0, 2, 14) + grid(2, ["#"] * 4, 2, 4), 14), offsets=[(0, 0), (1, 0, True)])
add("m3_crossed_bridges", "Crossed Bridges", "mid",
    grid(0, [".##.##.", ".##.##.", "#######", "#######", ".##.##.", "#######", "#######", ".##.##.", ".##.##."]),
    pts(0, 6, 8),
    grid(1, ["#"] * 8, 3, 1), grid(1, ["#"] * 8, 9, 1),
    grid(1, ["######"], 1, 5), grid(1, ["######"], 1, 11),
    pts(1, 6, 8),
    pts(2, 3, 5, 9, 5, 3, 11, 9, 11), offsets=[(0, 0), (1, -1, True)])
add("m4_crescent_arch", "Crescent Arch", "mid",
    grid(0, [".#####.", "#######", "#######", "##...##", "##...##", "##...##", "##...##", "##...##", "###.###"]),
    grid(1, ["####"], 3, 1), grid(1, ["######"], 1, 3),
    sym(grid(1, ["#"] * 6, 1, 5), 14),
    grid(2, ["###"], 4, 2),
    sym(grid(2, ["#"] * 3, 1, 8), 14),
    pts(3, 5, 2, 7, 2), offsets=[(0, 0), (1, 0), (0, -1)])
add("m5_lotus", "Lotus Blossom", "mid",
    grid(0, ["##...##", "###.###", ".#####.", "#######", "#######", "#######", ".#####.", "###.###", "##...##"]),
    grid(1, ["#####"], 2, 5), grid(1, ["######"], 1, 7), grid(1, ["######"], 1, 9), grid(1, ["#####"], 2, 11),
    sym(pts(1, 1, 1, 1, 15), 14),
    grid(2, ["####"], 3, 8),
    pts(3, 6, 8), offsets=[(0, 0), (-1, 0), (-2, -1)])
add("m6_crown", "Crown", "mid",
    grid(0, ["#..#..#", "##.#.##", "#######", "#######", "#######", "#######", "#######", ".#####."]),
    grid(1, ["#######"], 0, 4), grid(1, ["#######"], 0, 10),
    sym(pts(1, 0, 6, 0, 8, 0, 0, 0, 2), 14), pts(1, 6, 0, 6, 2),
    sym(pts(2, 4, 4), 14), pts(2, 6, 0, 6, 2, 6, 10),
    pts(3, 6, 0), offsets=[(0, 1), (-1, 2), (-2, 3)])
add("m7_stepped_pagoda", "Stepped Pagoda", "mid",
    grid(0, ["..###..", ".#####.", "#######", ".#####.", "#######", "#######", "##.#.##"]),
    grid(1, ["##"], 5, 1), grid(1, ["####"], 3, 3), grid(1, ["####"], 3, 5), grid(1, ["#####"], 2, 7),
    grid(1, ["######"], 1, 9),
    pts(2, 6, 2), grid(2, ["###"], 4, 4), grid(2, ["#####"], 2, 8),
    pts(3, 6, 3), grid(3, ["####"], 3, 8),
    pts(4, 4, 8, 8, 8), offsets=[(0, 0), (1, 0), (0, -1), (-1, -2)])

# ---------------------------------------------------------------- Full, 7 columns
add("f7_great_arch", "Great Arch", "full7",
    grid(0, ["..###..", ".#####.", "#######", "#######", "###.###", "##...##", "##...##", "##...##", "###.###"]),
    grid(1, ["###"], 4, 1), grid(1, ["#####"], 2, 3), grid(1, ["######"], 1, 5),
    sym(grid(1, ["##", "#", "#", "#", "#"], 1, 7), 14),
    grid(2, ["##"], 5, 2), grid(2, ["####"], 3, 4),
    sym(grid(2, ["#", "#", "#", "#"], 1, 8), 14),
    grid(3, ["###"], 4, 4), sym(grid(3, ["#", "#"], 1, 10), 14),
    pts(4, 6, 4), offsets=[(0, 0), (1, 0), (2, -1), (0, -2)])
add("f7_twin_temples", "Twin Temples", "full7",
    sym(grid(0, ["##", "###", "###", "###", "###", "###", "###", "###", "##"]), 14),
    grid(0, ["#", "#", "#"], 6, 6),
    sym(grid(1, ["##", "##", "##", "##", "##", "##", "##"], 1, 2), 14),
    pts(1, 6, 7, 6, 9),
    sym(grid(2, ["#", "#", "#", "#", "#"], 2, 4), 14),
    pts(2, 6, 8),
    sym(grid(3, ["#", "#", "#"], 2, 6), 14), offsets=[(0, -1), (1, -2, True), (2, -3, True)])
add("f7_hourglass_palace", "Hourglass Palace", "full7",
    grid(0, ["#######", "#######", ".#####.", "..###..", "...#...", "..###..", ".#####.", "#######", "#######"]),
    grid(1, ["######"], 1, 1), grid(1, ["#####"], 2, 3), grid(1, ["###"], 4, 5), pts(1, 6, 7, 6, 9),
    grid(1, ["###"], 4, 11), grid(1, ["#####"], 2, 13), grid(1, ["######"], 1, 15),
    grid(2, ["#####"], 2, 2), grid(2, ["###"], 4, 4), pts(2, 6, 8), grid(2, ["###"], 4, 12),
    grid(2, ["#####"], 2, 14),
    grid(3, ["###"], 4, 3), grid(3, ["###"], 4, 13),
    pts(4, 5, 3, 7, 3, 5, 13, 7, 13), offsets=[(0, 0), (1, 0), (2, 0), (3, -1)])

# ---------------------------------------------------------------- Full, 8 columns
add("f8_turtle", "Dragon Turtle", "full8",
    grid(0, ["...##...", "#.####.#", "########", ".######.", ".######.", ".######.", ".######.", "########",
             "#.####.#", "...##..."]),
    grid(1, ["####"], 4, 3), grid(1, ["######"] * 5, 2, 5), grid(1, ["####"], 4, 15),
    sym(pts(1, 0, 2, 0, 16), 16),
    grid(2, ["#####"] * 4, 3, 6),
    pts(1, 7, 1),
    grid(3, ["###"] * 3, 5, 7),
    grid(4, ["##"], 6, 9), offsets=[(0, 0), (-1, 0), (-2, 0), (-3, -1)])
add("f8_butterfly", "Grand Butterfly", "full8",
    sym(grid(0, ["###", "###", "###", "###", ".##", ".##", "###", "###", "###", "##."]), 16),
    grid(0, ["#"] * 8, 7, 2),
    sym(grid(1, ["##", "##", "##"], 1, 1) + pts(1, 3, 7, 3, 9, 3, 11) + grid(1, ["##", "##"], 1, 13) + pts(1, 1, 17), 16),
    grid(1, ["#"] * 6, 7, 4),
    sym(grid(2, ["#", "#"], 2, 2) + pts(2, 3, 8, 3, 10) + grid(2, ["#"], 2, 14), 16),
    grid(2, ["#"] * 3, 7, 6),
    sym(pts(3, 2, 3, 3, 9), 16), pts(3, 7, 8), offsets=[(0, 0), (1, 0, True), (2, -1, True)])
add("f8_star_fortress", "Star Fortress", "full8",
    grid(0, ["##.##.##", "########", ".######.", ".######.", "########", "########", ".######.", ".######.",
             "########", "##.##.##"]),
    sym(grid(1, ["##", "##"], 0, 0) + grid(1, ["##", "##"], 0, 16), 16),
    grid(1, ["####"] * 4, 4, 5),
    grid(1, ["##"], 6, 2), grid(1, ["##"], 6, 15),
    sym(grid(2, ["#"], 1, 1) + grid(2, ["#"], 1, 17), 16),
    grid(2, ["###"] * 3, 5, 6),
    grid(3, ["##"] * 2, 6, 7),
    grid(4, ["#"], 7, 8), offsets=[(0, 0), (-1, 0), (-2, 0), (-3, 0)])
add("f8_imperial_pyramid", "Imperial Pyramid", "full8",
    grid(0, ["..####..", ".######.", "########", "########", "#.####.#", "#.####.#", "########", "########",
             ".######.", "..####.."]),
    grid(1, ["######"], 2, 3), grid(1, ["#######"], 1, 5), grid(1, ["####"] * 3, 4, 7), grid(1, ["#######"], 1, 13),
    grid(1, ["######"], 2, 15),
    grid(2, ["#####"], 3, 4), grid(2, ["####"] * 4, 4, 6), grid(2, ["#####"], 3, 14),
    grid(3, ["###"], 5, 5), grid(3, ["##"], 6, 9), grid(3, ["###"], 5, 13),
    pts(4, 7, 5, 7, 13), offsets=[(0, 0), (1, 0), (2, 0), (3, -1)])


def silhouette_is_rect(tiles):
    """True when the base layer fills its bounding box completely (a plain rectangle)."""
    base = [(x, y) for x, y, z in tiles if z == 0]
    cells = {(x + i, y + j) for x, y in base for i in range(4) for j in range(4)}
    xs = [c[0] for c in cells]
    ys = [c[1] for c in cells]
    return len(cells) == (max(xs) - min(xs) + 1) * (max(ys) - min(ys) + 1)


def render(tiles):
    """Top-down view at quarter-tile resolution: the height of the highest tile over each quarter cell."""
    w = max(x for x, _, _ in tiles) + 4
    h = max(y for _, y, _ in tiles) + 4
    top = [[-1] * w for _ in range(h)]
    for x, y, z in tiles:
        for i in range(4):
            for j in range(4):
                top[y + j][x + i] = max(top[y + j][x + i], z)
    return "\n".join("    " + "".join("." if v < 0 else str(v) for v in row) for row in top)


def check(lid, tier, tiles):
    errs = []
    for a in tiles:
        for b in tiles:
            if a < b and a[2] == b[2] and abs(a[0] - b[0]) < 4 and abs(a[1] - b[1]) < 4:
                errs.append(f"overlap {a} {b}")
    for (x, y, z) in tiles:
        if z == 0:
            continue
        # No overlaps on a layer, so the contact areas are disjoint.
        support = sum(max(0, 4 - abs(x - u)) * max(0, 4 - abs(y - v))
                      for u, v, layer in tiles if layer == z - 1)
        if support < 8:
            errs.append(f"unsupported {(x, y, z)}: {support}/16")
    n = len(tiles)
    lo, hi = TIER_TILES[tier]
    if n % 2:
        errs.append(f"odd tile count {n}")
    if not lo <= n <= hi:
        errs.append(f"{n} tiles outside tier range {lo}-{hi}")
    if silhouette_is_rect(tiles):
        errs.append("outline is a plain rectangle")
    if min(x for x, _, _ in tiles) != 0 or min(y for _, y, _ in tiles) != 0:
        errs.append("not anchored at 0,0")
    w = TIER_W[tier]
    h = w * ASPECT
    zs, d = w * ZSHIFT, w * DEPTH
    minx = min(x * w / 4 - z * zs for x, y, z in tiles)
    maxx = max(x * w / 4 - z * zs + w + d for x, y, z in tiles)
    miny = min(y * h / 4 - z * zs for x, y, z in tiles)
    maxy = max(y * h / 4 - z * zs + h + d for x, y, z in tiles)
    bw, bh = maxx - minx, maxy - miny
    if bw > BOARD_W or bh > BOARD_H:
        errs.append(f"does not fit at {w} dp: {bw:.1f} x {bh:.1f} dp > {BOARD_W} x {BOARD_H}")
    cols = (max(x for x, _, _ in tiles) + 4) / 4
    if cols > TIER_COLS[tier]:
        errs.append(f"{cols} columns > {TIER_COLS[tier]}")
    return errs, n, bw, bh


def main():
    os.makedirs(OUT, exist_ok=True)
    for f in os.listdir(OUT):
        if f.endswith(".txt"):
            os.remove(os.path.join(OUT, f))
    bad = False
    index = []
    for lid, name, tier, tiles in LAYOUTS:
        errs, n, bw, bh = check(lid, tier, tiles)
        layers = max(z for _, _, z in tiles) + 1
        print(f"{lid:18s} {tier:7s} {n:4d} tiles  {layers} layers  {bw:6.1f} x {bh:6.1f} dp"
              f"{'  mod4' if n % 4 == 0 else '  (mod4=2)'}")
        for e in errs:
            print("   ERROR", e)
            bad = True
        if "--show" in sys.argv:
            print(render(tiles))
        tiles = sorted(tiles, key=lambda t: (t[2], t[1], t[0]))
        with open(os.path.join(OUT, lid + ".txt"), "w") as fh:
            fh.write(f"# generated by tools/build_layouts.py\nname: {name}\ntiles:\n")
            for x, y, z in tiles:
                fh.write(f"{x} {y} {z}\n")
        index.append(f"{lid} {tier}")
    with open(os.path.join(OUT, "index.txt"), "w") as fh:
        fh.write("# layout-id tier   (generated by tools/build_layouts.py)\n" + "\n".join(index) + "\n")
    if bad:
        sys.exit(1)


if __name__ == "__main__":
    main()
