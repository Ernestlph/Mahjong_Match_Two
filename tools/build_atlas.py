#!/usr/bin/env python3
"""Builds the tile sprite atlases (and the launcher icon) for Mahjong Match Two.

Every tile is drawn once at a large master size with vector-style primitives (4x+ supersampled)
and downscaled with Lanczos to each on-screen size class, so sprites are pixel-exact at runtime
(no scaling on the board):

    tray  41 dp -> 123 px      8-col 43 dp -> 129 px
    7-col 49 dp -> 147 px      6-col 55 dp -> 165 px      (3.0x density)

Each atlas holds 43 sprites (42 faces + the crimson face-down back, index 42) x 2 states (lit,
pre-dimmed for blocked tiles) = 86 cells with the face, ivory side bevel, crimson back rim and a
soft drop shadow baked in. A metadata file
next to each PNG tells Atlas.kt the geometry.

Calligraphy uses DFKai-SB (kaiu.ttf) from the Windows font folder, thickened with a stroke so
it stays bold at small sizes. Run:  python3 tools/build_atlas.py
"""
import math
import os
import sys

import numpy as np
from PIL import Image, ImageChops, ImageDraw, ImageFilter, ImageFont

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
OUT = os.path.join(ROOT, "app", "src", "main", "assets", "atlas")
RES = os.path.join(ROOT, "app", "src", "main", "res")

FONT_CANDIDATES = [
    "/mnt/c/Windows/Fonts/kaiu.ttf",          # DFKai-SB, traditional kaishu
    "/usr/share/fonts/opentype/noto/NotoSerifCJK-Bold.ttc",
    "/mnt/c/Windows/Fonts/msjhbd.ttc",
]
FONT_PATH = next((p for p in FONT_CANDIDATES if os.path.exists(p)), None)
if FONT_PATH is None:
    sys.exit("No CJK font found; install one or adjust FONT_CANDIDATES")

SIZES = [123, 129, 147, 165]
N_SPRITES = 43        # 42 faces + the face-down back
ASPECT = 1.18
DEPTH = 0.11          # side depth / face width (kept in step with GameView + build_layouts.py)
IVORY_SHARE = 0.56    # ivory bevel share of the depth; the rest is the crimson back
RADIUS = 0.085        # face corner radius / face width
MW = 720              # master face width
MH = round(MW * ASPECT)
DIM = 0.80            # brightness of blocked tiles

IVORY = (248, 246, 240)
NAVY = (27, 64, 140)
BLUE = (30, 84, 170)
RED = (192, 38, 30)
VERMILION = (184, 37, 33)
GREEN = (22, 122, 66)
DKGREEN = (14, 88, 46)
INK = (24, 40, 34)
GOLD = (214, 160, 40)
WHITE = (255, 255, 255)


# ------------------------------------------------------------------ geometry helpers
def rot(points, cx, cy, ang):
    c, s = math.cos(ang), math.sin(ang)
    return [(cx + x * c - y * s, cy + x * s + y * c) for x, y in points]


def ellipse_pts(rx, ry, n=72):
    return [(rx * math.cos(2 * math.pi * i / n), ry * math.sin(2 * math.pi * i / n)) for i in range(n)]


def rrect_pts(w, h, r, n=10):
    pts = []
    corners = [(w / 2 - r, -h / 2 + r, -90), (w / 2 - r, h / 2 - r, 0), (-w / 2 + r, h / 2 - r, 90), (-w / 2 + r, -h / 2 + r, 180)]
    for cx, cy, a0 in corners:
        for i in range(n + 1):
            a = math.radians(a0 + 90 * i / n)
            pts.append((cx + r * math.cos(a), cy + r * math.sin(a)))
    return pts


def poly(d, pts, fill):
    d.polygon([(round(x), round(y)) for x, y in pts], fill=fill)


def ell(d, cx, cy, rx, ry, fill, ang=0.0):
    poly(d, rot(ellipse_pts(rx, ry), cx, cy, ang), fill)


def circle(d, cx, cy, r, fill):
    d.ellipse([cx - r, cy - r, cx + r, cy + r], fill=fill)


def lerp(a, b, t):
    return tuple(round(a[i] + (b[i] - a[i]) * t) for i in range(3))


def shade(c, f):
    return tuple(max(0, min(255, round(v * f))) for v in c)


def ink_text(img, ch, font, cx, cy, color, stroke=0):
    """Draws ch centred on its actual ink (font bounding boxes are unreliable for some CJK fonts)."""
    n = font.size * 3
    m = Image.new("L", (n, n), 0)
    ImageDraw.Draw(m).text((font.size, font.size), ch, font=font, fill=255, stroke_width=stroke, stroke_fill=255)
    bb = m.getbbox()
    m = m.crop(bb)
    layer = Image.new("RGBA", m.size, tuple(color[:3]) + (255,))
    layer.putalpha(m)
    img.alpha_composite(layer, (round(cx - m.width / 2), round(cy - m.height / 2)))


# ------------------------------------------------------------------ face primitives
class Face:
    def __init__(self):
        self.img = Image.new("RGBA", (MW, MH), (0, 0, 0, 0))
        self.d = ImageDraw.Draw(self.img)

    def X(self, u):
        return u * MW

    def Y(self, v):
        return v * MH

    def text(self, ch, cx, cy, size, color, stroke=0.035, font=None):
        f = ImageFont.truetype(font or FONT_PATH, round(size * MW))
        ink_text(self.img, ch, f, self.X(cx), self.Y(cy), color, max(1, round(size * MW * stroke)))

    # ---- dots
    def dot(self, cx, cy, r, col, ornate=False):
        d = self.d
        X, Y, R = self.X(cx), self.Y(cy), r * MW
        circle(d, X, Y, R, col)
        circle(d, X, Y, R * 0.80, WHITE)
        # eight petals in the white ring
        for i in range(8):
            a = math.pi / 4 * i + math.pi / 8
            ell(d, X + math.cos(a) * R * 0.64, Y + math.sin(a) * R * 0.64, R * 0.13, R * 0.075, col, a)
        circle(d, X, Y, R * 0.46, col)
        circle(d, X, Y, R * 0.30, WHITE)
        circle(d, X, Y, R * 0.17, RED if col != RED else BLUE)
        if ornate:
            pass

    def big_dot(self):
        """The ornate 1-Dot wheel."""
        d = self.d
        X, Y, R = self.X(0.5), self.Y(0.5), 0.40 * MW
        circle(d, X, Y, R, GREEN)
        circle(d, X, Y, R * 0.93, WHITE)
        # ring of 16 alternating petals
        for i in range(16):
            a = 2 * math.pi * i / 16
            ell(d, X + math.cos(a) * R * 0.79, Y + math.sin(a) * R * 0.79, R * 0.12, R * 0.065,
                RED if i % 2 == 0 else BLUE, a)
        circle(d, X, Y, R * 0.64, BLUE)
        circle(d, X, Y, R * 0.57, WHITE)
        for i in range(8):
            a = 2 * math.pi * i / 8 + math.pi / 8
            ell(d, X + math.cos(a) * R * 0.40, Y + math.sin(a) * R * 0.40, R * 0.16, R * 0.08, GREEN, a)
        circle(d, X, Y, R * 0.26, RED)
        circle(d, X, Y, R * 0.17, WHITE)
        circle(d, X, Y, R * 0.10, RED)

    # ---- bamboo
    def stick(self, cx, cy, h, col, ang=0.0, w=0.14):
        d = self.d
        X, Y = self.X(cx), self.Y(cy)
        W, H = w * MW, h * MH
        poly(d, rot(rrect_pts(W, H, W * 0.48), X, Y, ang), shade(col, 0.72))
        poly(d, rot(rrect_pts(W * 0.78, H - W * 0.22, W * 0.38), X, Y, ang), col)
        # light centre stripe
        poly(d, rot([(p[0] - W * 0.12, p[1]) for p in rrect_pts(W * 0.16, H * 0.78, W * 0.08)], X, Y, ang), lerp(col, WHITE, 0.45))
        # three nodes
        for k in (-0.5, 0.0, 0.5):
            ny = k * (H - W * 0.55)
            poly(d, rot([(x, y + ny) for x, y in rrect_pts(W * 1.04, W * 0.24, W * 0.1)], X, Y, ang), shade(col, 0.6))
            poly(d, rot([(x, y + ny - W * 0.04) for x, y in rrect_pts(W * 0.7, W * 0.07, W * 0.03)], X, Y, ang), lerp(col, WHITE, 0.55))

    def bird(self):
        """1-Bamboo: a proud green sparrow-peacock with a red wing and fanned tail."""
        d = self.d
        X, Y = self.X, self.Y
        # tail fan, behind the body
        for i, a in enumerate((-0.15, 0.2, 0.55, 0.9, 1.2)):
            ang = math.radians(35 + a * 40)
            bx, by = X(0.56), Y(0.60)
            L = 0.30 * MW
            ex, ey = bx + math.cos(ang) * L * 0.55, by + math.sin(ang) * L * 0.55
            ell(d, ex, ey, L * 0.52, L * 0.11, GREEN if i % 2 == 0 else DKGREEN, ang)
            circle(d, bx + math.cos(ang) * L * 0.92, by + math.sin(ang) * L * 0.92, L * 0.10, BLUE)
            circle(d, bx + math.cos(ang) * L * 0.92, by + math.sin(ang) * L * 0.92, L * 0.055, RED)
        # legs and branch
        d.line([(X(0.46), Y(0.70)), (X(0.43), Y(0.86))], fill=INK, width=round(MW * 0.018))
        d.line([(X(0.54), Y(0.70)), (X(0.55), Y(0.86))], fill=INK, width=round(MW * 0.018))
        poly(d, rot(rrect_pts(0.62 * MW, 0.035 * MW, 0.017 * MW), X(0.5), Y(0.875), -0.06), (120, 72, 36))
        # body
        ell(d, X(0.47), Y(0.55), 0.17 * MW, 0.24 * MW, GREEN, -0.35)
        ell(d, X(0.44), Y(0.58), 0.10 * MW, 0.16 * MW, (236, 214, 120), -0.35)  # golden breast
        # wing
        ell(d, X(0.55), Y(0.53), 0.09 * MW, 0.19 * MW, RED, -0.55)
        for k in range(3):
            ell(d, X(0.565 + 0.012 * k), Y(0.50 + 0.05 * k), 0.05 * MW, 0.02 * MW, (240, 200, 190), -0.55)
        # head
        circle(d, X(0.38), Y(0.28), 0.105 * MW, GREEN)
        for k, a in enumerate((-1.9, -1.55, -1.2)):
            ell(d, X(0.38) + math.cos(a) * 0.13 * MW, Y(0.28) + math.sin(a) * 0.13 * MW, 0.045 * MW, 0.02 * MW, RED, a)
        circle(d, X(0.355), Y(0.265), 0.034 * MW, WHITE)
        circle(d, X(0.35), Y(0.265), 0.019 * MW, INK)
        poly(d, [(X(0.29), Y(0.28)), (X(0.20), Y(0.315)), (X(0.30), Y(0.33))], GOLD)

    # ---- flowers & seasons
    def blossom(self, cx, cy, r, petal, centre=(250, 210, 60), n=5, rot0=0.0):
        d = self.d
        X, Y, R = self.X(cx), self.Y(cy), r * MW
        for i in range(n):
            a = rot0 + 2 * math.pi * i / n
            circle(d, X + math.cos(a) * R * 0.55, Y + math.sin(a) * R * 0.55, R * 0.5, petal)
        circle(d, X, Y, R * 0.3, centre)

    def branch(self, pts, w, col=(110, 62, 30)):
        P = [(self.X(u), self.Y(v)) for u, v in pts]
        self.d.line(P, fill=col, width=round(w * MW), joint="curve")
        for x, y in P:
            circle(self.d, x, y, w * MW / 2, col)

    def leaf(self, cx, cy, L, wid, ang, col):
        ell(self.d, self.X(cx), self.Y(cy), L * MW, wid * MW, col, ang)

    def medallion(self, n, family):
        d = self.d
        X, Y, R = self.X(0.17), self.Y(0.135), 0.12 * MW
        if family == "flower":
            circle(d, X, Y, R, (176, 120, 20))
            circle(d, X, Y, R * 0.86, (242, 190, 60))
            col = (128, 20, 16)
        else:
            circle(d, X, Y, R, (14, 46, 110))
            circle(d, X, Y, R * 0.86, (46, 104, 200))
            col = WHITE
        f = ImageFont.truetype("/mnt/c/Windows/Fonts/arialbd.ttf" if os.path.exists("/mnt/c/Windows/Fonts/arialbd.ttf") else FONT_PATH, round(R * 1.35))
        ink_text(self.img, str(n), f, X, Y, col)

    def family_frame(self, family):
        col = (206, 150, 30) if family == "flower" else (40, 96, 196)
        inset = 0.045 * MW
        r = 0.06 * MW
        self.d.rounded_rectangle([inset, inset, MW - inset, MH - inset], radius=r, outline=col, width=round(0.018 * MW))


# ------------------------------------------------------------------ the 42 faces
DOT_LAYOUTS = {
    2: [(0.5, 0.27, GREEN), (0.5, 0.73, BLUE)],
    3: [(0.25, 0.2, BLUE), (0.5, 0.5, RED), (0.75, 0.8, GREEN)],
    4: [(0.29, 0.27, BLUE), (0.71, 0.27, GREEN), (0.29, 0.73, GREEN), (0.71, 0.73, BLUE)],
    5: [(0.27, 0.22, BLUE), (0.73, 0.22, GREEN), (0.5, 0.5, RED), (0.27, 0.78, GREEN), (0.73, 0.78, BLUE)],
    6: [(0.3, 0.19, GREEN), (0.7, 0.19, GREEN), (0.3, 0.5, RED), (0.7, 0.5, RED), (0.3, 0.81, RED), (0.7, 0.81, RED)],
    7: [(0.22, 0.14, GREEN), (0.5, 0.25, GREEN), (0.78, 0.36, GREEN),
        (0.3, 0.6, RED), (0.7, 0.6, RED), (0.3, 0.85, RED), (0.7, 0.85, RED)],
    8: [(0.3, y, BLUE) for y in (0.14, 0.38, 0.62, 0.86)] + [(0.7, y, BLUE) for y in (0.14, 0.38, 0.62, 0.86)],
    9: [(x, 0.18, BLUE) for x in (0.2, 0.5, 0.8)] + [(x, 0.5, RED) for x in (0.2, 0.5, 0.8)] + [(x, 0.82, GREEN) for x in (0.2, 0.5, 0.8)],
}
DOT_R = {2: 0.235, 3: 0.17, 4: 0.195, 5: 0.165, 6: 0.16, 7: 0.13, 8: 0.135, 9: 0.142}

NUMERALS = "一二三四五六七八九"


def draw_dots(f, n):
    if n == 1:
        f.big_dot()
        return
    for cx, cy, col in DOT_LAYOUTS[n]:
        f.dot(cx, cy, DOT_R[n], col)


def draw_bamboo(f, n):
    if n == 1:
        f.bird()
        return
    G, R_, B = GREEN, RED, BLUE
    h = 0.40
    if n == 2:
        f.stick(0.5, 0.27, h, B); f.stick(0.5, 0.73, h, G)
    elif n == 3:
        f.stick(0.5, 0.27, h, B); f.stick(0.3, 0.73, h, G); f.stick(0.7, 0.73, h, G)
    elif n == 4:
        for x in (0.3, 0.7):
            f.stick(x, 0.27, h, B if x < 0.5 else G); f.stick(x, 0.73, h, G if x < 0.5 else B)
    elif n == 5:
        for x in (0.22, 0.78):
            f.stick(x, 0.27, h, G); f.stick(x, 0.73, h, B)
        f.stick(0.5, 0.5, h, R_)
    elif n == 6:
        for x in (0.22, 0.5, 0.78):
            f.stick(x, 0.27, h, G); f.stick(x, 0.73, h, B)
    elif n == 7:
        f.stick(0.5, 0.17, 0.27, R_)
        for x in (0.22, 0.5, 0.78):
            f.stick(x, 0.5, 0.27, G); f.stick(x, 0.83, 0.27, G)
    elif n == 8:
        # the classic "M over W"
        a = 0.42
        for i, x in enumerate((0.2, 0.4, 0.6, 0.8)):
            f.stick(x, 0.27, 0.36, G, a if i % 2 == 0 else -a)
            f.stick(x, 0.73, 0.36, B, -a if i % 2 == 0 else a)
    elif n == 9:
        for x, col in ((0.2, G), (0.5, R_), (0.8, B)):
            for y in (0.17, 0.5, 0.83):
                f.stick(x, y, 0.27, col)


def draw_character(f, n):
    f.text(NUMERALS[n - 1], 0.5, 0.27, 0.48, INK, stroke=0.04)
    f.text("萬", 0.5, 0.70, 0.58, VERMILION, stroke=0.035)


def draw_wind(f, i):
    f.text("東南西北"[i], 0.5, 0.5, 0.70, INK, stroke=0.04)


def draw_dragon(f, i):
    if i == 0:
        f.text("中", 0.5, 0.5, 0.78, RED, stroke=0.045)
    elif i == 1:
        f.text("發", 0.5, 0.5, 0.74, GREEN, stroke=0.04)
    else:
        d = f.d
        o, i2 = 0.16, 0.25
        d.rounded_rectangle([f.X(o), f.Y(o * 0.85), f.X(1 - o), f.Y(1 - o * 0.85)], radius=0.05 * MW, outline=BLUE, width=round(0.055 * MW))
        d.rounded_rectangle([f.X(i2), f.Y(i2 * 0.8), f.X(1 - i2), f.Y(1 - i2 * 0.8)], radius=0.02 * MW, outline=RED, width=round(0.025 * MW))
        # corner ticks
        for sx in (0, 1):
            for sy in (0, 1):
                x0 = f.X(i2 if sx == 0 else 1 - i2)
                y0 = f.Y(i2 * 0.8 if sy == 0 else 1 - i2 * 0.8)
                dx = 0.09 * MW * (1 if sx == 0 else -1)
                dy = 0.09 * MW * (1 if sy == 0 else -1)
                d.line([(x0, y0), (x0 + dx, y0 + dy)], fill=RED, width=round(0.022 * MW))


def draw_flower(f, i):
    f.family_frame("flower")
    if i == 0:   # plum: dark branch with pink-red blossoms
        f.branch([(0.22, 0.86), (0.38, 0.64), (0.52, 0.55), (0.72, 0.32), (0.80, 0.22)], 0.045)
        f.branch([(0.40, 0.62), (0.28, 0.44)], 0.03)
        f.branch([(0.56, 0.52), (0.78, 0.60)], 0.03)
        for cx, cy, r in ((0.30, 0.40, 0.13), (0.66, 0.33, 0.14), (0.78, 0.62, 0.12), (0.48, 0.72, 0.11), (0.82, 0.18, 0.08)):
            f.blossom(cx, cy, r, (226, 64, 96))
    elif i == 1:  # orchid: arching leaves and purple blooms
        for ang, L, cx, cy in ((-1.0, 0.34, 0.40, 0.64), (-2.2, 0.32, 0.62, 0.64), (-1.55, 0.36, 0.50, 0.58), (-0.6, 0.26, 0.34, 0.74)):
            f.leaf(cx, cy, L, 0.04, ang, GREEN)
        for cx, cy in ((0.34, 0.33), (0.62, 0.27), (0.70, 0.48)):
            for k in range(5):
                a = -math.pi / 2 + 2 * math.pi * k / 5
                f.leaf(cx + math.cos(a) * 0.05, cy + math.sin(a) * 0.045, 0.075, 0.035, a, (142, 68, 186))
            circle(f.d, f.X(cx), f.Y(cy), 0.03 * MW, (250, 220, 90))
        f.branch([(0.32, 0.88), (0.68, 0.88)], 0.02, (90, 120, 60))
    elif i == 2:  # chrysanthemum: big golden radial bloom
        cx, cy = 0.5, 0.47
        for ring, (L, col) in enumerate(((0.21, (230, 140, 20)), (0.16, (246, 186, 30)), (0.10, (252, 222, 80)))):
            n = 22 - ring * 4
            for k in range(n):
                a = 2 * math.pi * k / n + ring * 0.12
                f.leaf(cx + math.cos(a) * L * 0.62, cy + math.sin(a) * L * 0.62 * ASPECT ** -1 * 1.0, L * 0.55, 0.026, a, col)
        circle(f.d, f.X(cx), f.Y(cy), 0.06 * MW, (170, 90, 20))
        f.branch([(0.5, 0.62), (0.48, 0.90)], 0.025, (60, 120, 50))
        f.leaf(0.38, 0.80, 0.10, 0.04, -0.5, GREEN)
        f.leaf(0.60, 0.76, 0.10, 0.04, 0.6, GREEN)
    else:         # bamboo: slender green stalks with leaves
        for x, top in ((0.42, 0.18), (0.60, 0.30)):
            f.d.line([(f.X(x), f.Y(0.90)), (f.X(x), f.Y(top))], fill=DKGREEN, width=round(0.045 * MW))
            for y in np.arange(top + 0.12, 0.9, 0.16):
                f.d.line([(f.X(x - 0.03), f.Y(y)), (f.X(x + 0.03), f.Y(y))], fill=(10, 60, 30), width=round(0.014 * MW))
        for cx, cy, a in ((0.28, 0.30, -0.5), (0.30, 0.46, 0.35), (0.74, 0.40, 0.45), (0.76, 0.56, -0.35), (0.56, 0.22, -0.9), (0.26, 0.64, -0.2)):
            f.leaf(cx, cy, 0.13, 0.032, a, GREEN)
    f.medallion(i + 1, "flower")
    f.text("梅蘭菊竹"[i], 0.83, 0.12, 0.17, (150, 30, 24), stroke=0.02)


def draw_season(f, i):
    f.family_frame("season")
    d = f.d
    if i == 0:   # spring: rising sun over green hills
        X, Y, R = f.X(0.5), f.Y(0.46), 0.17 * MW
        for k in range(12):
            a = 2 * math.pi * k / 12
            ell(d, X + math.cos(a) * R * 1.45, Y + math.sin(a) * R * 1.45, R * 0.30, R * 0.09, (246, 160, 30), a)
        circle(d, X, Y, R, (232, 70, 30))
        circle(d, X - R * 0.25, Y - R * 0.25, R * 0.35, (246, 120, 60))
        ell(d, f.X(0.36), f.Y(0.82), 0.25 * MW, 0.075 * MW, (70, 160, 70))
        ell(d, f.X(0.64), f.Y(0.85), 0.25 * MW, 0.06 * MW, GREEN)
    elif i == 1:  # summer: pink lotus on a green pad
        ell(d, f.X(0.5), f.Y(0.80), 0.34 * MW, 0.09 * MW, (40, 140, 90))
        ell(d, f.X(0.5), f.Y(0.80), 0.25 * MW, 0.05 * MW, (70, 170, 110))
        for a, L in ((-1.57, 0.2), (-2.25, 0.19), (-0.9, 0.19), (-2.8, 0.16), (-0.35, 0.16)):
            f.leaf(0.5 + math.cos(a) * 0.12, 0.60 + math.sin(a) * 0.10, L * 0.55, 0.075, a, (236, 110, 150))
            f.leaf(0.5 + math.cos(a) * 0.12, 0.60 + math.sin(a) * 0.10, L * 0.35, 0.035, a, (250, 180, 200))
        circle(d, f.X(0.5), f.Y(0.58), 0.05 * MW, (250, 214, 70))
    elif i == 2:  # autumn: maple leaf
        X, Y = f.X(0.5), f.Y(0.47)
        col = (222, 92, 24)
        for a, L in ((-math.pi / 2, 0.30), (-math.pi / 2 - 0.95, 0.27), (-math.pi / 2 + 0.95, 0.27), (-math.pi / 2 - 1.95, 0.2), (-math.pi / 2 + 1.95, 0.2)):
            pts = [(0, 0), (L * MW * 0.45, -0.09 * MW), (L * MW * 0.70, -0.04 * MW), (L * MW, 0), (L * MW * 0.70, 0.04 * MW), (L * MW * 0.45, 0.09 * MW)]
            poly(d, rot(pts, X, Y, a), col)
        circle(d, X, Y, 0.08 * MW, col)
        d.line([(X, Y), (X + 0.02 * MW, Y + 0.30 * MW)], fill=(130, 50, 20), width=round(0.022 * MW))
        for a in (-math.pi / 2, -math.pi / 2 - 0.95, -math.pi / 2 + 0.95):
            d.line([(X, Y), (X + math.cos(a) * 0.2 * MW, Y + math.sin(a) * 0.2 * MW)], fill=(250, 170, 60), width=round(0.01 * MW))
    else:         # winter: snowflake
        X, Y = f.X(0.5), f.Y(0.5)
        col = (40, 110, 210)
        w = round(0.035 * MW)
        for k in range(6):
            a = math.pi / 6 + math.pi / 3 * k
            ex, ey = X + math.cos(a) * 0.30 * MW, Y + math.sin(a) * 0.30 * MW
            d.line([(X, Y), (ex, ey)], fill=col, width=w)
            for t, L in ((0.5, 0.10), (0.75, 0.07)):
                bx, by = X + math.cos(a) * 0.30 * MW * t, Y + math.sin(a) * 0.30 * MW * t
                for s in (-1, 1):
                    b = a + s * 0.8
                    d.line([(bx, by), (bx + math.cos(b) * L * MW, by + math.sin(b) * L * MW)], fill=col, width=round(w * 0.75))
            circle(d, ex, ey, w * 0.8, col)
        circle(d, X, Y, 0.06 * MW, (120, 180, 240))
    f.medallion(i + 1, "season")
    f.text("春夏秋冬"[i], 0.83, 0.12, 0.17, (20, 60, 150), stroke=0.02)


def face_art(sprite):
    f = Face()
    if sprite < 9:
        draw_dots(f, sprite + 1)
    elif sprite < 18:
        draw_bamboo(f, sprite - 8)
    elif sprite < 27:
        draw_character(f, sprite - 17)
    elif sprite < 31:
        draw_wind(f, sprite - 27)
    elif sprite < 34:
        draw_dragon(f, sprite - 31)
    elif sprite < 38:
        draw_flower(f, sprite - 34)
    else:
        draw_season(f, sprite - 38)
    return f.img


# ------------------------------------------------------------------ the face-down back (sprite 42)
CRIMSON = (143, 29, 29)        # #8F1D1D
CREAM_ROSE = (246, 214, 204)
ROSE = (222, 150, 140)
BACK_GOLD = (226, 178, 92)


def back_face():
    """Ornate crimson back: deep burgundy face with a soft centre glow, a thin gold rule and a
    rose inner rule, and a symmetric cream-rose floral medallion with corner sprigs."""
    yy, xx = np.mgrid[0:MH, 0:MW]
    r = np.sqrt(((xx - MW / 2) / (MW * 0.62)) ** 2 + ((yy - MH / 2) / (MH * 0.62)) ** 2).clip(0, 1)
    centre, edge = np.array((166, 38, 36)), np.array((112, 18, 22))
    arr = centre[None, None, :] * (1 - r[..., None] ** 1.6) + edge[None, None, :] * (r[..., None] ** 1.6)
    # faint diagonal sheen toward the top-left
    sheen = ((1 - (xx / MW + yy / MH) / 2.0) ** 3 * 18)[..., None]
    arr = (arr + sheen).clip(0, 255)
    img = Image.fromarray(np.dstack([arr, np.full((MH, MW), 255)]).astype(np.uint8), "RGBA")
    d = ImageDraw.Draw(img)
    R = round(RADIUS * MW)
    # gold outer rule + rose inner rule
    g = 0.055 * MW
    d.rounded_rectangle([g, g, MW - g, MH - g], radius=R * 0.7, outline=BACK_GOLD + (255,), width=round(0.014 * MW))
    g2 = g + 0.03 * MW
    d.rounded_rectangle([g2, g2, MW - g2, MH - g2], radius=R * 0.55, outline=ROSE + (190,), width=round(0.008 * MW))
    cx, cy = MW / 2, MH / 2
    m = Image.new("RGBA", (MW, MH), (0, 0, 0, 0))
    md = ImageDraw.Draw(m)
    # four long lotus petals on the axes, four shorter ones on the diagonals
    for i in range(8):
        a = math.pi / 4 * i - math.pi / 2
        long_ = i % 2 == 0
        L = (0.30 if long_ else 0.20) * MW
        Wd = (0.075 if long_ else 0.06) * MW
        px, py = cx + math.cos(a) * L * 0.62, cy + math.sin(a) * L * 0.62
        ell(md, px, py, L * 0.55, Wd, CREAM_ROSE + (255,), a)
        ell(md, px, py, L * 0.40, Wd * 0.45, CRIMSON + (255,), a)
        ell(md, cx + math.cos(a) * L * 0.70, cy + math.sin(a) * L * 0.70, L * 0.17, Wd * 0.22, ROSE + (255,), a)
        # small tip bud
        circle(md, cx + math.cos(a) * L * 1.27, cy + math.sin(a) * L * 1.27, 0.018 * MW, CREAM_ROSE + (255,))
    # ring of tiny dots between petals
    for i in range(16):
        a = math.pi / 8 * i + math.pi / 16
        circle(md, cx + math.cos(a) * 0.145 * MW, cy + math.sin(a) * 0.145 * MW, 0.011 * MW, ROSE + (255,))
    # centre rosette
    for i in range(8):
        a = math.pi / 4 * i + math.pi / 8
        ell(md, cx + math.cos(a) * 0.06 * MW, cy + math.sin(a) * 0.06 * MW, 0.05 * MW, 0.026 * MW, CREAM_ROSE + (255,), a)
    circle(md, cx, cy, 0.042 * MW, CRIMSON + (255,))
    circle(md, cx, cy, 0.030 * MW, BACK_GOLD + (255,))
    circle(md, cx, cy, 0.013 * MW, CRIMSON + (255,))
    # corner sprigs: three leaves fanning from each corner of the inner rule
    for sx, sy in ((1, 1), (-1, 1), (1, -1), (-1, -1)):
        ox = cx - sx * (MW / 2 - g2 - 0.035 * MW)
        oy = cy - sy * (MH / 2 - g2 - 0.035 * MW)
        base = math.atan2(sy, sx)
        for k in (-0.55, 0.0, 0.55):
            a = base + k
            L = 0.085 * MW if k == 0 else 0.065 * MW
            ell(md, ox + math.cos(a) * L * 0.6, oy + math.sin(a) * L * 0.6, L * 0.5, 0.016 * MW, ROSE + (230,), a)
        circle(md, ox, oy, 0.016 * MW, BACK_GOLD + (255,))
    img.alpha_composite(m)
    return img


# ------------------------------------------------------------------ tile body (master scale)
def tile_master(art, face=None):
    """Ivory face + ivory side bevel + crimson back rim, at master scale, RGBA."""
    D = round(DEPTH * MW)
    R = round(RADIUS * MW)
    img = Image.new("RGBA", (MW + D + 2, MH + D + 2), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)
    iv = IVORY_SHARE * D
    for t in range(D, 0, -1):
        if t > iv:
            k = (t - iv) / (D - iv)
            col = lerp((188, 32, 38), (77, 3, 10), k)
        else:
            k = t / iv
            col = lerp((232, 218, 192), (166, 144, 124), k)
        d.rounded_rectangle([t, t, t + MW - 1, t + MH - 1], radius=R, fill=col + (255,))
    # face with a soft diagonal gradient
    if face is None:
        yy, xx = np.mgrid[0:MH, 0:MW]
        g = (xx / MW + yy / MH) / 2.0
        top, bot = np.array((255, 253, 242)), np.array((237, 230, 213))
        arr = top[None, None, :] * (1 - g[..., None]) + bot[None, None, :] * g[..., None]
        arr += np.exp(-((g - 0.27) / 0.13)**2)[..., None] * [6, 8, 15]
        face = Image.fromarray(np.dstack([arr.clip(0, 255), np.full((MH, MW), 255)]).astype(np.uint8), "RGBA")
    mask = Image.new("L", (MW, MH), 0)
    ImageDraw.Draw(mask).rounded_rectangle([0, 0, MW - 1, MH - 1], radius=R, fill=255)
    # inner rim: slight shade along the face edge, brighter highlight on top-left
    rim = Image.new("RGBA", (MW, MH), (0, 0, 0, 0))
    rd = ImageDraw.Draw(rim)
    rim_col = (183, 163, 141, 255) if art is not None else (96, 14, 16, 255)
    rd.rounded_rectangle([0, 0, MW - 1, MH - 1], radius=R, outline=rim_col, width=round(MW * 0.012))
    rd.rounded_rectangle([MW * 0.012, MW * 0.012, MW - 1 - MW * 0.012, MH - 1 - MW * 0.012], radius=R * 0.85,
                         outline=(255, 255, 255, 235), width=round(MW * 0.011))
    face.alpha_composite(rim)
    if art is not None:
        # Dark lip along the top of each engraved stroke, reflected light below.
        ink = art.getchannel("A")
        face.paste((255, 255, 255), (0, 5), ink)
        face.alpha_composite(art)
        lip = Image.new("L", ink.size)
        lip.paste(ink, (0, 5))
        face.paste((24, 15, 7), (0, 0), ImageChops.subtract(ink, lip).point(lambda v: v // 3))
    img.paste(face, (0, 0), mask)
    return img


def cell_geometry(W):
    H = round(W * ASPECT)
    D = round(W * DEPTH)
    pad = 2
    padR = max(5, round(W * 0.075))
    return H, D, pad, padR, pad + W + D + padR, pad + H + D + padR


def finish(master, W, dim):
    H, D, pad, padR, cw, ch = cell_geometry(W)
    scale = W / MW
    tw, th = round(master.width * scale), round(master.height * scale)
    small = master.resize((tw, th), Image.LANCZOS)
    if dim:
        a = np.asarray(small).astype(np.float32)
        a[..., :3] = a[..., :3] * DIM + np.array([18, 14, 8]) * (1 - DIM)
        small = Image.fromarray(a.clip(0, 255).astype(np.uint8), "RGBA")
    cell = Image.new("RGBA", (cw, ch), (0, 0, 0, 0))
    # soft drop shadow from the tile silhouette
    sh = Image.new("L", (cw, ch), 0)
    alpha = small.split()[3]
    off = max(2, round(D * 0.30))
    sh.paste(alpha, (pad + off, pad + off))
    sh = sh.filter(ImageFilter.GaussianBlur(max(1.5, W * 0.03)))
    sh = sh.point(lambda v: round(v * 0.63))
    shadow = Image.new("RGBA", (cw, ch), (8, 20, 14, 0))
    shadow.putalpha(sh)
    cell.alpha_composite(shadow)
    cell.alpha_composite(small, (pad, pad))
    return cell


def table_art():
    # At 2 px/dp, the weave survives a single filtered scale to the phone.
    y, x = np.mgrid[:1600, :720]
    light = np.exp(-((x - 280) / 530)**2 - ((y - 490) / 950)**2)
    grain = np.random.default_rng(42).normal(0, 2.3, x.shape)
    grain += 1.8 * np.sin((x + y) * 1.7) + 1.2 * np.cos((x - y) * 1.3)
    felt = np.array([5, 40, 37]) + light[..., None] * [14, 68, 39] + grain[..., None]
    img = Image.fromarray(felt.clip(0, 255).astype('uint8'))
    d = ImageDraw.Draw(img, "RGBA")
    for pad, weight in [(15, 62), (22, 37)]:
        d.rounded_rectangle((pad, 280 + pad, 720 - pad, 1400 - pad), 34 - pad // 2,
                            outline=(239, 204, 127, weight), width=2)
    # Mirrored cloud scrolls with a long curling tail.
    for left in (True, False):
        for top in (True, False):
            def stroke(points):
                d.line([(u if left else 720-u, 280+v if top else 1400-v) for u, v in points],
                       (248, 204, 118, 91), width=3, joint="curve")
            def arc(cx, cy, r, start, end):
                return [(cx+r*math.cos(a), cy+r*math.sin(a))
                        for a in np.linspace(math.radians(start), math.radians(end), 32)]
            stroke(arc(50, 58, 9, 310, 90) + arc(50, 53, 14, 90, 290)
                   + arc(76, 52, 19, 214, 356) + arc(105, 60, 14, 228, 360) + [(157, 60)])
            stroke([(133, 70), (76, 70)] + arc(76, 56, 14, 90, 360) + arc(81, 56, 9, 0, 215))
            stroke([(38, 76), (38, 113), (47, 104), (47, 80), (98, 80)])
    img.save(os.path.join(OUT, "felt.jpg"), quality=95, subsampling=0)

    y, x = np.mgrid[-96:96, -96:96]
    alpha = np.maximum(0, 1 - (x*x + y*y) / 96**2)**3
    glow = Image.new("RGBA", (192, 192), "white")
    glow.putalpha(Image.fromarray((255 * alpha).astype('uint8')))
    glow.save(os.path.join(OUT, "halo.png"))


def build():
    os.makedirs(OUT, exist_ok=True)
    table_art()
    masters = []
    for s in range(42):
        masters.append(tile_master(face_art(s)))
        print(".", end="", flush=True)
    masters.append(tile_master(None, back_face()))
    print()
    for W in SIZES:
        H, D, pad, padR, cw, ch = cell_geometry(W)
        cols = 2048 // cw
        rows = math.ceil(2 * N_SPRITES / cols)
        atlas = Image.new("RGBA", (cols * cw, rows * ch), (0, 0, 0, 0))
        for k in range(2 * N_SPRITES):
            s, dim = k % N_SPRITES, k >= N_SPRITES
            atlas.alpha_composite(finish(masters[s], W, dim), ((k % cols) * cw, (k // cols) * ch))
        assert atlas.width <= 2048 and atlas.height <= 2048
        atlas.save(os.path.join(OUT, f"tiles_{W}.png"), optimize=True)
        with open(os.path.join(OUT, f"tiles_{W}.txt"), "w") as fh:
            fh.write(f"faceW={W}\nfaceH={H}\ndepth={D}\ncellW={cw}\ncellH={ch}\nfaceX={pad}\nfaceY={pad}\ncols={cols}\nsprites={N_SPRITES}\n")
        print(f"tiles_{W}.png  {atlas.width}x{atlas.height}  cell {cw}x{ch}  face {W}x{H}  depth {D}")
    return masters


def build_icon(masters):
    """Adaptive launcher icon: ivory tile with a bold red 中 inside the 66/108 safe zone."""
    sizes = {"mdpi": 108, "hdpi": 162, "xhdpi": 216, "xxhdpi": 324, "xxxhdpi": 432}
    tile = masters[31]  # Red Dragon
    for dens, px in sizes.items():
        safe = px * 60 / 108
        sc = safe / tile.height
        t = tile.resize((round(tile.width * sc), round(tile.height * sc)), Image.LANCZOS)
        fg = Image.new("RGBA", (px, px), (0, 0, 0, 0))
        sh = Image.new("L", (px, px), 0)
        ox, oy = (px - t.width) // 2, (px - t.height) // 2
        sh.paste(t.split()[3], (ox + round(px * 0.012), oy + round(px * 0.02)))
        sh = sh.filter(ImageFilter.GaussianBlur(px * 0.015)).point(lambda v: round(v * 0.45))
        shadow = Image.new("RGBA", (px, px), (0, 0, 0, 0))
        shadow.putalpha(sh)
        fg.alpha_composite(shadow)
        fg.alpha_composite(t, (ox, oy))
        d = os.path.join(RES, f"mipmap-{dens}")
        os.makedirs(d, exist_ok=True)
        fg.save(os.path.join(d, "ic_launcher_foreground.png"), optimize=True)
        # monochrome: white silhouette of the 中 character only
        mono = Image.new("RGBA", (px, px), (0, 0, 0, 0))
        md = ImageDraw.Draw(mono)
        font = ImageFont.truetype(FONT_PATH, round(px * 0.42))
        ink_text(mono, "中", font, px / 2, px / 2, (255, 255, 255), round(px * 0.012))
        mono.save(os.path.join(d, "ic_launcher_monochrome.png"), optimize=True)


def preview(masters):
    """A contact sheet for humans: all 43 sprites lit and dimmed at the 49 dp size."""
    W = 147
    H, D, pad, padR, cw, ch = cell_geometry(W)
    sheet = Image.new("RGBA", (cw * 15, ch * 6), (16, 74, 52, 255))
    for k in range(2 * N_SPRITES):
        s, dim = k % N_SPRITES, k >= N_SPRITES
        sheet.alpha_composite(finish(masters[s], W, dim), ((s % 15) * cw, (s // 15 + (3 if dim else 0)) * ch))
    path = os.path.join(ROOT, "tools", "atlas_preview.png")
    sheet.convert("RGB").save(path)
    print("preview:", path)


if __name__ == "__main__":
    m = build()
    build_icon(m)
    if "--preview" in sys.argv:
        preview(m)
