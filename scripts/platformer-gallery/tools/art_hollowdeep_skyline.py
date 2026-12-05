#!/usr/bin/env python3
# Copyright (c) 2026, Codename One and/or its affiliates.
#
# Permission is hereby granted, free of charge, to any person obtaining a copy
# of this software and associated documentation files (the "Software"), to
# deal in the Software without restriction, including without limitation the
# rights to use, copy, modify, merge, publish, distribute, sublicense, and/or
# sell copies of the Software, and to permit persons to whom the Software is
# furnished to do so.
#
# THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
# IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
# FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
# AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
# LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING
# FROM, OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS
# IN THE SOFTWARE.
"""Procedural art for two platformer-gallery games, drawn with Pillow alone.

hd_* -- Hollowdeep, a Metroidvania in dark bioluminescent ruins.
ss_* -- Skyline Sprint, a neon rooftop auto-runner at night.

Technique follows scripts/ledge/tools/make-art.py: everything is drawn at
4x supersampling and reduced with LANCZOS, outlines are grown alpha masks,
glows are blurred alpha. 4 art pixels per world pixel, a tile is 64 px.
"""
import json
import math
import os
import random
import sys

from PIL import Image, ImageChops, ImageDraw, ImageFilter

HERE = os.path.dirname(os.path.abspath(__file__))
OUT = os.path.join(HERE, '..', 'common', 'src', 'main', 'resources')
SS = 4
T = 64


# ------------------------------------------------------------------ helpers
def big(w, h):
    return Image.new('RGBA', (w * SS, h * SS), (0, 0, 0, 0))


def small(img):
    return img.resize((img.width // SS, img.height // SS), Image.LANCZOS)


def S(v):
    return int(round(v * SS))


def pts(seq, ox=0, oy=0):
    return [((x + ox) * SS, (y + oy) * SS) for x, y in seq]


def mix(a, b, t):
    return tuple(int(a[i] + (b[i] - a[i]) * t) for i in range(3))


def lighten(c, t):
    return mix(c, (255, 255, 255), t)


def darken(c, t):
    return mix(c, (0, 0, 0), t)


def rgba(c, a=255):
    return (c[0], c[1], c[2], a)


def vgrad(w, h, top, bottom):
    g = Image.new('RGBA', (w, h))
    d = ImageDraw.Draw(g)
    for y in range(h):
        d.line([(0, y), (w, y)], fill=rgba(mix(top, bottom, y / max(1, h - 1))))
    return g


def outline(img, color, width):
    a = img.split()[3]
    grown = a.filter(ImageFilter.MaxFilter(width * 2 + 1))
    base = Image.new('RGBA', img.size, rgba(color))
    base.putalpha(grown)
    base.alpha_composite(img)
    return base


def soft_glow(img, color, radius, strength=1.0):
    a = img.split()[3].filter(ImageFilter.GaussianBlur(radius))
    if strength != 1.0:
        a = a.point(lambda v: min(255, int(v * strength)))
    g = Image.new('RGBA', img.size, rgba(color))
    g.putalpha(a)
    g.alpha_composite(img)
    return g


def rim(img, color, dx, dy, strength=200):
    """Rim light: paints the edge of the silhouette facing (-dx, -dy)."""
    a = img.split()[3]
    sh = ImageChops.offset(a, dx, dy)
    edge = ImageChops.subtract(a, sh).point(lambda v: v * strength // 255)
    layer = Image.new('RGBA', img.size, rgba(color))
    layer.putalpha(ImageChops.multiply(edge, a))
    out = img.copy()
    out.alpha_composite(layer)
    return out


def glow_layer(size, draw_fn, color, radius, strength=1.6):
    """A shape drawn at 1x, returned with a halo, for light sources."""
    img = big(*size)
    draw_fn(ImageDraw.Draw(img))
    return soft_glow(small(img), color, radius, strength)


def save(img, name):
    path = os.path.join(OUT, name)
    img.save(path, optimize=True)
    return path


def shape(w, h, draw_fn):
    m = Image.new('L', (w * SS, h * SS), 0)
    draw_fn(ImageDraw.Draw(m))
    return m


def capsule(d, p0, p1, w, color):
    d.line(pts([p0, p1]), fill=rgba(color) if len(color) == 3 else color, width=S(w))
    r = w / 2.0
    for (x, y) in (p0, p1):
        d.ellipse(pts([(x - r, y - r), (x + r, y + r)]), fill=rgba(color) if len(color) == 3 else color)


def ang_pt(p, a, length):
    r = math.radians(a)
    return (p[0] + math.sin(r) * length, p[1] + math.cos(r) * length)


def periodic_noise(width, octaves, rnd):
    terms = []
    for o in range(octaves):
        f = 2 ** o
        terms.append((f, rnd.uniform(0, math.tau), 1.0 / f))

    def fn(x):
        v = 0
        for f, ph, a in terms:
            v += math.sin(x / width * math.tau * f + ph) * a
        return v
    return fn


def wrap_rect(d, x0, y0, x1, y1, fill, w=1024):
    for o in (-w, 0, w):
        d.rectangle([x0 + o, y0, x1 + o, y1], fill=fill)


def wrap_poly(d, poly, fill, w=1024):
    for o in (-w, 0, w):
        d.polygon([(x + o, y) for x, y in poly], fill=fill)


def wrap_ellipse(d, box, fill, w=1024):
    x0, y0, x1, y1 = box
    for o in (-w, 0, w):
        d.ellipse([x0 + o, y0, x1 + o, y1], fill=fill)


SLOPES = {
    16: ((0, 64), (64, 0)),
    17: ((0, 0), (64, 64)),
    18: ((0, 64), (64, 32)),
    19: ((0, 32), (64, 0)),
    20: ((0, 0), (64, 32)),
    21: ((0, 32), (64, 64)),
}

# --------------------------------------------------------------- palettes
HD = dict(body=(30, 42, 64), gap=(12, 18, 32), line=(6, 10, 20), moss=(26, 96, 104),
          glow=(90, 255, 236), mag=(255, 70, 210), stone=(70, 86, 116), metal=(96, 112, 140))
SSP = dict(body=(46, 38, 72), gap=(24, 20, 42), line=(10, 8, 22), cope=(120, 110, 150),
           neon=(255, 50, 190), cyan=(60, 240, 255), win=(255, 210, 120), metal=(70, 66, 96))


# ------------------------------------------------------------------- tiles
def hd_body(rnd):
    img = vgrad(S(T), S(T), lighten(HD['body'], 0.05), darken(HD['body'], 0.1))
    d = ImageDraw.Draw(img)
    for row in range(4):
        y = row * 16
        off = 0 if row % 2 == 0 else 16
        for bx in range(-1, 3):
            x = bx * 32 + off
            t = ((row * 7 + (x % 64) * 3) % 5) / 5.0
            c = mix(HD['body'], HD['stone'], 0.1 + 0.18 * t)
            d.rectangle(pts([(x + 1, y + 1), (x + 31, y + 15)]), fill=rgba(c))
            d.line(pts([(x + 2, y + 2), (x + 30, y + 2)]), fill=rgba(lighten(c, 0.12)), width=S(1))
            d.line(pts([(x + 2, y + 14), (x + 30, y + 14)]), fill=rgba(darken(c, 0.2)), width=S(1))
    for _ in range(2):
        x0, y0 = rnd.uniform(8, 56), rnd.uniform(10, 54)
        seq = [(x0, y0)]
        for _k in range(3):
            x0 += rnd.uniform(-6, 6)
            y0 += rnd.uniform(2, 6)
            seq.append((x0, y0))
        d.line(pts(seq), fill=rgba(HD['gap']), width=S(1.2))
    for _ in range(3):
        x, y = rnd.uniform(4, 60), rnd.uniform(6, 60)
        r = rnd.uniform(0.8, 1.6)
        d.ellipse(pts([(x - r, y - r), (x + r, y + r)]), fill=rgba(HD['glow'], 110))
    return img


def ss_body(rnd):
    img = vgrad(S(T), S(T), lighten(SSP['body'], 0.04), darken(SSP['body'], 0.12))
    d = ImageDraw.Draw(img)
    d.line(pts([(0, 32), (64, 32)]), fill=rgba(SSP['gap']), width=S(1.5))
    d.line(pts([(32, 0), (32, 64)]), fill=rgba(darken(SSP['body'], 0.2)), width=S(1))
    for (x, y) in ((8, 10), (40, 10), (8, 42), (40, 42)):
        lit = rnd.random()
        if lit < 0.35:
            c = SSP['win']
        elif lit < 0.5:
            c = SSP['cyan']
        else:
            c = (30, 26, 50)
        d.rectangle(pts([(x, y), (x + 16, y + 14)]), fill=rgba(darken(SSP['body'], 0.35)))
        d.rectangle(pts([(x + 1.5, y + 1.5), (x + 14.5, y + 12.5)]), fill=rgba(c, 255 if lit < 0.5 else 255))
        if lit < 0.5:
            d.rectangle(pts([(x + 1.5, y + 8), (x + 14.5, y + 12.5)]), fill=rgba(darken(c, 0.25)))
        d.line(pts([(x + 8, y + 1.5), (x + 8, y + 12.5)]), fill=rgba(darken(SSP['body'], 0.35)), width=S(1))
    return img


def hd_cap(rnd, w):
    img = big(w, 24)
    d = ImageDraw.Draw(img)
    poly = [(0, 0), (w, 0), (w, 8)]
    x = w
    while x > 0:
        x2 = max(0, x - rnd.uniform(5, 10))
        poly.append(((x + x2) / 2, 8 + rnd.uniform(2, 7)))
        poly.append((x2, 8))
        x = x2
    d.polygon(pts(poly), fill=rgba(HD['moss']))
    d.rectangle(pts([(0, 0), (w, 3)]), fill=rgba(mix(HD['moss'], HD['glow'], 0.5)))
    d.line(pts([(0, 0.6), (w, 0.6)]), fill=rgba(HD['glow']), width=S(1.3))
    for i in range(w // 9):
        x = i * 9 + rnd.uniform(0, 6)
        y = rnd.uniform(4, 9)
        r = rnd.uniform(0.8, 1.5)
        c = HD['glow'] if rnd.random() < 0.8 else HD['mag']
        d.ellipse(pts([(x - r, y - r), (x + r, y + r)]), fill=rgba(c, 230))
    for i in range(w // 16):
        x = i * 16 + rnd.uniform(2, 12)
        h = rnd.uniform(4, 9)
        d.polygon(pts([(x, 1), (x + 1.5, -h), (x + 3, 1)]), fill=rgba(mix(HD['moss'], HD['glow'], 0.4)))
    return img


def ss_cap(rnd, w):
    img = big(w, 24)
    d = ImageDraw.Draw(img)
    d.rectangle(pts([(0, 0), (w, 9)]), fill=rgba(SSP['cope']))
    d.rectangle(pts([(0, 0), (w, 2.5)]), fill=rgba(lighten(SSP['cope'], 0.35)))
    d.rectangle(pts([(0, 9), (w, 11)]), fill=rgba(darken(SSP['body'], 0.4)))
    d.rectangle(pts([(0, 11), (w, 14)]), fill=rgba(SSP['neon']))
    d.line(pts([(0, 12.2), (w, 12.2)]), fill=rgba(lighten(SSP['neon'], 0.6)), width=S(1))
    for i in range(w // 16 + 1):
        d.line(pts([(i * 16, 2.5), (i * 16, 9)]), fill=rgba(darken(SSP['cope'], 0.25)), width=S(1))
    return img


def solid_cell(g, mask, rnd):
    top, right, bottom, left = mask & 1, mask & 2, mask & 4, mask & 8
    img = hd_body(rnd) if g == 'hd' else ss_body(rnd)
    d = ImageDraw.Draw(img)
    base = HD['body'] if g == 'hd' else SSP['body']
    edge = darken(base, 0.6)
    for side, on in (('l', left), ('r', right), ('b', bottom)):
        if not on:
            continue
        for k in range(10):
            a = int(150 * (1 - k / 10.0))
            if side == 'l':
                d.line(pts([(k, 0), (k, 64)]), fill=rgba(edge, a), width=SS)
            elif side == 'r':
                d.line(pts([(63 - k, 0), (63 - k, 64)]), fill=rgba(edge, a), width=SS)
            else:
                d.line(pts([(0, 63 - k), (64, 63 - k)]), fill=rgba(edge, a), width=SS)
        rc = HD['glow'] if g == 'hd' else SSP['cyan']
        if side == 'l':
            d.line(pts([(0.8, 0), (0.8, 64)]), fill=rgba(rc, 150 if g == 'ss' else 90), width=S(1.5))
        elif side == 'r':
            d.line(pts([(63.2, 0), (63.2, 64)]), fill=rgba(rc, 150 if g == 'ss' else 90), width=S(1.5))
    if top:
        img.alpha_composite(hd_cap(rnd, T) if g == 'hd' else ss_cap(rnd, T), (0, 0))
    if g == 'hd':
        m = Image.new('L', img.size, 255)
        md = ImageDraw.Draw(m)
        for (on, corner) in ((top and left, 'tl'), (top and right, 'tr'), (bottom and left, 'bl'), (bottom and right, 'br')):
            if not on:
                continue
            r = 10 if corner[0] == 't' else 8
            cx = r if corner[1] == 'l' else 64 - r
            cy = r if corner[0] == 't' else 64 - r
            x0 = 0 if corner[1] == 'l' else 64 - r
            y0 = 0 if corner[0] == 't' else 64 - r
            md.rectangle(pts([(x0, y0), (x0 + r, y0 + r)]), fill=0)
            md.ellipse(pts([(cx - r, cy - r), (cx + r, cy + r)]), fill=255)
        img.putalpha(ImageChops.multiply(img.split()[3], m))
    return small(img)


def slope_cell(g, idx, rnd):
    (x0, y0), (x1, y1) = SLOPES[idx]
    img = hd_body(rnd) if g == 'hd' else ss_body(rnd)
    m = shape(T, T, lambda d: d.polygon(pts([(x0, y0), (x1, y1), (64, 64), (0, 64)]), fill=255))
    d = ImageDraw.Draw(img)
    # cap band following the surface, built from the straight band by vertical shear
    band = hd_cap(rnd, T) if g == 'hd' else ss_cap(rnd, T)
    sheared = Image.new('RGBA', img.size, (0, 0, 0, 0))
    for x in range(0, S(T)):
        sy = y0 + (y1 - y0) * (x / float(S(T)))
        col = band.crop((x, 0, x + 1, band.height))
        sheared.alpha_composite(col, (x, S(sy) - S(1)))
    img.alpha_composite(sheared)
    img.putalpha(m)
    return small(img)


def ledge_cell(g, ends, rnd):
    img = big(T, T)
    d = ImageDraw.Draw(img)
    l = 3 if ends & 1 else -2
    r = 61 if ends & 2 else 66
    if g == 'hd':
        c = HD['stone']
        d.rounded_rectangle(pts([(l, 0), (r, 14)]), radius=S(3), fill=rgba(c))
        d.rectangle(pts([(l + 1, 0), (r - 1, 3)]), fill=rgba(lighten(c, 0.25)))
        d.line(pts([(l, 11), (r, 11)]), fill=rgba(darken(c, 0.35)), width=S(2))
        for x in (16, 48):
            d.polygon(pts([(x - 5, 14), (x + 5, 14), (x + 2, 24), (x - 2, 24)]), fill=rgba(darken(c, 0.3)))
        d.line(pts([(l + 1, 0.6), (r - 1, 0.6)]), fill=rgba(HD['glow']), width=S(1.2))
        for x in (8, 40):
            if l < x < r - 10:
                d.line(pts([(x, 7), (x + 4, 5), (x + 8, 7), (x + 12, 5)]), fill=rgba(HD['glow'], 200), width=S(1.2))
        out = outline(small(img), HD['line'], 1)
    else:
        c = SSP['metal']
        d.rectangle(pts([(l, 0), (r, 6)]), fill=rgba(lighten(c, 0.2)))
        d.rectangle(pts([(l, 0), (r, 1.5)]), fill=rgba(lighten(c, 0.5)))
        d.rectangle(pts([(l, 6), (r, 9)]), fill=rgba(SSP['cyan']))
        for x in range(-8, 72, 8):
            if l - 2 < x < r:
                d.line(pts([(x, 9), (x + 8, 18)]), fill=rgba(darken(c, 0.1)), width=S(1.5))
                d.line(pts([(x + 8, 9), (x, 18)]), fill=rgba(darken(c, 0.1)), width=S(1.5))
        d.rectangle(pts([(l, 17), (r, 19)]), fill=rgba(c))
        out = outline(small(img), SSP['line'], 1)
    return out


def ladder_cell(g):
    img = big(T, T)
    d = ImageDraw.Draw(img)
    if g == 'hd':
        c = HD['metal']
        for x in (14, 45):
            d.rectangle(pts([(x, -2), (x + 5, 66)]), fill=rgba(c))
            d.line(pts([(x + 1, 0), (x + 1, 64)]), fill=rgba(lighten(c, 0.3)), width=S(1))
        for y in (8, 29, 50):
            d.rectangle(pts([(19, y), (45, y + 4)]), fill=rgba(darken(c, 0.15)))
            d.ellipse(pts([(30, y + 0.5), (34, y + 3.5)]), fill=rgba(HD['glow']))
        out = small(img)
        out = soft_glow(outline(out, HD['line'], 1), HD['glow'], 1.5, 0.25)
    else:
        c = (60, 56, 84)
        for x in (12, 48):
            d.rectangle(pts([(x, -2), (x + 4, 66)]), fill=rgba(c))
            d.line(pts([(x + 3, 0), (x + 3, 64)]), fill=rgba(SSP['neon'], 180), width=S(1))
        for y in (6, 22, 38, 54):
            d.rectangle(pts([(16, y), (48, y + 3)]), fill=rgba(lighten(c, 0.15)))
            d.line(pts([(16, y), (48, y)]), fill=rgba(lighten(c, 0.45)), width=S(0.8))
        out = outline(small(img), SSP['line'], 1)
    return out


def hazard_cell(g):
    img = big(T, T)
    d = ImageDraw.Draw(img)
    if g == 'hd':
        d.rectangle(pts([(0, 54), (64, 64)]), fill=rgba(darken(HD['body'], 0.2)))
        spikes = [(2, 14, 30), (14, 22, 18), (26, 30, 26), (38, 20, 16), (50, 14, 28)]
        for x, wdt, top in spikes:
            c = HD['mag']
            d.polygon(pts([(x, 56), (x + wdt * 0.5, top), (x + wdt, 56)]), fill=rgba(darken(c, 0.35)))
            d.polygon(pts([(x + wdt * 0.3, 56), (x + wdt * 0.5, top), (x + wdt * 0.55, 56)]), fill=rgba(lighten(c, 0.55)))
        out = small(img)
        out = soft_glow(outline(out, HD['line'], 1), HD['mag'], 4, 0.7)
    else:
        d.rectangle(pts([(0, 54), (64, 64)]), fill=rgba(SSP['metal']))
        d.rectangle(pts([(0, 54), (64, 56)]), fill=rgba(lighten(SSP['metal'], 0.4)))
        for x in (6, 58):
            d.rectangle(pts([(x - 3, 20), (x + 3, 56)]), fill=rgba((40, 36, 60)))
            d.rectangle(pts([(x - 4, 16), (x + 4, 22)]), fill=rgba((250, 210, 40)))
        base = img.copy()
        arcs = big(T, T)
        da = ImageDraw.Draw(arcs)
        rnd = random.Random(27)
        for yy in (26, 38, 48):
            seq = [(8, yy)]
            for k in range(1, 8):
                seq.append((8 + k * 6.5, yy + rnd.uniform(-5, 5)))
            seq.append((56, yy))
            da.line(pts(seq), fill=rgba(SSP['cyan']), width=S(2))
            da.line(pts(seq), fill=rgba((235, 255, 255)), width=S(0.8))
        a = soft_glow(small(arcs), SSP['cyan'], 3, 1.4)
        out = outline(small(base), SSP['line'], 1)
        out.alpha_composite(a)
    return out


def water_cell(g, surface):
    img = big(T, T)
    d = ImageDraw.Draw(img)
    body = (20, 120, 140, 150) if g == 'hd' else (60, 30, 120, 160)
    hi = HD['glow'] if g == 'hd' else SSP['neon']
    top = 8 if surface else -2
    poly = [(0, 64), (0, top)]
    for i in range(17):
        poly.append((i * 4, top + (2.5 * math.sin(i * math.pi / 4)) if surface else top))
    poly += [(64, 64)]
    d.polygon(pts(poly), fill=body)
    if surface:
        d.line(pts(poly[1:-1]), fill=rgba(hi, 230), width=S(2))
    rnd = random.Random(surface * 7 + (g == 'hd'))
    for _ in range(4):
        x, y = rnd.uniform(4, 54), rnd.uniform(18, 60)
        d.line(pts([(x, y), (x + rnd.uniform(5, 10), y)]), fill=rgba(hi, 70), width=S(1))
    return small(img)


def make_platform(g):
    plat = big(3 * T, 32)
    d = ImageDraw.Draw(plat)
    if g == 'hd':
        c = HD['stone']
        d.rounded_rectangle(pts([(3, 2), (189, 22)]), radius=S(5), fill=rgba(c))
        d.rectangle(pts([(6, 2), (186, 5)]), fill=rgba(lighten(c, 0.3)))
        d.line(pts([(6, 2.6), (186, 2.6)]), fill=rgba(HD['glow']), width=S(1))
        for x in (64, 128):
            d.line(pts([(x, 6), (x, 21)]), fill=rgba(darken(c, 0.35)), width=S(1.5))
        d.polygon(pts([(84, 22), (108, 22), (100, 30), (92, 30)]), fill=rgba(darken(c, 0.25)))
        for x in (20, 152):
            d.line(pts([(x, 13), (x + 5, 9), (x + 10, 13), (x + 15, 9), (x + 20, 13)]), fill=rgba(HD['glow']), width=S(1.5))
        d.ellipse(pts([(91, 9), (101, 19)]), fill=rgba(HD['mag']))
        out = soft_glow(outline(small(plat), HD['line'], 2), HD['glow'], 3, 0.5)
    else:
        c = SSP['metal']
        d.polygon(pts([(2, 4), (190, 4), (184, 20), (8, 20)]), fill=rgba(c))
        d.rectangle(pts([(2, 4), (190, 8)]), fill=rgba(lighten(c, 0.4)))
        d.rectangle(pts([(8, 15), (184, 18)]), fill=rgba(SSP['cyan']))
        for x in (30, 162):
            d.ellipse(pts([(x - 10, 20), (x + 10, 28)]), fill=rgba(SSP['neon']))
            d.ellipse(pts([(x - 5, 22), (x + 5, 26)]), fill=rgba((255, 220, 250)))
        out = soft_glow(outline(small(plat), SSP['line'], 2), SSP['neon'], 3, 0.6)
    save(out, '%s_platform.png' % g)


def make_tiles(g):
    rnd = random.Random('tiles' + g)
    atlas = Image.new('RGBA', (8 * T, 4 * T), (0, 0, 0, 0))
    cells = {}
    for mask in range(16):
        cells[mask] = solid_cell(g, mask, rnd)
    for idx in SLOPES:
        cells[idx] = slope_cell(g, idx, rnd)
    for e in range(4):
        cells[22 + e] = ledge_cell(g, e, rnd)
    cells[26] = ladder_cell(g)
    cells[27] = hazard_cell(g)
    cells[28] = water_cell(g, True)
    cells[29] = water_cell(g, False)
    for i, c in cells.items():
        atlas.alpha_composite(c, ((i % 8) * T, (i // 8) * T))
    save(atlas, '%s_tiles.png' % g)
    make_platform(g)


# -------------------------------------------------------------------- heroes
# A pose: legs = ((thigh, knee), (thigh, knee)) back then front; angles are
# degrees from straight down, positive is forward (right); a knee bends the
# shin backwards. arms = ((upper, elbow), ...) with the forearm bending
# forwards. tilt leans the torso forward.
HERO_TAGS = [('idle', ['idle0', 'idle1', 'idle2'], 260),
             ('run', ['run%d' % k for k in range(6)], 80),
             ('jump', ['jump'], 100), ('fall', ['fall'], 100), ('crouch', ['crouch'], 100),
             ('climb', ['climb0', 'climb1'], 160), ('hurt', ['hurt'], 100),
             ('dash', ['dash'], 100), ('wall', ['wall'], 100)]
HD_EXTRA = [('aim_up', ['aim_up'], 100), ('aim_diag', ['aim_diag'], 100)]


def pose(g, name):
    hd = g == 'hd'
    p = dict(legs=((-5, 4), (6, 4)), arms=((-8, 18), (25, 55) if hd else (8, 25)),
             tilt=2, back=False, speed=0.25, lift=0, fx=None, hurt=False, aim=None, phase=0)
    if name.startswith('idle'):
        k = int(name[-1])
        kn = (3, 10, 6)[k]
        p.update(legs=((-5, kn), (6, kn)), speed=0.2, phase=k)
        if hd:
            p['arms'] = ((-8, 18 + k * 3), (28, 58))
        else:
            p['arms'] = ((-6 - k, 22 + k * 3), (10 + k, 28))
    elif name.startswith('run'):
        k = int(name[-1])
        ph = k / 6.0 * math.tau
        def leg(f):
            th = 42 * math.sin(f)
            kn = 18 + 85 * max(0.0, math.cos(f))
            return (th, kn)
        sw = 55 if not hd else 40
        p.update(legs=(leg(ph + math.pi), leg(ph)), tilt=8 if hd else 16, speed=1.0,
                 lift=3.5 * abs(math.cos(ph)), phase=k)
        a_back = (sw * math.sin(ph), 70)
        a_front = (80, 15) if hd else (-sw * math.sin(ph), 80)
        p['arms'] = (a_back, a_front)
    elif name == 'jump':
        p.update(legs=((-15, 55), (40, 95)), tilt=4, speed=0.7, lift=4,
                 arms=((-60, 50), (95, 10)) if hd else ((-50, 40), (155, 25)))
    elif name == 'fall':
        p.update(legs=((-18, 25), (22, 35)), tilt=0, speed=0.9, lift=2,
                 arms=((-120, 30), (70, 15)) if hd else ((-125, 40), (125, 35)))
    elif name == 'crouch':
        if hd:
            p.update(legs=((65, 135), (80, 150)), tilt=24, arms=((-5, 50), (75, 20)), speed=0.2)
        else:
            p.update(legs=((35, 95), (82, 0)), tilt=-50, speed=1.0,
                     arms=((-35, 0), (110, 30)), fx='slide')
    elif name.startswith('climb'):
        k = int(name[-1])
        p.update(back=True, legs=((-4, 10 + 50 * k), (4, 60 - 50 * k)), tilt=0, speed=0.2,
                 arms=((-170 if k else -150, -15), (150 if k else 170, 15)), lift=0)
    elif name == 'hurt':
        p.update(legs=((-22, 25), (28, 40)), tilt=-20, hurt=True, speed=0.6, lift=3,
                 arms=((-130, 30), (150, 20)) if hd else ((-130, 30), (140, 30)))
    elif name == 'dash':
        p.update(legs=((-55, 40), (35, 80)), tilt=32, speed=1.5, fx='dash',
                 arms=((-85, 10), (90, 0)) if hd else ((-80, 10), (-60, 20)))
    elif name == 'wall':
        p.update(legs=((-55, 70), (-15, 55)), tilt=-8, speed=0.5, lift=4,
                 arms=((-150, 25), (60, 50)) if hd else ((-150, 25), (40, 60)))
    elif name == 'aim_up':
        p.update(arms=((-10, 18), (180, 0)), tilt=-4)
    elif name == 'aim_diag':
        p.update(arms=((-10, 18), (130, 0)), tilt=0)
    return p


def skeleton(p):
    TH, SH, TORSO = 15.0, 15.0, 25.0
    hip = (64.0, 0.0)
    legs = []
    for th, kn in p['legs']:
        knee = ang_pt(hip, th, TH)
        foot = ang_pt(knee, th - kn, SH)
        legs.append((knee, foot, th - kn))
    low = max(f[1][1] for f in legs)
    dy = 125.0 - low - p['lift']
    sk = {'hip': (hip[0], hip[1] + dy)}
    sk['legs'] = [((k[0], k[1] + dy), (f[0], f[1] + dy), a) for k, f, a in legs]
    t = math.radians(p['tilt'])
    h = sk['hip']
    sk['neck'] = (h[0] + math.sin(t) * TORSO, h[1] - math.cos(t) * TORSO)
    sk['shoulder'] = (h[0] + math.sin(t) * TORSO * 0.86, h[1] - math.cos(t) * TORSO * 0.86)
    sk['head'] = (sk['neck'][0] + math.sin(t) * 11, sk['neck'][1] - math.cos(t) * 11)
    arms = []
    for up, el in p['arms']:
        elbow = ang_pt(sk['shoulder'], up, 12)
        hand = ang_pt(elbow, up + el, 12)
        arms.append((elbow, hand, up + el))
    sk['arms'] = arms
    # centre the figure horizontally on its torso
    return sk


def foot(d, f, a, c, sole, length=8.0):
    # a boot drawn as a capsule pointing forward from the ankle
    fa = a + 90 if abs(a) < 120 else a + 90
    tip = ang_pt(f, max(60, min(120, fa)), length)
    capsule(d, f, tip, 7, c)
    d.line(pts([(f[0] - 2, f[1] + 3), (tip[0] + 2, tip[1] + 3)]), fill=rgba(sole), width=S(2))


def draw_hd_hero(p, sk):
    img = big(128, 128)
    d = ImageDraw.Draw(img)
    arm, arm_d = (104, 124, 164), (58, 70, 102)
    plate, plate_l = (132, 154, 196), (196, 214, 240)
    suit = (40, 48, 74)
    glow = HD['glow']
    sh, hip = sk['shoulder'], sk['hip']

    def leg(i, dark):
        knee, f, a = sk['legs'][i]
        c = darken(arm, 0.35) if dark else arm
        capsule(d, hip, knee, 11, darken(suit, 0.2) if dark else suit)
        capsule(d, knee, f, 11, c)
        d.ellipse(pts([(knee[0] - 4, knee[1] - 4), (knee[0] + 4, knee[1] + 4)]), fill=rgba(darken(plate, 0.3) if dark else plate))
        foot(d, f, a, darken(arm_d, 0.3) if dark else arm_d, glow if not dark else darken(glow, 0.5))

    def back_arm():
        e, hnd, _ = sk['arms'][0]
        capsule(d, sh, e, 8, darken(suit, 0.3))
        capsule(d, e, hnd, 8, darken(arm, 0.4))
        d.ellipse(pts([(hnd[0] - 3.5, hnd[1] - 3.5), (hnd[0] + 3.5, hnd[1] + 3.5)]), fill=rgba(darken(arm, 0.5)))

    def cannon():
        e, hnd, a = sk['arms'][1]
        capsule(d, sh, e, 8, suit)
        tip = ang_pt(e, a, 19)
        capsule(d, e, tip, 12, plate)
        d.line(pts([ang_pt(e, a, 3), ang_pt(e, a, 16)]), fill=rgba(plate_l), width=S(3))
        r = math.radians(a)
        nx, ny = math.cos(r), -math.sin(r)
        mid = ang_pt(e, a, 9)
        d.line(pts([(mid[0] - nx * 6, mid[1] - ny * 6), (mid[0] + nx * 6, mid[1] + ny * 6)]), fill=rgba(arm_d), width=S(2))
        d.ellipse(pts([(tip[0] - 4, tip[1] - 4), (tip[0] + 4, tip[1] + 4)]), fill=rgba(glow))
        d.ellipse(pts([(tip[0] - 2, tip[1] - 2), (tip[0] + 2, tip[1] + 2)]), fill=rgba((230, 255, 255)))
        # shoulder pauldron
        d.ellipse(pts([(sh[0] - 7, sh[1] - 6), (sh[0] + 7, sh[1] + 6)]), fill=rgba(plate))
        d.chord(pts([(sh[0] - 7, sh[1] - 6), (sh[0] + 7, sh[1] + 6)]), 190, 350, fill=rgba(plate_l))

    def front_arm_climb():
        e, hnd, _ = sk['arms'][1]
        capsule(d, sh, e, 8, suit)
        capsule(d, e, hnd, 8, arm)

    if p['back']:
        leg(0, True)
        leg(1, False)
    else:
        back_arm()
        leg(0, True)
    # backpack with a light
    t = math.radians(p['tilt'])
    bx, by = sk['hip'][0] - 7 * math.cos(t) + math.sin(t) * 15, sk['hip'][1] - math.cos(t) * 15 - math.sin(t) * 7
    d.rounded_rectangle(pts([(bx - 6, by - 9), (bx + 4, by + 7)]), radius=S(3), fill=rgba(arm_d))
    d.ellipse(pts([(bx - 4, by - 6), (bx - 1, by - 3)]), fill=rgba(HD['mag']))
    # torso
    capsule(d, hip, sk['neck'], 20, suit)
    cx = (hip[0] + sk['neck'][0]) / 2 + math.sin(t) * 2
    cy = (hip[1] + sk['neck'][1]) / 2 - 2
    chest = [(cx - 8, cy - 9), (cx + 9, cy - 9), (cx + 8, cy + 4), (cx, cy + 8), (cx - 8, cy + 4)]
    rc = [(cx + (x - cx) * math.cos(t) - (y - cy) * math.sin(t), cy + (x - cx) * math.sin(t) + (y - cy) * math.cos(t)) for x, y in chest]
    d.polygon(pts(rc), fill=rgba(plate))
    d.ellipse(pts([(cx - 1, cy - 4), (cx + 4, cy + 1)]), fill=rgba(glow))
    capsule(d, (hip[0] - 7, hip[1] - 1), (hip[0] + 7, hip[1] - 1), 5, arm_d)
    if not p['back']:
        leg(1, False)
    # helmet
    hx, hy = sk['head']
    d.ellipse(pts([(hx - 14, hy - 14), (hx + 14, hy + 13)]), fill=rgba(plate))
    d.chord(pts([(hx - 14, hy - 14), (hx + 14, hy + 13)]), 200, 300, fill=rgba(plate_l))
    d.polygon(pts([(hx - 6, hy - 14), (hx - 2, hy - 20), (hx + 2, hy - 13)]), fill=rgba(plate))
    if p['back']:
        d.line(pts([(hx - 10, hy + 2), (hx + 10, hy + 2)]), fill=rgba(arm_d), width=S(2))
        d.ellipse(pts([(hx - 2, hy - 6), (hx + 2, hy - 2)]), fill=rgba(glow))
    else:
        vis = [(hx - 1, hy - 5), (hx + 13, hy - 4), (hx + 14, hy + 2), (hx + 9, hy + 6), (hx - 1, hy + 4)]
        d.polygon(pts(vis), fill=rgba((20, 30, 50)))
        inner = [(hx + 1, hy - 3), (hx + 12, hy - 2.5), (hx + 12.5, hy + 1.5), (hx + 8, hy + 4), (hx + 1, hy + 2.5)]
        d.polygon(pts(inner), fill=rgba((255, 120, 230) if p['hurt'] else glow))
        d.line(pts([(hx + 3, hy - 1.5), (hx + 11, hy - 1)]), fill=rgba((240, 255, 255)), width=S(1.2))
    if p['back']:
        back_arm()
        front_arm_climb()
    else:
        cannon()
    out = small(img)
    out = outline(out, HD['line'], 2)
    out = rim(out, glow, 2, 2, 150)
    # visor and muzzle halo
    halo = big(128, 128)
    hd_ = ImageDraw.Draw(halo)
    if not p['back']:
        hd_.ellipse(pts([(hx + 2, hy - 4), (hx + 12, hy + 4)]), fill=rgba(glow))
        e, hnd, a = sk['arms'][1]
        tip = ang_pt(e, a, 19)
        hd_.ellipse(pts([(tip[0] - 4, tip[1] - 4), (tip[0] + 4, tip[1] + 4)]), fill=rgba(glow))
    hl = small(halo).filter(ImageFilter.GaussianBlur(4))
    res = Image.new('RGBA', (128, 128), (0, 0, 0, 0))
    res.alpha_composite(hl)
    res.alpha_composite(out)
    if p['fx'] == 'dash':
        res = add_speed_lines(res, glow)
    return res


def add_speed_lines(img, color, ys=(50, 64, 78, 92, 104)):
    fx = big(128, 128)
    d = ImageDraw.Draw(fx)
    for i, y in enumerate(ys):
        x1 = 34 + (i % 2) * 6
        d.line(pts([(x1 - 26 + i * 3, y), (x1, y)]), fill=rgba(color, 170), width=S(2))
    lay = small(fx)
    lay.alpha_composite(img)
    return lay


def scarf(d, start, speed, phase, tilt):
    n = 11
    seg = 3.2 + 2.8 * min(speed, 1.2)
    droop = max(0.0, 80 - speed * 80)
    path = [start]
    x, y = start
    for i in range(1, n):
        a = math.radians(droop + 6 * math.sin(i * 0.9 + phase * 1.3))
        x -= math.cos(a) * seg
        y += math.sin(a) * seg + math.sin(i * 1.1 + phase) * 1.4 * speed
        path.append((x, y))
    for i in range(n - 1):
        w = 8 - i * 0.55
        c = mix(SSP['neon'], (255, 140, 230), i / float(n))
        capsule(d, path[i], path[i + 1], max(2, w), rgba(c, int(255 - 150 * i / float(n))))
    return path


def draw_ss_hero(p, sk):
    img = big(128, 128)
    d = ImageDraw.Draw(img)
    hood, hood_d = (82, 70, 128), (50, 42, 84)
    pants, pants_d = (34, 44, 82), (22, 28, 54)
    shoe, sole = (236, 236, 248), SSP['cyan']
    skin = (232, 186, 150)
    sh, hip = sk['shoulder'], sk['hip']
    t = math.radians(p['tilt'])
    # glowing scarf trail first so the body overlaps it
    sc = big(128, 128)
    scarf(ImageDraw.Draw(sc), (sk['neck'][0] - 2, sk['neck'][1] + 1), p['speed'], p['phase'], p['tilt'])
    scl = soft_glow(small(sc), SSP['neon'], 4, 1.3)

    def leg(i, dark):
        knee, f, a = sk['legs'][i]
        capsule(d, hip, knee, 9, pants_d if dark else pants)
        capsule(d, knee, f, 8, pants_d if dark else pants)
        foot(d, f, a, darken(shoe, 0.4) if dark else shoe, darken(sole, 0.4) if dark else sole, 9)

    def arm(i, dark):
        e, hnd, _ = sk['arms'][i]
        capsule(d, sh, e, 7, hood_d if dark else hood)
        capsule(d, e, hnd, 6, hood_d if dark else hood)
        d.ellipse(pts([(hnd[0] - 3, hnd[1] - 3), (hnd[0] + 3, hnd[1] + 3)]), fill=rgba(darken(skin, 0.4) if dark else skin))

    if not p['back']:
        arm(0, True)
    leg(0, True)
    capsule(d, hip, sk['neck'], 16, hood)
    # hoodie front stripe
    cx = (hip[0] + sk['neck'][0]) / 2
    cy = (hip[1] + sk['neck'][1]) / 2
    d.line(pts([(cx + 5 * math.cos(t) + math.sin(t) * 8, cy - 8 * math.cos(t) + 5 * math.sin(t)),
                (cx + 5 * math.cos(t) - math.sin(t) * 8, cy + 8 * math.cos(t) + 5 * math.sin(t))]),
           fill=rgba(SSP['cyan']), width=S(1.6))
    capsule(d, (hip[0] - 7, hip[1] + 1), (hip[0] + 7, hip[1] + 1), 6, hood_d)
    leg(1, False)
    hx, hy = sk['head']
    # hood: round with a peak trailing back
    d.polygon(pts([(hx - 6, hy - 11), (hx - 19, hy - 2 + 3 * p['speed']), (hx - 8, hy + 8)]), fill=rgba(hood))
    d.ellipse(pts([(hx - 12, hy - 13), (hx + 12, hy + 12)]), fill=rgba(hood))
    if p['back']:
        d.ellipse(pts([(hx - 9, hy - 10), (hx + 9, hy + 9)]), fill=rgba(hood_d))
    else:
        d.chord(pts([(hx - 12, hy - 13), (hx + 12, hy + 12)]), 200, 290, fill=rgba(lighten(hood, 0.2)))
        d.ellipse(pts([(hx - 1, hy - 8), (hx + 12, hy + 9)]), fill=rgba((18, 14, 32)))
        d.ellipse(pts([(hx + 1, hy - 4), (hx + 11, hy + 8)]), fill=rgba(skin))
        d.rectangle(pts([(hx + 1, hy + 2), (hx + 12, hy + 9)]), fill=rgba(SSP['neon']))
        if p['hurt']:
            d.line(pts([(hx + 5, hy - 2), (hx + 9, hy + 1)]), fill=rgba((20, 10, 30)), width=S(1.4))
            d.line(pts([(hx + 9, hy - 2), (hx + 5, hy + 1)]), fill=rgba((20, 10, 30)), width=S(1.4))
        else:
            d.rectangle(pts([(hx + 6, hy - 2), (hx + 9, hy + 0.5)]), fill=rgba((20, 10, 30)))
    if p['back']:
        arm(0, False)
    arm(1, False)
    out = small(img)
    out = outline(out, SSP['line'], 2)
    out = rim(out, SSP['cyan'], 2, 1, 170)
    res = Image.new('RGBA', (128, 128), (0, 0, 0, 0))
    res.alpha_composite(scl)
    res.alpha_composite(out)
    if p['fx'] in ('dash', 'slide') or (p['speed'] >= 1.0 and not p['back']):
        res = add_speed_lines(res, SSP['cyan'], ys=(62, 84, 104) if p['fx'] != 'dash' else (48, 64, 80, 96, 110))
    return res


def make_hero(g):
    tags = HERO_TAGS + (HD_EXTRA if g == 'hd' else [])
    frames, meta_frames, meta_tags = [], [], []
    for tag, names, dur in tags:
        a = len(frames)
        for nm in names:
            p = pose(g, nm)
            sk = skeleton(p)
            img = draw_hd_hero(p, sk) if g == 'hd' else draw_ss_hero(p, sk)
            meta_frames.append({'filename': '%s_hero %s.png' % (g, nm),
                                'frame': {'x': len(frames) * 128, 'y': 0, 'w': 128, 'h': 128},
                                'rotated': False, 'trimmed': False,
                                'spriteSourceSize': {'x': 0, 'y': 0, 'w': 128, 'h': 128},
                                'sourceSize': {'w': 128, 'h': 128}, 'duration': dur})
            frames.append(img)
        meta_tags.append({'name': tag, 'from': a, 'to': len(frames) - 1, 'direction': 'forward'})
    sheet_img = Image.new('RGBA', (128 * len(frames), 128), (0, 0, 0, 0))
    for i, f in enumerate(frames):
        sheet_img.alpha_composite(f, (i * 128, 0))
    save(sheet_img, '%s_hero.png' % g)
    doc = {'frames': meta_frames,
           'meta': {'app': 'https://www.aseprite.org/', 'version': '1.3', 'image': '%s_hero.png' % g,
                    'format': 'RGBA8888', 'size': {'w': sheet_img.width, 'h': 128}, 'scale': '1',
                    'frameTags': meta_tags}}
    with open(os.path.join(OUT, '%s_hero.json' % g), 'w') as fh:
        json.dump(doc, fh, indent=1)
        fh.write('\n')
    return meta_tags


# ------------------------------------------------------------------- enemies
def strip(frames):
    w = frames[0].width
    out = Image.new('RGBA', (w * len(frames), frames[0].height), (0, 0, 0, 0))
    for i, f in enumerate(frames):
        out.alpha_composite(f, (i * w, 0))
    return out


def finish(img, line, glow_color=None, glow_r=3, rim_color=None):
    out = outline(small(img), line, 2)
    if rim_color:
        out = rim(out, rim_color, 2, 2, 140)
    if glow_color:
        out = soft_glow(out, glow_color, glow_r, 0.5)
    return out


def hd_crawler(k):
    W = 96
    img = big(W, W)
    d = ImageDraw.Draw(img)
    shell, shell_l = (52, 66, 100), (110, 132, 176)
    ph = k / 4.0 * math.tau
    by = 64 + math.sin(ph * 2) * 1
    for i in range(4):
        x = 26 + i * 14
        sw = 6 * math.sin(ph + i * math.pi / 2)
        d.line(pts([(x, by + 6), (x + sw - 4, by + 18), (x + sw - 2, 92)]), fill=rgba((30, 36, 58)), width=S(4))
    d.chord(pts([(14, by - 26), (82, by + 18)]), 180, 360, fill=rgba(shell))
    d.rectangle(pts([(16, by - 4), (80, by + 8)]), fill=rgba((36, 44, 70)))
    for i, x in enumerate((30, 46, 62)):
        d.arc(pts([(x - 16, by - 24), (x + 16, by + 14)]), 200, 340, fill=rgba(shell_l), width=S(2))
    d.chord(pts([(20, by - 24), (60, by - 2)]), 190, 300, fill=rgba(shell_l))
    for i in range(3):
        x = 30 + i * 14
        d.polygon(pts([(x, by - 18 - (i == 1) * 2), (x + 4, by - 30), (x + 7, by - 18)]), fill=rgba(HD['mag']))
    d.ellipse(pts([(70, by - 12), (92, by + 8)]), fill=rgba((40, 50, 80)))
    d.ellipse(pts([(78, by - 6), (88, by + 3)]), fill=rgba(HD['mag']))
    d.ellipse(pts([(82, by - 4), (86, by)]), fill=rgba((255, 230, 250)))
    d.line(pts([(84, by + 6), (94, by + 12)]), fill=rgba((30, 36, 58)), width=S(3))
    return finish(img, HD['line'], HD['mag'], 3, HD['glow'])


def hd_wisp(k):
    W = 96
    img = big(W, W)
    d = ImageDraw.Draw(img)
    ph = k / 4.0 * math.tau
    cy = 44 + math.sin(ph) * 4
    for i in range(6):
        t = i / 6.0
        r = 16 * (1 - t) + 2
        x = 46 - i * 6
        y = cy + 10 + i * 5 + math.sin(ph + i) * 4
        d.ellipse(pts([(x - r, y - r), (x + r, y + r)]), fill=rgba(mix((80, 220, 255), (90, 60, 200), t), int(220 - t * 120)))
    d.ellipse(pts([(30, cy - 18), (66, cy + 18)]), fill=rgba((120, 240, 255)))
    d.ellipse(pts([(36, cy - 13), (60, cy + 11)]), fill=rgba((220, 255, 255)))
    d.ellipse(pts([(50, cy - 6), (55, cy + 1)]), fill=rgba((20, 30, 80)))
    d.ellipse(pts([(57, cy - 6), (62, cy + 1)]), fill=rgba((20, 30, 80)))
    out = small(img)
    return soft_glow(soft_glow(out, (80, 220, 255), 6, 1.2), (120, 80, 255), 12, 0.6)


def hd_sentry(k):
    W = 96
    img = big(W, W)
    d = ImageDraw.Draw(img)
    st = HD['stone']
    d.rounded_rectangle(pts([(14, 30), (82, 94)]), radius=S(10), fill=rgba(darken(st, 0.2)))
    d.rounded_rectangle(pts([(20, 36), (76, 90)]), radius=S(8), fill=rgba(st))
    for a in range(0, 360, 45):
        p0 = ang_pt((48, 63), a, 24)
        d.ellipse(pts([(p0[0] - 2, p0[1] - 2), (p0[0] + 2, p0[1] + 2)]), fill=rgba(lighten(st, 0.3)))
    d.ellipse(pts([(30, 45), (66, 81)]), fill=rgba((16, 20, 36)))
    open_ = k == 1
    d.ellipse(pts([(34, 49 if open_ else 59), (62, 77 if open_ else 67)]), fill=rgba(HD['mag'] if open_ else darken(HD['mag'], 0.4)))
    if open_:
        d.ellipse(pts([(44, 56), (56, 70)]), fill=rgba((255, 230, 250)))
        d.ellipse(pts([(49, 59), (55, 67)]), fill=rgba((40, 0, 40)))
    d.rectangle(pts([(64, 58), (90, 68)]), fill=rgba(HD['metal']))
    d.rectangle(pts([(86, 56), (92, 70)]), fill=rgba(lighten(HD['metal'], 0.3)))
    return finish(img, HD['line'], HD['mag'] if open_ else None, 4, HD['glow'])


def hd_brute(k):
    W = 160
    img = big(W, W)
    d = ImageDraw.Draw(img)
    st, stl, std = (64, 78, 104), (112, 130, 160), (36, 44, 64)
    ph = k / 4.0 * math.tau
    bob = abs(math.sin(ph)) * 3
    l1 = math.sin(ph) * 10
    for x, sw, c in ((58, -l1, std), (98, l1, st)):
        d.rounded_rectangle(pts([(x - 13 + sw, 120), (x + 13 + sw, 158)]), radius=S(5), fill=rgba(c))
        d.rounded_rectangle(pts([(x - 17 + sw, 150), (x + 19 + sw, 159)]), radius=S(3), fill=rgba(darken(c, 0.2)))
    top = 40 + bob
    d.rounded_rectangle(pts([(42, 92 + bob), (40 + 78, 128 + bob)]), radius=S(10), fill=rgba(std))
    d.polygon(pts([(30, top + 24), (130, top + 14), (138, top + 70), (112, top + 92), (44, top + 92), (24, top + 66)]), fill=rgba(st))
    d.polygon(pts([(36, top + 28), (124, top + 19), (118, top + 36), (40, top + 42)]), fill=rgba(stl))
    d.line(pts([(70, top + 46), (78, top + 62), (72, top + 78)]), fill=rgba(HD['mag']), width=S(2))
    d.ellipse(pts([(84, top + 46), (106, top + 68)]), fill=rgba(HD['glow']))
    d.ellipse(pts([(90, top + 52), (100, top + 62)]), fill=rgba((230, 255, 255)))
    d.rounded_rectangle(pts([(80, top - 2), (124, top + 26)]), radius=S(6), fill=rgba(st))
    d.rectangle(pts([(102, top + 8), (120, top + 14)]), fill=rgba(HD['mag']))
    for side, sw in ((0, -l1), (1, l1)):
        sx = 30 if side == 0 else 128
        c = std if side == 0 else st
        hand = (sx + 6 + sw * 0.6, top + 96)
        capsule(d, (sx, top + 32), hand, 20, c)
        d.ellipse(pts([(hand[0] - 15, hand[1] - 12), (hand[0] + 15, hand[1] + 14)]), fill=rgba(lighten(c, 0.15)))
    for (x, y) in ((50, top + 20), (122, top + 12), (126, top + 56)):
        d.polygon(pts([(x, y), (x + 4, y - 12), (x + 8, y)]), fill=rgba(HD['glow']))
    return finish(img, HD['line'], HD['glow'], 3, HD['glow'])


def ss_drone(k):
    W = 96
    img = big(W, W)
    d = ImageDraw.Draw(img)
    body, body_l = (56, 54, 80), (120, 116, 150)
    cy = 46 + math.sin(k / 4.0 * math.tau) * 3
    for x in (18, 78):
        d.line(pts([(x, cy - 8), (x, cy - 16)]), fill=rgba(body), width=S(3))
        w = (20, 8, 20, 8)[k]
        d.ellipse(pts([(x - w, cy - 19), (x + w, cy - 14)]), fill=rgba((200, 200, 230), 170))
    d.line(pts([(18, cy - 8), (78, cy - 8)]), fill=rgba(body), width=S(4))
    d.rounded_rectangle(pts([(26, cy - 12), (70, cy + 14)]), radius=S(12), fill=rgba(body))
    d.chord(pts([(26, cy - 12), (70, cy + 14)]), 190, 330, fill=rgba(body_l))
    d.ellipse(pts([(50, cy - 6), (68, cy + 12)]), fill=rgba((20, 14, 30)))
    d.ellipse(pts([(54, cy - 2), (64, cy + 8)]), fill=rgba((255, 40, 60)))
    d.ellipse(pts([(57, cy), (61, cy + 4)]), fill=rgba((255, 220, 220)))
    d.rectangle(pts([(30, cy + 2), (46, cy + 5)]), fill=rgba(SSP['cyan']))
    d.line(pts([(36, cy + 14), (32, cy + 24)]), fill=rgba(body), width=S(2))
    d.line(pts([(60, cy + 14), (64, cy + 24)]), fill=rgba(body), width=S(2))
    out = outline(small(img), SSP['line'], 2)
    out = rim(out, SSP['neon'], 2, 2, 150)
    beam = big(W, W)
    db = ImageDraw.Draw(beam)
    db.polygon(pts([(56, cy + 8), (62, cy + 8), (74, 96), (44, 96)]), fill=(255, 40, 60, 40))
    res = small(beam)
    res.alpha_composite(soft_glow(out, (255, 40, 60), 3, 0.4))
    return res


# --------------------------------------------------------------------- items
def orb(color, sym, k=0):
    img = big(64, 64)
    d = ImageDraw.Draw(img)
    d.ellipse(pts([(10, 10), (54, 54)]), fill=rgba(darken(color, 0.55)))
    d.ellipse(pts([(14, 14), (50, 50)]), fill=rgba(color))
    d.ellipse(pts([(19, 17), (40, 34)]), fill=rgba(lighten(color, 0.55), 200))
    c = (255, 255, 255)
    if sym == 'dash':
        for i in range(3):
            x = 20 + i * 8
            d.polygon(pts([(x, 22), (x + 10, 32), (x, 42), (x + 4, 32)]), fill=rgba(c))
    elif sym == 'jump':
        for y in (34, 24):
            d.polygon(pts([(22, y + 8), (32, y - 2), (42, y + 8), (37, y + 8), (32, y + 3), (27, y + 8)]), fill=rgba(c))
    elif sym == 'weapon':
        d.polygon(pts([(32, 18), (36, 28), (46, 32), (36, 36), (32, 46), (28, 36), (18, 32), (28, 28)]), fill=rgba(c))
    # cage of ancient metal around the orb
    d.arc(pts([(6, 6), (58, 58)]), 200, 340, fill=rgba((150, 130, 90)), width=S(3))
    d.arc(pts([(6, 6), (58, 58)]), 20, 160, fill=rgba((150, 130, 90)), width=S(3))
    out = outline(small(img), (8, 8, 20), 2)
    return soft_glow(soft_glow(out, color, 4, 1.2), color, 10, 0.5)


def heart_img(color, line, gem=True):
    img = big(64, 64)
    d = ImageDraw.Draw(img)
    d.ellipse(pts([(10, 14), (34, 38)]), fill=rgba(color))
    d.ellipse(pts([(30, 14), (54, 38)]), fill=rgba(color))
    d.polygon(pts([(11, 30), (53, 30), (32, 54)]), fill=rgba(color))
    if gem:
        d.polygon(pts([(18, 22), (26, 18), (32, 26), (22, 32)]), fill=rgba(lighten(color, 0.6)))
        d.line(pts([(32, 26), (32, 50)]), fill=rgba(darken(color, 0.3)), width=S(1.5))
    else:
        d.ellipse(pts([(16, 19), (26, 27)]), fill=rgba(lighten(color, 0.6)))
    out = outline(small(img), line, 2)
    return soft_glow(out, color, 5, 0.9)


def hd_items():
    G, M = HD['glow'], HD['mag']
    save(heart_img(M, HD['line']), 'hd_item_heart.png')
    img = big(64, 64)
    d = ImageDraw.Draw(img)
    gold = (220, 190, 110)
    d.ellipse(pts([(10, 18), (34, 42)]), fill=rgba(gold))
    d.ellipse(pts([(16, 24), (28, 36)]), fill=rgba((20, 24, 40)))
    d.rectangle(pts([(32, 27), (56, 33)]), fill=rgba(gold))
    d.rectangle(pts([(44, 33), (48, 42)]), fill=rgba(gold))
    d.rectangle(pts([(51, 33), (55, 40)]), fill=rgba(gold))
    d.ellipse(pts([(19, 27), (25, 33)]), fill=rgba(G))
    save(soft_glow(outline(small(img), HD['line'], 2), G, 5, 0.9), 'hd_item_key.png')
    # sealed rune door
    img = big(64, 128)
    d = ImageDraw.Draw(img)
    st = HD['stone']
    d.rounded_rectangle(pts([(2, 2), (62, 128)]), radius=S(8), fill=rgba(darken(st, 0.3)))
    d.rounded_rectangle(pts([(8, 8), (56, 128)]), radius=S(6), fill=rgba(st))
    d.line(pts([(32, 8), (32, 128)]), fill=rgba(darken(st, 0.4)), width=S(2))
    for y in (30, 70, 106):
        d.line(pts([(12, y), (52, y)]), fill=rgba(darken(st, 0.25)), width=S(1.5))
    d.ellipse(pts([(20, 44), (44, 68)]), fill=rgba(darken(st, 0.5)))
    d.ellipse(pts([(24, 48), (40, 64)]), outline=rgba(M), width=S(2))
    d.polygon(pts([(32, 50), (36, 56), (32, 62), (28, 56)]), fill=rgba(M))
    for y in (18, 84, 96):
        d.line(pts([(16, y), (20, y - 4), (24, y), (28, y - 4)]), fill=rgba(G), width=S(1.2))
        d.line(pts([(36, y), (40, y - 4), (44, y), (48, y - 4)]), fill=rgba(G), width=S(1.2))
    save(soft_glow(outline(small(img), HD['line'], 2), M, 3, 0.5), 'hd_item_door.png')
    # energy gate
    img = big(64, 128)
    d = ImageDraw.Draw(img)
    for y in (0, 112):
        d.rounded_rectangle(pts([(6, y), (58, y + 16)]), radius=S(4), fill=rgba(HD['metal']))
        d.rectangle(pts([(10, y + 6), (54, y + 10)]), fill=rgba(G))
    field = big(64, 128)
    df = ImageDraw.Draw(field)
    df.rectangle(pts([(18, 16), (46, 112)]), fill=rgba(G, 90))
    rnd = random.Random(5)
    for x in (22, 32, 42):
        seq = [(x, 16)]
        for yy in range(24, 113, 8):
            seq.append((x + rnd.uniform(-4, 4), yy))
        df.line(pts(seq), fill=rgba((220, 255, 255)), width=S(1.5))
    fl = soft_glow(small(field), G, 5, 1.3)
    gate = outline(small(img), HD['line'], 2)
    fl.alpha_composite(gate)
    save(fl, 'hd_item_gate.png')
    # checkpoint shrine
    for on in (0, 1):
        img = big(64, 96)
        d = ImageDraw.Draw(img)
        d.polygon(pts([(8, 96), (14, 80), (50, 80), (56, 96)]), fill=rgba(darken(st, 0.2)))
        d.rectangle(pts([(20, 34), (44, 80)]), fill=rgba(st))
        d.polygon(pts([(14, 34), (32, 14), (50, 34)]), fill=rgba(lighten(st, 0.15)))
        c = G if on else (40, 60, 80)
        d.ellipse(pts([(24, 42), (40, 58)]), fill=rgba(c))
        d.line(pts([(26, 66), (38, 66)]), fill=rgba(c), width=S(2))
        d.line(pts([(26, 72), (38, 72)]), fill=rgba(c), width=S(2))
        out = outline(small(img), HD['line'], 2)
        if on:
            out = soft_glow(out, G, 6, 0.8)
            fx = big(64, 96)
            dfx = ImageDraw.Draw(fx)
            dfx.ellipse(pts([(28, 4), (36, 12)]), fill=rgba(G))
            dfx.ellipse(pts([(16, 20), (20, 24)]), fill=rgba(G))
            dfx.ellipse(pts([(46, 16), (50, 20)]), fill=rgba(M))
            out.alpha_composite(soft_glow(small(fx), G, 3, 1.4))
        save(out, 'hd_item_checkpoint%d.png' % on)
    save(orb((80, 230, 255), 'dash'), 'hd_item_power_dash.png')
    save(orb((170, 120, 255), 'jump'), 'hd_item_power_doublejump.png')
    save(orb((255, 90, 200), 'weapon'), 'hd_item_power_weapon.png')
    # crumble block stages
    for s in range(3):
        rnd = random.Random(40 + s)
        img = big(64, 64)
        d = ImageDraw.Draw(img)
        c = mix(HD['stone'], (120, 100, 90), 0.3)
        d.rounded_rectangle(pts([(1, 1), (63, 63)]), radius=S(5), fill=rgba(c))
        d.rectangle(pts([(4, 4), (60, 8)]), fill=rgba(lighten(c, 0.2)))
        for _ in range(s * 3 + 1):
            x0, y0 = rnd.uniform(10, 54), rnd.uniform(6, 20)
            seq = [(x0, y0)]
            for _k in range(4):
                x0 += rnd.uniform(-8, 8)
                y0 += rnd.uniform(6, 12)
                seq.append((x0, y0))
            d.line(pts(seq), fill=rgba(darken(c, 0.6)), width=S(1.5 + s * 0.6))
        if s == 2:
            d.polygon(pts([(0, 50), (12, 64), (0, 64)]), fill=(0, 0, 0, 0))
            d.polygon(pts([(64, 40), (52, 64), (64, 64)]), fill=(0, 0, 0, 0))
        save(outline(small(img), HD['line'], 1), 'hd_item_crumble%d.png' % s)
    # goal portal
    img = big(96, 160)
    d = ImageDraw.Draw(img)
    d.rounded_rectangle(pts([(6, 20), (90, 160)]), radius=S(40), fill=rgba(HD['stone']))
    d.rounded_rectangle(pts([(16, 30), (80, 160)]), radius=S(32), fill=rgba((20, 10, 40)))
    sw = big(96, 160)
    ds = ImageDraw.Draw(sw)
    for i in range(7):
        r = 30 - i * 4
        ds.ellipse(pts([(48 - r, 92 - r * 1.6), (48 + r, 92 + r * 1.6)]), outline=rgba(mix(M, G, i / 6.0)), width=S(3))
    ds.ellipse(pts([(40, 80), (56, 104)]), fill=rgba((255, 255, 255)))
    for (x, y) in ((10, 40), (86, 40), (48, 14)):
        d.polygon(pts([(x - 5, y + 6), (x, y - 12), (x + 5, y + 6)]), fill=rgba(G))
    out = outline(small(img), HD['line'], 2)
    sws = small(sw)
    m = shape(96, 160, lambda dd: dd.rounded_rectangle(pts([(16, 30), (80, 160)]), radius=S(32), fill=255))
    sws.putalpha(ImageChops.multiply(sws.split()[3], small_l(m)))
    out.alpha_composite(soft_glow(sws, M, 4, 1.0))
    save(soft_glow(out, G, 6, 0.5), 'hd_item_goal.png')
    # shot
    save(shot(G), 'hd_shot.png')


def small_l(m):
    return m.resize((m.width // SS, m.height // SS), Image.LANCZOS)


def shot(color):
    img = big(32, 16)
    d = ImageDraw.Draw(img)
    d.polygon(pts([(2, 8), (16, 3), (29, 5), (31, 8), (29, 11), (16, 13)]), fill=rgba(color, 160))
    d.ellipse(pts([(16, 4), (30, 12)]), fill=rgba(color))
    d.ellipse(pts([(20, 6), (28, 10)]), fill=rgba((255, 255, 255)))
    return soft_glow(small(img), color, 2, 1.2)


def ss_items():
    C, N = SSP['cyan'], SSP['neon']
    frames = []
    for k in range(6):
        img = big(64, 64)
        d = ImageDraw.Draw(img)
        sx = abs(math.cos(k / 6.0 * math.pi))
        w = max(3, 20 * sx)
        face = k not in (2, 3) or sx > 0.5
        d.polygon(pts([(32, 10), (32 + w, 22), (32 + w, 42), (32, 54), (32 - w, 42), (32 - w, 22)]),
                  fill=rgba(mix(C, (40, 80, 160), 0.0 if face else 0.4)))
        iw = w * 0.6
        d.polygon(pts([(32, 18), (32 + iw, 26), (32 + iw, 38), (32, 46), (32 - iw, 38), (32 - iw, 26)]),
                  fill=rgba((20, 40, 80)))
        if w > 8:
            d.line(pts([(32 - iw * 0.6, 32), (32 + iw * 0.6, 32)]), fill=rgba(C), width=S(2))
            d.line(pts([(32, 24), (32, 40)]), fill=rgba(C), width=S(2))
        d.line(pts([(32 - w * 0.7, 18), (32, 12)]), fill=rgba((230, 255, 255)), width=S(1.5))
        frames.append(soft_glow(outline(small(img), SSP['line'], 2), C, 4, 1.0))
    save(strip(frames), 'ss_item_coin.png')
    save(heart_img(N, SSP['line'], gem=False), 'ss_item_heart.png')
    # dash powerup: neon bolt in a hex badge
    img = big(64, 64)
    d = ImageDraw.Draw(img)
    hexp = [ang_pt((32, 32), a, 26) for a in range(0, 360, 60)]
    d.polygon(pts(hexp), fill=rgba((40, 20, 70)))
    d.line(pts(hexp + [hexp[0]]), fill=rgba(N), width=S(3))
    d.polygon(pts([(36, 12), (20, 36), (31, 36), (26, 52), (44, 26), (33, 26)]), fill=rgba((255, 240, 120)))
    save(soft_glow(outline(small(img), SSP['line'], 2), N, 5, 1.0), 'ss_item_power_dash.png')
    # finish gate
    img = big(96, 160)
    d = ImageDraw.Draw(img)
    for x in (6, 78):
        d.rectangle(pts([(x, 24), (x + 12, 160)]), fill=rgba(SSP['metal']))
        d.rectangle(pts([(x + 4, 30), (x + 8, 160)]), fill=rgba(C))
    d.rectangle(pts([(0, 8), (96, 34)]), fill=rgba((30, 20, 50)))
    for i in range(12):
        c = (255, 255, 255) if i % 2 == 0 else (20, 16, 30)
        d.rectangle(pts([(i * 8, 10), (i * 8 + 8, 18)]), fill=rgba(c))
        c2 = (20, 16, 30) if i % 2 == 0 else (255, 255, 255)
        d.rectangle(pts([(i * 8, 18), (i * 8 + 8, 26)]), fill=rgba(c2))
    d.rectangle(pts([(0, 27), (96, 33)]), fill=rgba(N))
    out = soft_glow(outline(small(img), SSP['line'], 2), N, 5, 0.7)
    beam = big(96, 160)
    db = ImageDraw.Draw(beam)
    db.rectangle(pts([(18, 34), (78, 160)]), fill=rgba(C, 45))
    for y in range(44, 160, 18):
        db.line(pts([(18, y), (78, y)]), fill=rgba(C, 110), width=S(1))
    res = small(beam)
    res.alpha_composite(out)
    save(res, 'ss_item_goal.png')
    save(shot(N), 'ss_shot.png')


def make_actors(g):
    if g == 'hd':
        save(strip([hd_crawler(k) for k in range(4)]), 'hd_enemy_crawler.png')
        save(strip([hd_wisp(k) for k in range(4)]), 'hd_enemy_wisp.png')
        save(strip([hd_sentry(k) for k in range(2)]), 'hd_enemy_sentry.png')
        save(strip([hd_brute(k) for k in range(4)]), 'hd_enemy_brute.png')
        hd_items()
    else:
        save(strip([ss_drone(k) for k in range(4)]), 'ss_enemy_drone.png')
        ss_items()


# ----------------------------------------------------------------- backdrops
W = 1024


def glow_pass(img, radius, strength):
    a = img.filter(ImageFilter.GaussianBlur(radius))
    if strength != 1.0:
        r, g, b, al = a.split()
        al = al.point(lambda v: min(255, int(v * strength)))
        a = Image.merge('RGBA', (r, g, b, al))
    return a


def hd_backdrops():
    rnd = random.Random('hd-bg')
    # 0: the cavern far away
    bg = vgrad(W, W, (6, 10, 24), (12, 44, 62))
    d = ImageDraw.Draw(bg)
    n = periodic_noise(W, 5, rnd)
    poly = [(0, 0)] + [(x, 150 + n(x) * 50) for x in range(0, W + 1, 4)] + [(W, 0)]
    d.polygon(poly, fill=(4, 8, 18))
    for i in range(22):
        x = rnd.uniform(0, W)
        L = rnd.uniform(60, 220)
        wdt = rnd.uniform(10, 26)
        base = 150 + n(x) * 50 - 4
        wrap_poly(d, [(x - wdt, base), (x + wdt, base), (x + 2, base + L)], (6, 12, 26))
    light = Image.new('RGBA', (W, W), (0, 0, 0, 0))
    dl = ImageDraw.Draw(light)
    for x in (160, 520, 830):
        wrap_poly(dl, [(x, 0), (x + 70, 0), (x + 260, W), (x + 120, W)], (90, 255, 236, 26))
    bg.alpha_composite(light.filter(ImageFilter.GaussianBlur(20)))
    n2 = periodic_noise(W, 4, rnd)
    poly = [(0, W)] + [(x, 780 + n2(x) * 60) for x in range(0, W + 1, 4)] + [(W, W)]
    d.polygon(poly, fill=(14, 34, 50))
    dots = Image.new('RGBA', (W, W), (0, 0, 0, 0))
    dd = ImageDraw.Draw(dots)
    for i in range(120):
        x, y = rnd.uniform(0, W), rnd.uniform(200, 900)
        r = rnd.uniform(1, 3)
        c = (90, 255, 236) if rnd.random() < 0.75 else (255, 70, 210)
        wrap_ellipse(dd, (x - r, y - r, x + r, y + r), c + (rnd.randint(100, 220),))
    bg.alpha_composite(glow_pass(dots, 4, 2.0))
    bg.alpha_composite(dots)
    save(bg.convert('RGB').convert('RGBA'), 'hd_bg_0.png')

    # 1: ruined colonnade
    l1 = Image.new('RGBA', (W, W), (0, 0, 0, 0))
    d = ImageDraw.Draw(l1)
    col = (16, 36, 54)
    colh = lighten(col, 0.08)
    n = periodic_noise(W, 4, rnd)
    for i in range(8):
        x = i * 128 + 20
        top = 420 + (i * 53 % 7) * 30
        broken = i % 3 == 1
        wrap_rect(d, x, top, x + 44, W, col)
        wrap_rect(d, x - 8, top, x + 52, top + 18, colh)
        wrap_rect(d, x + 6, top + 18, x + 12, W, lighten(col, 0.04))
        if not broken and i % 2 == 0:
            for o in (-W, 0, W):
                d.chord([x + 44 + o, top + 10, x + 148 + o, top + 130], 180, 360, fill=col)
                d.chord([x + 60 + o, top + 34, x + 132 + o, top + 150], 180, 360, fill=(0, 0, 0, 0))
        if broken:
            wrap_poly(d, [(x - 8, top), (x + 20, top - 30), (x + 52, top)], colh)
    poly = [(0, W)] + [(x, 800 + n(x) * 40) for x in range(0, W + 1, 4)] + [(W, W)]
    d.polygon(poly, fill=(12, 28, 44))
    cr = Image.new('RGBA', (W, W), (0, 0, 0, 0))
    dc = ImageDraw.Draw(cr)
    for i in range(10):
        x = rnd.uniform(0, W)
        y = 800 + n(x) * 40 + 6
        c = (90, 255, 236) if i % 3 else (255, 70, 210)
        for j in range(3):
            h = rnd.uniform(18, 46)
            xx = x + (j - 1) * 9
            wrap_poly(dc, [(xx - 6, y), (xx + rnd.uniform(-6, 6), y - h), (xx + 6, y)], c + (200,))
    l1.alpha_composite(glow_pass(cr, 10, 1.5))
    l1.alpha_composite(cr)
    save(l1, 'hd_bg_1.png')

    # 2: near rock with big crystals
    l2 = Image.new('RGBA', (W, W), (0, 0, 0, 0))
    d = ImageDraw.Draw(l2)
    n = periodic_noise(W, 5, rnd)
    poly = [(0, W)] + [(x, 870 + n(x) * 70) for x in range(0, W + 1, 4)] + [(W, W)]
    d.polygon(poly, fill=(6, 12, 22))
    for x in range(0, W, 4):
        y = 870 + n(x) * 70
        d.line([(x, y), (x + 4, 870 + n(x + 4) * 70)], fill=(30, 90, 100), width=3)
    cr = Image.new('RGBA', (W, W), (0, 0, 0, 0))
    dc = ImageDraw.Draw(cr)
    for i in range(6):
        x = 80 + i * 170 + rnd.uniform(-30, 30)
        y = 870 + n(x) * 70 + 10
        c = (90, 255, 236) if i % 2 == 0 else (255, 70, 210)
        for j in range(4):
            h = rnd.uniform(50, 140)
            xx = x + (j - 1.5) * 18
            lean = rnd.uniform(-20, 20)
            wrap_poly(dc, [(xx - 11, y), (xx + lean, y - h), (xx + 11, y)], darken(c, 0.35) + (255,))
            wrap_poly(dc, [(xx - 2, y), (xx + lean, y - h), (xx + 6, y)], lighten(c, 0.3) + (255,))
    l2.alpha_composite(glow_pass(cr, 18, 1.4))
    l2.alpha_composite(cr)
    save(l2, 'hd_bg_2.png')


def building_row(d, rnd, count, ymin, ymax, color, win_p, win_cols, wmin, wmax, tanks=False):
    x = 0
    while x < W:
        bw = rnd.randint(wmin, wmax)
        if x + bw > W:
            bw = W - x
        top = rnd.randint(ymin, ymax)
        body = mix(color, (0, 0, 0), rnd.uniform(0, 0.25))
        wrap_rect(d, x, top, x + bw - 4, W, body)
        wrap_rect(d, x - 2, top - 6, x + bw - 2, top, lighten(body, 0.1))
        for wy in range(top + 18, W, 22):
            for wx in range(x + 8, x + bw - 14, 14):
                r = rnd.random()
                if r < win_p:
                    c = win_cols[rnd.randrange(len(win_cols))]
                    wrap_rect(d, wx, wy, wx + 7, wy + 10, c)
        if tanks and rnd.random() < 0.5:
            tx = x + rnd.randint(10, max(11, bw - 50))
            wrap_rect(d, tx + 4, top - 50, tx + 6, top, body)
            wrap_rect(d, tx + 30, top - 50, tx + 32, top, body)
            for o in (-W, 0, W):
                d.rounded_rectangle([tx + o, top - 80, tx + 36 + o, top - 46], radius=8, fill=body)
                d.polygon([(tx + o, top - 80), (tx + 18 + o, top - 96), (tx + 36 + o, top - 80)], fill=body)
        x += bw


def ss_backdrops():
    rnd = random.Random('ss-bg')
    bg = vgrad(W, W, (14, 8, 40), (120, 40, 140))
    d = ImageDraw.Draw(bg)
    for i in range(220):
        x, y = rnd.uniform(0, W), rnd.uniform(0, 600)
        r = rnd.choice((0.8, 1, 1, 1.6))
        a = rnd.randint(80, 255)
        wrap_ellipse(d, (x - r, y - r, x + r, y + r), (255, 255, 255, a))
    moon = Image.new('RGBA', (W, W), (0, 0, 0, 0))
    dm = ImageDraw.Draw(moon)
    mx, my, mr = 690, 300, 130
    dm.ellipse([mx - mr, my - mr, mx + mr, my + mr], fill=(255, 226, 240, 255))
    bg.alpha_composite(glow_pass(moon, 60, 1.2))
    bg.alpha_composite(glow_pass(moon, 18, 0.8))
    dm.ellipse([mx - mr + 30, my - mr + 20, mx + mr, my + mr], fill=(250, 214, 236, 255))
    for (cx, cy, r) in ((-40, -30, 22), (30, 20, 30), (-20, 60, 16), (60, -50, 14), (-70, 30, 12)):
        dm.ellipse([mx + cx - r, my + cy - r, mx + cx + r, my + cy + r], fill=(232, 192, 222, 255))
    bg.alpha_composite(moon)
    haze = vgrad(W, 400, (120, 40, 140), (200, 70, 170))
    hm = Image.new('L', (W, 400))
    for y in range(400):
        ImageDraw.Draw(hm).line([(0, y), (W, y)], fill=int(140 * y / 400))
    haze.putalpha(hm)
    bg.alpha_composite(haze, (0, 600))
    far = Image.new('RGBA', (W, W), (0, 0, 0, 0))
    building_row(ImageDraw.Draw(far), rnd, 0, 640, 780, (58, 28, 96), 0.12, [(150, 90, 170), (120, 140, 200)], 30, 70)
    bg.alpha_composite(far)
    save(bg.convert('RGB').convert('RGBA'), 'ss_bg_0.png')

    l1 = Image.new('RGBA', (W, W), (0, 0, 0, 0))
    building_row(ImageDraw.Draw(l1), rnd, 0, 520, 760, (34, 20, 66), 0.35,
                 [(255, 210, 120), (255, 190, 90), (90, 220, 255), (255, 90, 200)], 70, 150, tanks=True)
    lit = glow_pass(l1, 3, 0.6)
    lit.alpha_composite(l1)
    save(lit, 'ss_bg_1.png')

    l2 = Image.new('RGBA', (W, W), (0, 0, 0, 0))
    d = ImageDraw.Draw(l2)
    near = (14, 8, 30)
    x = 0
    tops = []
    while x < W:
        bw = rnd.randint(150, 260)
        if x + bw > W or W - (x + bw) < 120:
            bw = W - x
        top = rnd.randint(800, 900)
        wrap_rect(d, x, top, x + bw - 10, W, near)
        tops.append((x, bw, top))
        x += bw
    neon = Image.new('RGBA', (W, W), (0, 0, 0, 0))
    dn = ImageDraw.Draw(neon)
    for i, (x, bw, top) in enumerate(tops):
        c = SSP['neon'] if i % 2 == 0 else SSP['cyan']
        wrap_rect(dn, x, top, x + bw - 10, top + 4, c + (255,))
        ax = x + bw * 0.25
        wrap_rect(d, ax, top - 160, ax + 4, top, near)
        wrap_rect(d, ax - 20, top - 120, ax + 24, top - 116, near)
        wrap_rect(d, ax - 12, top - 90, ax + 16, top - 87, near)
        wrap_ellipse(dn, (ax - 4, top - 168, ax + 8, top - 156), (255, 40, 60, 255))
        if i % 2 == 1 or bw > 200:
            bx = x + bw * 0.5
            bwid, bh = 120, 70
            wrap_rect(d, bx + 20, top - 40, bx + 26, top, near)
            wrap_rect(d, bx + bwid - 26, top - 40, bx + bwid - 20, top, near)
            wrap_rect(d, bx, top - 40 - bh, bx + bwid, top - 40, (30, 16, 50))
            for o in (-W, 0, W):
                dn.rectangle([bx + o, top - 40 - bh, bx + bwid + o, top - 40], outline=c + (255,), width=4)
                dn.rectangle([bx + 16 + o, top - 92, bx + 70 + o, top - 84], fill=c + (220,))
                dn.rectangle([bx + 16 + o, top - 76, bx + 100 + o, top - 70], fill=lighten(c, 0.4) + (200,))
    l2.alpha_composite(glow_pass(neon, 10, 1.5))
    l2.alpha_composite(neon)
    save(l2, 'ss_bg_2.png')


def main(argv):
    os.makedirs(OUT, exist_ok=True)
    games = argv[1:] or ['hd', 'ss']
    for g in games:
        make_tiles(g)
        tags = make_hero(g)
        make_actors(g)
        if g == 'hd':
            hd_backdrops()
        else:
            ss_backdrops()
        print(g, ' '.join('%s=%d-%d' % (t['name'], t['from'], t['to']) for t in tags))


if __name__ == '__main__':
    main(sys.argv)
