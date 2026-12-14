"""A level's look: sky, light, asphalt, towers and their windows, and the
textures the 3D track paints with them. Every texture is computed, so the
game ships no image for its world."""
import math

from dash.run.outfit import mix
from dash.util import i32

IDS = ("daybreak", "neon", "ember")
TOWER_TEX_W = 64
TOWER_TEX_H = 256


class Theme:
    def __init__(self, id, skyTop, skyHorizon, sun, ambient, light, ground, asphalt, line, rail, tower, window):
        self.id = id
        self.skyTop = i32(skyTop)
        self.skyHorizon = i32(skyHorizon)
        self.sun = i32(sun)
        self.ambient = i32(ambient)
        self.light = i32(light)
        self.ground = i32(ground)
        self.asphalt = i32(asphalt)
        self.line = i32(line)
        self.rail = i32(rail)
        self.tower = i32(tower)
        self.window = i32(window)


def of(id):
    if id == "neon":
        return Theme("neon", 0xff07051a, 0xff3a1258, 0xffff3d9a, 0xff4a4070, 0xffb8c8ff, 0xff0a0816,
                     0xff15132a, 0xff35e8ff, 0xffff3d9a, 0xff12102a, 0xff35e8ff)
    if id == "ember":
        return Theme("ember", 0xff2a1a4a, 0xffff8a4a, 0xffffd27a, 0xff7a5a6a, 0xffffd0a0, 0xff2a1a24,
                     0xff2c2430, 0xffffc35a, 0xffff6a3c, 0xff3a2438, 0xffffc35a)
    return Theme("daybreak", 0xff3c8ae6, 0xffc8ecff, 0xfffff6d8, 0xff8a96aa, 0xfffff4e0, 0xff4f8a5e,
                 0xff3a4152, 0xfff4f7ff, 0xffff5a3c, 0xffdfe8f4, 0xff7ab8ff)


_WHITE = i32(0xffffffff)


def laneTexture(t, lanes):
    n = 128
    px = [0] * (n * n)
    edge = 5
    laneW = (n - edge * 2) / max(1, lanes)
    for y in range(n):
        for x in range(n):
            grain = ((x * 73856093) ^ (y * 19349663)) & 7
            lx = (x - edge) / laneW
            laneIdx = int(math.floor(lx))
            inside = lx - laneIdx
            off = abs(inside - 0.5) * 2.0
            c = shade(t.asphalt, 0.9 + grain * 0.01 + (1.0 - off * off) * 0.14)
            sy = y % 64
            if sy == 0:
                c = shade(c, 0.55)
            elif sy == 1:
                c = mix(c, t.line, 0.12)
            dx = abs(inside - 0.5) * laneW
            if dx < laneW * 0.22:
                d = abs(((y + dx * 1.2) % 64.0) - 10.0)
                if d < 3.0:
                    c = mix(c, t.line, 0.28 * (1.0 - d / 3.0))
            if lanes > 1 and edge <= x < n - edge:
                dist = min(inside, 1.0 - inside) * laneW
                between = not (laneIdx == 0 and inside < 0.5) and not (laneIdx == lanes - 1 and inside > 0.5)
                if between and (y // 16) % 2 == 0:
                    if dist < 1.2:
                        c = mix(t.line, _WHITE, 0.35)
                    elif dist < 5.0:
                        c = mix(c, t.line, 0.45 * (1.0 - (dist - 1.2) / 3.8))
            e = min(x, n - 1 - x)
            if e < 2:
                c = mix(t.line, _WHITE, 0.4)
            elif e < edge + 4:
                c = mix(c, t.line, 0.6 * (1.0 - (e - 2) / (edge + 2)))
            px[y * n + x] = c
    return px


def skyTexture(t, h):
    px = [0] * (4 * h)
    for y in range(h):
        k = y / (h - 1)
        up = max(0.0, 1.0 - k * 2.0)
        c = mix(t.skyHorizon, t.skyTop, math.sqrt(up))
        for x in range(4):
            px[y * 4 + x] = c
    return px


def towerTexture(t, haze):
    w = TOWER_TEX_W
    h = TOWER_TEX_H
    px = [0] * (w * h)
    for y in range(h):
        for x in range(w):
            c = shade(t.tower, 0.8 + 0.35 * (1.0 - y / h))
            if x % 8 > 1 and y % 8 > 2:
                cell = (x // 8) * 7 + (y // 8) * 13
                r = ((cell * 2654435761) >> 7) & 7
                if r < 2:
                    c = mix(t.window, _WHITE, 0.35)
                elif r < 3:
                    c = mix(t.window, t.tower, 0.5)
                else:
                    c = shade(t.tower, 0.6)
                if y % 8 == 3:
                    c = mix(c, _WHITE, 0.18)
            elif y % 8 == 2:
                c = shade(c, 0.82)
            if x < 3:
                c = mix(c, t.rail, 0.5)
            px[y * w + x] = mix(c, t.skyHorizon, haze)
    return px


def deckTexture(t):
    n = 64
    px = [0] * (n * n)
    body = shade(t.tower, 0.45)
    for y in range(n):
        for x in range(n):
            c = shade(body, 1.1 - 0.5 * (y / n))
            if y < 3:
                c = mix(t.rail, _WHITE, 0.25)
            elif y < 6:
                c = mix(t.rail, body, 0.55)
            elif x % 16 == 0:
                c = shade(body, 0.6)
            elif y == 10 and 3 < x % 16 < 13:
                c = mix(t.window, _WHITE, 0.3)
            px[y * n + x] = c
    return px


def hazeTexture(t):
    h = 64
    px = [0] * (4 * h)
    for y in range(h):
        k = y / (h - 1)
        a = k * k * (3.0 - 2.0 * k)
        c = i32((t.skyHorizon & 0x00ffffff) | (int(a * 235.0) << 24))
        for x in range(4):
            px[y * 4 + x] = c
    return px


def holoTexture(a, b):
    n = 64
    a = i32(a)
    b = i32(b)
    px = [0] * (n * n)
    for y in range(n):
        for x in range(n):
            c = a if ((x + y) // 10) % 2 == 0 else b
            if y % 4 == 0:
                c = shade(c, 0.7)
            if x < 3 or x >= n - 3 or y < 3 or y >= n - 3:
                c = mix(a, _WHITE, 0.5)
            px[y * n + x] = c
    return px


def podTexture(body, light):
    n = 64
    body = i32(body)
    light = i32(light)
    px = [0] * (n * n)
    for y in range(n):
        for x in range(n):
            c = shade(body, 0.85 + 0.3 * (1.0 - y / n))
            if 14 < y < 26:
                c = mix(light, _WHITE, 0.25) if x % 12 < 9 else shade(body, 0.4)
            elif y == 40 or y == 41:
                c = light
            elif x % 32 == 0:
                c = shade(c, 0.6)
            px[y * n + x] = c
    return px


def hazardTexture(a, b):
    n = 32
    a = i32(a)
    b = i32(b)
    return [a if ((x + y) // 8) % 2 == 0 else b for y in range(n) for x in range(n)]


def shade(argb, k):
    r = min(255, int(((argb >> 16) & 0xff) * k))
    g = min(255, int(((argb >> 8) & 0xff) * k))
    b = min(255, int((argb & 0xff) * k))
    return i32((argb & 0xff000000) | (r << 16) | (g << 8) | b)
