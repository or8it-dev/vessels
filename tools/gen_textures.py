#!/usr/bin/env python3
"""Generates the (placeholder-quality but tidy) textures. Pure standard library, no PIL needed.
Run from the project root:  python3 tools/gen_textures.py
Replace any PNG in src/main/resources/assets/vessels/textures with hand-painted art whenever you like."""
import math
import os
import struct
import zlib

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
TEX = os.path.join(ROOT, "src", "main", "resources", "assets", "vessels", "textures")


def write_png(path, w, h, px):
    raw = b"".join(b"\x00" + bytes(c for p in px[y * w:(y + 1) * w] for c in p) for y in range(h))

    def chunk(tag, data):
        c = struct.pack(">I", len(data)) + tag + data
        return c + struct.pack(">I", zlib.crc32(tag + data) & 0xFFFFFFFF)

    png = b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", w, h, 8, 6, 0, 0, 0)) \
          + chunk(b"IDAT", zlib.compress(raw, 9)) + chunk(b"IEND", b"")
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "wb") as f:
        f.write(png)


def clamp(x, a=0.0, b=1.0): return max(a, min(b, x))
def smooth(e0, e1, x):
    t = clamp((x - e0) / (e1 - e0)); return t * t * (3 - 2 * t)


def particle(name, field, size=32):
    """field(u, v) -> intensity 0..1 with u,v in [-1, 1]. White glow; the provider tints it."""
    px = []
    for y in range(size):
        for x in range(size):
            u, v = (x + 0.5) / size * 2 - 1, (y + 0.5) / size * 2 - 1
            a = clamp(field(u, v))
            px.append((255, 255, 255, int(a * 255)))
    write_png(os.path.join(TEX, "particle", name + ".png"), size, size, px)


def glow(u, v):
    r = math.hypot(u, v)
    return (1 - smooth(0.0, 1.0, r)) ** 1.6


def ember(u, v):          # soft teardrop, hot core
    v2 = v * 0.9 + 0.1
    r = math.hypot(u * (1.0 + 0.9 * max(0.0, -v2)), v2)
    return clamp((1 - smooth(0.05, 0.95, r)) * 1.1) ** 1.2


def blood_mote(u, v):      # droplet: round bottom, pointed top
    w = 1.0 + 1.3 * clamp(-v)           # narrows towards the top
    r = math.hypot(u * w, (v - 0.15) * 0.85)
    core = 1 - smooth(0.35, 0.8, r)
    return core + 0.35 * glow(u, v)


def radiance(u, v):        # four-point sparkle + halo
    a = math.exp(-abs(u) * 14) * math.exp(-abs(v) * 2.2)
    b = math.exp(-abs(v) * 14) * math.exp(-abs(u) * 2.2)
    return clamp(a + b + 0.8 * glow(u * 1.4, v * 1.4))


def void_spark(u, v):      # eight-point star
    s = 0.0
    for ang in (0, math.pi / 4, math.pi / 2, 3 * math.pi / 4):
        c, sn = math.cos(ang), math.sin(ang)
        pu, pv = u * c + v * sn, -u * sn + v * c
        s += math.exp(-abs(pv) * 16) * math.exp(-abs(pu) * 1.8) * (1.0 if ang % (math.pi / 2) == 0 else 0.55)
    return clamp(s + 0.9 * glow(u * 1.6, v * 1.6))


def tide(u, v):            # bubble: thin ring with a highlight
    r = math.hypot(u, v)
    ring = math.exp(-((r - 0.62) ** 2) / 0.012)
    hi = math.exp(-(((u + 0.28) ** 2 + (v + 0.28) ** 2)) / 0.012)
    return clamp(ring * 0.9 + hi + 0.12 * (1 - smooth(0.0, 0.62, r)))


def item_gem(path):
    # 16x16 faceted red gem with a hot highlight
    S = 16
    px = []
    for y in range(S):
        for x in range(S):
            u, v = (x + 0.5 - 8) / 7.0, (y + 0.5 - 8.5) / 7.0
            d = abs(u) * 0.8 + abs(v) * 0.9           # diamond silhouette
            if d > 1.0:
                px.append((0, 0, 0, 0)); continue
            shade = 0.55 + 0.45 * (1 - (u + v) * 0.5)
            facet = 0.82 + 0.18 * (1 if (u > 0) ^ (v > 0) else -1)
            rim = 1.0 if d > 0.88 else 0.0
            r = int(clamp(150 * shade * facet + 80 * (1 - d)) + 0)
            col = (min(255, r + 60), int(clamp(10 + 30 * (1 - d) * shade, 0, 255)), int(18 + 14 * (1 - d)), 255)
            if rim: col = (70, 0, 8, 255)
            if u < -0.1 and v < -0.15 and d < 0.55:
                col = (255, 150, 150, 255)
            px.append(col)
    write_png(path, S, S, px)


def item_thing(path):
    # 16x16 gold-edged scroll with a violet sigil
    S = 16
    px = []
    for y in range(S):
        for x in range(S):
            if 3 <= x <= 12 and 1 <= y <= 14:
                edge = x in (3, 12) or y in (1, 14)
                if edge: px.append((214, 168, 60, 255)); continue
                u, v = (x - 7.5) / 3.5, (y - 7.5) / 5.5
                r = math.hypot(u, v)
                sigil = abs(r - 0.7) < 0.16 or (abs(u) < 0.12 and abs(v) < 0.9) or (abs(v) < 0.12 and abs(u) < 0.9)
                px.append((120, 70, 190, 255) if sigil else (236, 222, 188, 255))
            else:
                px.append((0, 0, 0, 0))
    write_png(path, S, S, px)


# 8x8 pixel-art particle sprites in vanilla style: hard edges, a few grey shades (the provider tints them).
# '#' = full, 'o' = mid, 'x' = dark, '.' = empty
SPRITES = {
    "ember": ["...#....", "..##o...", "..###o..", ".o####o.", ".######.", ".o####o.", "..oooo..", "........"],
    "blood_mote": ["...#....", "...#....", "..###...", ".#####..", ".####o..", "..oxo...", "........", "........"],
    "radiance": ["...#....", "...#....", "..o#o...", "###o###.", "..o#o...", "...#....", "...#....", "........"],
    "void_spark": ["#.....#.", ".#...#..", "..o.o...", "...#....", "..o.o...", ".#...#..", "#.....#.", "........"],
    "tide": ["..####..", ".#....#.", "#.oo...#", "#.o....#", "#......#", "#.....x#", ".#...x#.", "..####.."],
    "halo": ["........", "........", "........", "...##...", "...##...", "........", "........", "........"],
    "glow": ["...##...", "..####..", ".######.", ".######.", "..####..", "...##...", "........", "........"],
}
LEVEL = {"#": 255, "o": 190, "x": 120, ".": 0}


def sprite(name, rows):
    px = []
    for row in rows:
        for ch in row:
            v = LEVEL[ch]
            px.append((v, v, v, 255 if v else 0))
    write_png(os.path.join(TEX, "particle", name + ".png"), 8, 8, px)


if __name__ == "__main__":
    for n, rows in SPRITES.items():
        sprite(n, rows)
    item_gem(os.path.join(TEX, "item", "blood_gem.png"))
    item_thing(os.path.join(TEX, "item", "deity_thing.png"))
    print("textures written to", TEX)
