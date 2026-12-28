#!/usr/bin/env python3
"""Writes the huge built-in map to core/src/main/resources/countermand/maps/country.map.

It is drawn once, for one side, and repeated round its middle, so every side has exactly the same ground.
Places are tiles: (column, row), with odd rows half a tile to the right. Run it from the top of the repository.
"""
import math, os

OUT = "core/src/main/resources/countermand/maps"
ROW = math.sqrt(3) / 2

def noise(c, r, s):
    v = math.sin(c * 127.1 + r * 311.7 + s * 74.7) * 43758.5453
    return v - math.floor(v)

class Map:
    def __init__(self, id, name, theme, w, h):
        self.id, self.name, self.theme, self.w, self.h = id, name, theme, w, h
        self.t = {(c, r): '.' for r in range(h) for c in range(w)}
        self.land = {}
        for r in range(1, h, 2): self.t[w - 1, r] = ' '    # odd rows have no partner for their last tile
    # --- hexes ---
    def axial(self, k): c, r = k; return c - (r - (r & 1)) // 2, r
    def dist(self, a, b):
        q, r = self.axial(a); u, v = self.axial(b); return max(abs(q - u), abs(r - v), abs(q + r - u - v))
    def disc(self, k, n): return [j for j in self.t if self.dist(j, k) <= n]
    def around(self, k): return [j for j in self.disc_near(k) if j != k]
    def disc_near(self, k): return [(k[0] + a, k[1] + b) for a in (-1, 0, 1) for b in (-1, 0, 1) if (k[0] + a, k[1] + b) in self.t and self.dist((k[0] + a, k[1] + b), k) <= 1]
    def orbit(self, k):
        """The tiles that match this one for the other sides, itself first, going round."""
        c, r = k; m = self.w - 1 - c - (r & 1); y = self.h - 1 - r; return [(c, r), (m, r), (m, y), (c, y)]
    # --- drawing ---
    def put(self, ch, *ks):
        for k in ks:
            for j in self.orbit(k):
                if self.t.get(j, ' ') != ' ': self.t[j] = ch
    def blob(self, ch, k, size, ragged=0.9, seed=1):
        """A patch round a place, [size] tiles from its middle to its edge, with an uneven outline."""
        for j in self.disc(k, math.ceil(size + ragged)):
            if self.dist(j, k) + (noise(*j, seed) - 0.5) * 2 * ragged <= size: self.put(ch, j)
    def line(self, ch, *ks, wide=0):
        """A band along straight stretches from place to place."""
        for (a, b) in zip(ks, ks[1:]):
            n = self.dist(a, b); ax, ay = a[0] + (a[1] & 1) / 2, a[1] * ROW; bx, by = b[0] + (b[1] & 1) / 2, b[1] * ROW
            for i in range(n * 2 + 1):
                x = ax + (bx - ax) * i / (n * 2); y = ay + (by - ay) * i / (n * 2)
                k = min(self.t, key=lambda j: (j[0] + (j[1] & 1) / 2 - x) ** 2 + (j[1] * ROW - y) ** 2)
                for j in self.disc(k, wide): self.put(ch, j)
    def paint(self, land, k, size, seed=5):
        for j in self.disc(k, math.ceil(size + 1)):
            if self.dist(j, k) + (noise(*j, seed) - 0.5) * 1.8 <= size:
                for i in self.orbit(j): self.land[i] = land
    def clear(self, k, n):
        for j in self.disc(k, n):
            if self.t[j] != ' ': self.put('.', j)
    def station(self, *ks):
        for k in ks: self.clear(k, 1); self.put('N', k)
    def gate(self, k, digit):
        """A gate and the one straight across the middle."""
        o = self.orbit(k); half = len(o) // 2
        for i in range(half): self.clear(o[i], 0); self.t[o[i]] = self.t[o[i + half]] = str(digit + i)
    def bases(self, k):
        self.clear(k, 2)
        for i, j in enumerate(self.orbit(k)): self.t[j] = "ABCDEF"[i]
    # --- checks ---
    def check(self):
        for k, ch in self.t.items():
            assert self.t[k] in ".#~tcoN 123456789ABCDEF", ch
        walk = lambda k: self.t[k] not in ' #~'
        start = next(k for k in self.t if self.t[k] == 'A'); seen = {start}; todo = [start]
        while todo:
            for j in self.around(todo.pop()):
                if j not in seen and walk(j): seen.add(j); todo.append(j)
        for k in self.t:
            if self.t[k] in "NABCDEF": assert k in seen, f"{self.id}: {k} cannot be driven to"
        # nothing worth having is cut off, and what little is becomes cliff
        for k in self.t:
            if walk(k) and k not in seen: assert self.t[k] in ".tc", (self.id, k); self.t[k] = '#'
    def write(self):
        self.check(); os.makedirs(OUT, exist_ok=True)
        rows = ["".join(self.t[c, r] for c in range(self.w)).replace(' ', '_') for r in range(self.h)]
        text = f"name={self.name}\ntheme={self.theme}\n" + "\n".join(rows)
        if self.land: text += "\nlands\n" + "\n".join("".join(self.land.get((c, r), '.') if self.t[c, r] != ' ' else '.' for c in range(self.w)) for r in range(self.h))
        open(f"{OUT}/{self.id}.map", "w").write(text + "\n")
        print(self.id, f"{self.w}x{self.h}", "stations", sum(ch == 'N' for ch in self.t.values()), "open", round(sum(ch in ".tcoN" for ch in self.t.values()) / sum(ch != ' ' for ch in self.t.values()), 2))

# Far Country: four homelands, each its own land, with a mountain spine and a river between them and gates across the map.
m = Map("country", "Far Country", "jungle", 61, 41)
m.line('~', (30, 0), (30, 6), (28, 9), (30, 12)); m.line('~', (0, 20), (9, 20)); m.blob('~', (15, 19), 1.6, 0.9, 2)
m.line('#', (17, 0), (18, 5), (16, 9)); m.line('#', (0, 14), (6, 14), (9, 13)); m.line('#', (21, 13), (25, 15)); m.blob('#', (24, 5), 1.5, 0.9, 3); m.blob('#', (12, 16), 1, 0.7, 4); m.blob('#', (0, 0), 2, 0.8, 5); m.line('#', (20, 18), (22, 20)); m.blob('#', (13, 8), 0.8, 0.6, 6)
m.blob('t', (12, 3), 1.4, 0.9, 7); m.blob('t', (4, 11), 1.2, 0.8, 8); m.blob('t', (21, 9), 1.6, 0.9, 9); m.blob('t', (26, 1), 1.2, 0.8, 10); m.blob('t', (18, 15), 1.3, 0.9, 11); m.blob('t', (27, 18), 1.2, 0.8, 12); m.blob('t', (6, 17), 1.0, 0.7, 13); m.blob('t', (13, 12), 0.8, 0.7, 14)
m.put('c', (11, 6), (8, 10), (15, 4), (20, 6), (23, 10), (26, 11), (10, 18), (16, 13), (24, 18), (27, 14), (28, 5), (5, 4), (3, 17))
m.station((13, 5), (6, 12), (21, 3), (3, 16), (12, 11), (24, 8), (19, 12), (24, 18), (30, 16), (10, 20), (30, 20)); m.gate((27, 3), 1); m.bases((7, 7)); m.put("o", (9, 8), (9, 6))
m.paint('d', (12, 20), 8); m.paint('i', (30, 2), 7); m.paint('l', (30, 20), 5); m.write()
