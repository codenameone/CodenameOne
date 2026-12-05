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
#
"""Draws every image and sound Ledge ships into common/src/main/resources.

    tools/make-art.py            # everything
    tools/make-art.py tiles      # one group: tiles, actors, items, backdrops, ui, sfx

Nothing is downloaded: every picture is drawn here from shapes and every sound
is synthesised, so the whole look can be re-tuned by editing a palette or a
pose and running the script again. That is the point of it -- it is the
template's stand-in for an asset store, and a developer (or a language model,
see the platformer-art skill) changes the game's look by changing this file.

Conventions the game relies on (see play/LedgeArt.java):

* Art is drawn at 4 art pixels per world pixel, so a 16 px tile is 64 px.
* tiles_<theme>.png is an 8 x 4 atlas of 64 px cells: 0-15 solid ground by
  which sides are open (bit 1 top, 2 right, 4 bottom, 8 left), 16-21 the six
  slopes in Tile order, 22-25 one-way ledges (middle, left end, right end,
  both ends), 26 ladder, 27 spikes, 28 water surface, 29 water.
* Actor sheets are one row of equal frames; the feet sit on the bottom edge,
  centred. hero.png frames are listed in HERO_FRAMES.
* Item images are centred on the item's rectangle.
* bg_<theme>_<n>.png are backdrops, 0 the farthest; each tiles horizontally.

Needs Pillow; ffmpeg is not needed.
"""
import math
import os
import random
import struct
import sys
import wave

from PIL import Image, ImageChops, ImageDraw, ImageFilter

HERE = os.path.dirname(os.path.abspath(__file__))
OUT = os.path.join(HERE, '..', 'common', 'src', 'main', 'resources')
SS = 4      # supersampling for smooth edges
T = 64      # art pixels per tile

THEMES = {
    # body, body dark, cap, cap light, outline, accent
    'meadow': dict(body=(146, 96, 64), dark=(98, 60, 42), cap=(98, 186, 84), capl=(170, 230, 120),
                   line=(46, 32, 40), accent=(255, 214, 102), stone=(176, 168, 160)),
    'cavern': dict(body=(70, 84, 120), dark=(42, 48, 78), cap=(96, 210, 200), capl=(170, 255, 240),
                   line=(22, 22, 44), accent=(232, 120, 255), stone=(120, 130, 170)),
    'foundry': dict(body=(96, 84, 88), dark=(58, 50, 56), cap=(232, 160, 60), capl=(255, 214, 120),
                    line=(30, 22, 26), accent=(255, 110, 60), stone=(150, 140, 140)),
    'sky': dict(body=(232, 226, 240), dark=(176, 168, 200), cap=(255, 206, 110), capl=(255, 240, 190),
                line=(70, 64, 110), accent=(130, 200, 255), stone=(220, 220, 236)),
    'forge': dict(body=(64, 48, 56), dark=(36, 26, 32), cap=(255, 120, 50), capl=(255, 220, 120),
                  line=(18, 10, 14), accent=(255, 80, 40), stone=(110, 90, 96)),
}

HERO_FRAMES = ['idle0', 'idle1', 'run0', 'run1', 'run2', 'run3', 'jump', 'fall', 'crouch',
               'climb0', 'climb1', 'hurt', 'dash', 'cling', 'glide', 'jet', 'swim', 'cheer']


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


def fill_mask(img, mask, paint):
    """Paints `paint` (an image the size of img, or a colour) through `mask`."""
    if not isinstance(paint, Image.Image):
        paint = Image.new('RGBA', img.size, rgba(paint) if len(paint) == 3 else paint)
    img.paste(paint, (0, 0), mask)


def outline(img, color, width):
    """Puts a coloured outline under the art: the 'sticker' edge of the style."""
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


def save(img, name):
    path = os.path.join(OUT, name)
    img.save(path, optimize=True)
    return path


def shape(w, h, draw_fn):
    """A mask drawn at supersampled size."""
    m = Image.new('L', (w * SS, h * SS), 0)
    draw_fn(ImageDraw.Draw(m))
    return m


# --------------------------------------------------------------------- tiles
def speckle(img, rnd, base, n, rmin, rmax, spread=0.12, alpha=90):
    d = ImageDraw.Draw(img)
    w, h = img.size
    for _ in range(n):
        x = rnd.uniform(0, w)
        y = rnd.uniform(0, h)
        r = rnd.uniform(rmin, rmax) * SS
        c = lighten(base, spread) if rnd.random() < 0.5 else darken(base, spread)
        d.ellipse([x - r, y - r * 0.7, x + r, y + r * 0.7], fill=rgba(c, alpha))


def body_texture(th, theme, rnd):
    """A cell of ground: a vertical gradient with stones and grain."""
    img = vgrad(S(T), S(T), lighten(th['body'], 0.06), th['body'])
    speckle(img, rnd, th['body'], 26, 2, 6)
    d = ImageDraw.Draw(img)
    if theme == 'meadow':
        for _ in range(3):
            x, y = rnd.uniform(8, 56), rnd.uniform(14, 58)
            r = rnd.uniform(3, 6)
            d.ellipse(pts([(x - r, y - r * 0.7), (x + r, y + r * 0.7)]), fill=rgba(th['stone']))
            d.ellipse(pts([(x - r * 0.6, y - r * 0.6), (x + r * 0.2, y - r * 0.1)]), fill=rgba(lighten(th['stone'], 0.4)))
    elif theme == 'cavern':
        for _ in range(2):
            x, y = rnd.uniform(10, 54), rnd.uniform(18, 54)
            s = rnd.uniform(4, 8)
            d.polygon(pts([(x, y - s), (x + s * 0.5, y), (x, y + s * 0.6), (x - s * 0.5, y)]),
                      fill=rgba(lighten(th['accent'], 0.2), 200))
    elif theme in ('foundry', 'forge'):
        # plates and rivets
        d.line(pts([(0, 32), (64, 32)]), fill=rgba(darken(th['body'], 0.25)), width=S(2))
        d.line(pts([(32, 0), (32, 32)]), fill=rgba(darken(th['body'], 0.25)), width=S(2))
        d.line(pts([(16, 32), (16, 64)]), fill=rgba(darken(th['body'], 0.25)), width=S(2))
        for (x, y) in [(6, 6), (58, 6), (6, 38), (58, 38), (26, 38)]:
            d.ellipse(pts([(x - 2.2, y - 2.2), (x + 2.2, y + 2.2)]), fill=rgba(lighten(th['body'], 0.35)))
        if theme == 'forge':
            for _ in range(2):
                x0, y0 = rnd.uniform(6, 58), rnd.uniform(36, 60)
                pts_ = [(x0, y0)]
                for k in range(3):
                    x0 += rnd.uniform(-7, 7)
                    y0 += rnd.uniform(-6, 2)
                    pts_.append((x0, y0))
                d.line(pts(pts_), fill=rgba(th['accent'], 230), width=S(2))
    elif theme == 'sky':
        d.line(pts([(0, 40), (64, 40)]), fill=rgba(darken(th['body'], 0.08)), width=S(1))
        for (x, y) in [(20, 52), (46, 24)]:
            d.ellipse(pts([(x - 3, y - 2), (x + 3, y + 2)]), fill=rgba(lighten(th['accent'], 0.5), 160))
    return img


def cap_band(th, theme, rnd, w, top_y=0):
    """The top surface: grass, moss, a steel lip, a gilded rim or embers."""
    img = big(w, 24)
    d = ImageDraw.Draw(img)
    if theme == 'meadow':
        # grass with a scalloped underside and blades on top
        poly = [(0, 0), (w, 0), (w, 12)]
        steps = w // 8
        for i in range(steps, -1, -1):
            x = i * 8
            poly.append((x, 12 + (4 if i % 2 == 0 else 8)))
        poly.append((0, 12))
        d.polygon(pts(poly), fill=rgba(th['cap']))
        d.rectangle(pts([(0, 0), (w, 4)]), fill=rgba(th['capl']))
        for i in range(w // 5):
            x = i * 5 + rnd.uniform(0, 3)
            h = rnd.uniform(2, 5)
            d.polygon(pts([(x, 1), (x + 1.5, -h + 1), (x + 3, 1)]), fill=rgba(th['capl']))
    elif theme == 'cavern':
        d.rounded_rectangle(pts([(0, 0), (w, 10)]), radius=S(3), fill=rgba(th['cap'], 230))
        d.rectangle(pts([(0, 0), (w, 3)]), fill=rgba(th['capl']))
        for i in range(w // 10):
            x = i * 10 + rnd.uniform(1, 6)
            d.polygon(pts([(x, 9), (x + 2, 9 + rnd.uniform(4, 9)), (x + 4, 9)]), fill=rgba(th['cap'], 200))
    elif theme == 'foundry':
        d.rectangle(pts([(0, 0), (w, 9)]), fill=rgba((70, 66, 72)))
        d.rectangle(pts([(0, 0), (w, 2.5)]), fill=rgba((170, 166, 176)))
        for i in range(-1, w // 10 + 1):
            x = i * 10
            d.polygon(pts([(x, 3), (x + 5, 3), (x + 10, 9), (x + 5, 9)]), fill=rgba(th['cap']))
    elif theme == 'sky':
        d.rectangle(pts([(0, 0), (w, 8)]), fill=rgba(th['cap']))
        d.rectangle(pts([(0, 0), (w, 2.5)]), fill=rgba(th['capl']))
        d.line(pts([(0, 8), (w, 8)]), fill=rgba(darken(th['cap'], 0.25)), width=S(1.5))
    elif theme == 'forge':
        d.rectangle(pts([(0, 0), (w, 7)]), fill=rgba(darken(th['body'], 0.2)))
        d.rectangle(pts([(0, 0), (w, 2)]), fill=rgba(th['cap']))
        for i in range(w // 12):
            x = i * 12 + rnd.uniform(0, 6)
            d.ellipse(pts([(x, 3), (x + 3, 6)]), fill=rgba(th['capl'], 220))
    return img


def solid_cell(th, theme, mask, rnd):
    top, right, bottom, left = mask & 1, mask & 2, mask & 4, mask & 8
    img = body_texture(th, theme, rnd)
    d = ImageDraw.Draw(img)
    edge = darken(th['body'], 0.35)
    # open sides get a shaded rim
    for side, on in (('l', left), ('r', right), ('b', bottom)):
        if not on:
            continue
        for k in range(8):
            a = int(110 * (1 - k / 8))
            if side == 'l':
                d.line(pts([(k, 0), (k, 64)]), fill=rgba(edge, a), width=SS)
            elif side == 'r':
                d.line(pts([(63 - k, 0), (63 - k, 64)]), fill=rgba(edge, a), width=SS)
            else:
                d.line(pts([(0, 63 - k), (64, 63 - k)]), fill=rgba(edge, a), width=SS)
    if top:
        band = cap_band(th, theme, rnd, T)
        img.alpha_composite(band, (0, 0))
    # round the corners where two open sides meet
    m = Image.new('L', img.size, 255)
    md = ImageDraw.Draw(m)
    rad = 14
    for (on, corner) in ((top and left, 'tl'), (top and right, 'tr'), (bottom and left, 'bl'), (bottom and right, 'br')):
        if not on:
            continue
        r = rad if corner[0] == 't' else 10
        cx = r if corner[1] == 'l' else 64 - r
        cy = r if corner[0] == 't' else 64 - r
        x0 = 0 if corner[1] == 'l' else 64 - r
        y0 = 0 if corner[0] == 't' else 64 - r
        md.rectangle(pts([(x0, y0), (x0 + r, y0 + r)]), fill=0)
        md.ellipse(pts([(cx - r, cy - r), (cx + r, cy + r)]), fill=255)
    img.putalpha(ImageChops.multiply(img.split()[3], m))
    return small(img)


SLOPES = {  # kind index 16.. : polygon of the solid part, surface from p0 to p1
    16: ((0, 64), (64, 0)),     # '/' SLOPE_UP
    17: ((0, 0), (64, 64)),     # '\' SLOPE_DOWN
    18: ((0, 64), (64, 32)),    # a  SLOPE_UP_LOW
    19: ((0, 32), (64, 0)),     # b  SLOPE_UP_HIGH
    20: ((0, 0), (64, 32)),     # c  SLOPE_DOWN_HIGH
    21: ((0, 32), (64, 64)),    # d  SLOPE_DOWN_LOW
}


def slope_cell(th, theme, idx, rnd):
    (x0, y0), (x1, y1) = SLOPES[idx]
    img = body_texture(th, theme, rnd)
    m = shape(T, T, lambda d: d.polygon(pts([(x0, y0), (x1, y1), (64, 64), (0, 64)]), fill=255))
    img.putalpha(m)
    # the cap follows the surface: draw a band and shear it
    band = small(cap_band(th, theme, rnd, 90))
    ang = math.degrees(math.atan2(y1 - y0, x1 - x0))
    rot = band.rotate(-ang, resample=Image.BICUBIC, expand=True)
    cap = Image.new('RGBA', (T, T), (0, 0, 0, 0))
    cx, cy = (x0 + x1) / 2, (y0 + y1) / 2
    off = 6
    cap.alpha_composite(rot, (int(cx - rot.width / 2 + off * math.sin(math.radians(ang))),
                              int(cy - rot.height / 2 + off * math.cos(math.radians(ang)) - 1)))
    cm = small(m)
    out = small(img)
    cap.putalpha(ImageChops.multiply(cap.split()[3], cm))
    out.alpha_composite(cap)
    return out


def ledge_cell(th, theme, ends, rnd):
    img = big(T, T)
    d = ImageDraw.Draw(img)
    l = 4 if ends & 1 else -2
    r = 60 if ends & 2 else 66
    wood = mix(th['body'], (150, 100, 60), 0.6) if theme in ('meadow', 'cavern') else th['stone']
    d.rounded_rectangle(pts([(l, 0), (r, 16)]), radius=S(5), fill=rgba(wood))
    d.rounded_rectangle(pts([(l, 0), (r, 5)]), radius=S(3), fill=rgba(lighten(wood, 0.3)))
    d.line(pts([(l + 2, 13), (r - 2, 13)]), fill=rgba(darken(wood, 0.3)), width=S(2))
    for x in (16, 48):
        d.polygon(pts([(x - 3, 16), (x + 3, 16), (x + 1, 26), (x - 1, 26)]), fill=rgba(darken(wood, 0.25)))
    band = cap_band(th, theme, rnd, T)
    if theme == 'meadow':
        band = band.crop((0, 0, band.width, S(14)))
        mk = shape(T, 14, lambda dd: dd.rounded_rectangle(pts([(l, 0), (r, 14)]), radius=S(5), fill=255))
        band.putalpha(ImageChops.multiply(band.split()[3], mk))
        img.alpha_composite(band)
    return small(img)


def ladder_cell(th):
    img = big(T, T)
    d = ImageDraw.Draw(img)
    wood = (170, 120, 70)
    for x in (14, 46):
        d.rounded_rectangle(pts([(x, -2), (x + 6, 66)]), radius=S(2), fill=rgba(wood))
        d.line(pts([(x + 1.5, 0), (x + 1.5, 64)]), fill=rgba(lighten(wood, 0.3)), width=S(1.5))
    for y in (10, 32, 54):
        d.rounded_rectangle(pts([(18, y), (48, y + 5)]), radius=S(2), fill=rgba(darken(wood, 0.1)))
        d.line(pts([(19, y + 1), (47, y + 1)]), fill=rgba(lighten(wood, 0.25)), width=S(1))
    return outline(small(img), th['line'], 1)


def spike_cell(th, theme):
    img = big(T, T)
    d = ImageDraw.Draw(img)
    metal = (200, 206, 220) if theme != 'forge' else (255, 150, 70)
    d.rectangle(pts([(0, 52), (64, 64)]), fill=rgba(darken(th['body'], 0.2)))
    for i in range(4):
        x = i * 16
        d.polygon(pts([(x + 1, 54), (x + 8, 22), (x + 15, 54)]), fill=rgba(darken(metal, 0.25)))
        d.polygon(pts([(x + 4, 54), (x + 8, 22), (x + 9, 54)]), fill=rgba(lighten(metal, 0.4)))
    return outline(small(img), th['line'], 1)


def water_cell(surface):
    img = big(T, T)
    d = ImageDraw.Draw(img)
    d.rectangle(pts([(0, 0), (64, 64)]), fill=(70, 150, 230, 120))
    if surface:
        poly = [(0, 64), (0, 8)]
        for i in range(17):
            x = i * 4
            poly.append((x, 8 + 3 * math.sin(i * math.pi / 4)))
        poly += [(64, 64)]
        img = big(T, T)
        d = ImageDraw.Draw(img)
        d.polygon(pts(poly), fill=(70, 150, 230, 130))
        d.line(pts(poly[1:-1]), fill=(220, 245, 255, 220), width=S(2))
    return small(img)


def make_tiles():
    for theme, th in THEMES.items():
        rnd = random.Random(theme)
        atlas = Image.new('RGBA', (8 * T, 4 * T), (0, 0, 0, 0))
        cells = {}
        for mask in range(16):
            cells[mask] = solid_cell(th, theme, mask, rnd)
        for idx in SLOPES:
            cells[idx] = slope_cell(th, theme, idx, rnd)
        for e in range(4):
            cells[22 + e] = ledge_cell(th, theme, e, rnd)
        cells[26] = ladder_cell(th)
        cells[27] = spike_cell(th, theme)
        cells[28] = water_cell(True)
        cells[29] = water_cell(False)
        for i, c in cells.items():
            atlas.alpha_composite(c, ((i % 8) * T, (i // 8) * T))
        save(atlas, 'tiles_%s.png' % theme)
        # the moving platform: left cap, middle, right cap
        plat = big(3 * T, 32)
        d = ImageDraw.Draw(plat)
        top = th['stone'] if theme != 'meadow' else (176, 124, 78)
        d.rounded_rectangle(pts([(4, 2), (188, 26)]), radius=S(9), fill=rgba(top))
        d.rounded_rectangle(pts([(4, 2), (188, 9)]), radius=S(4), fill=rgba(lighten(top, 0.35)))
        d.line(pts([(14, 22), (178, 22)]), fill=rgba(darken(top, 0.3)), width=S(2))
        d.ellipse(pts([(88, 14), (104, 30)]), fill=rgba(th['accent']))
        d.ellipse(pts([(91, 17), (97, 23)]), fill=rgba(lighten(th['accent'], 0.6)))
        plat = soft_glow(outline(small(plat), th['line'], 2), th['accent'], 3, 0.6)
        save(plat, 'platform_%s.png' % theme)


# -------------------------------------------------------------------- actors
TEAL = (64, 186, 176)
TEAL_D = (34, 120, 128)
SKIN = (255, 228, 200)
SCARF = (255, 118, 72)
SCARF_D = (214, 70, 52)
BOOT = (52, 46, 70)
HERO_LINE = (36, 28, 52)


def hero_pose(name):
    p = dict(bob=0, sx=1.0, sy=1.0, tilt=0, legs=((0, 0), (0, 0)), arms=(20, -20), scarf=0.0,
             eyes='open', fx=None, back=False)
    if name == 'idle1':
        p.update(bob=1.5, sx=1.04, sy=0.97, scarf=0.15)
    elif name.startswith('run'):
        k = int(name[-1])
        ph = k * math.pi / 2
        p.update(bob=-abs(math.sin(ph)) * 3, tilt=6, scarf=0.6 + 0.2 * math.sin(ph),
                 legs=((math.sin(ph) * 9, -max(0, math.cos(ph)) * 7), (-math.sin(ph) * 9, -max(0, -math.cos(ph)) * 7)),
                 arms=(-math.sin(ph) * 40, math.sin(ph) * 40))
    elif name == 'jump':
        p.update(sy=1.08, sx=0.94, legs=((-4, -8), (5, -3)), arms=(-60, -50), scarf=-0.6)
    elif name == 'fall':
        p.update(sy=1.02, legs=((-5, -2), (5, -5)), arms=(-130, 130), scarf=1.0)
    elif name == 'crouch':
        p.update(sy=0.72, sx=1.12, bob=0, legs=((-7, 0), (7, 0)), arms=(40, -40), scarf=0.2)
    elif name.startswith('climb'):
        k = int(name[-1])
        p.update(back=True, legs=((-5, -6 if k else 0), (5, 0 if k else -6)),
                 arms=((-150, 160) if k else (-160, 150)))
    elif name == 'hurt':
        p.update(tilt=-14, eyes='x', arms=(-100, 100), legs=((-6, -4), (6, -1)), scarf=0.8)
    elif name == 'dash':
        p.update(tilt=22, sx=1.12, sy=0.92, legs=((-10, -2), (4, -6)), arms=(70, 60), scarf=1.4, fx='dash')
    elif name == 'cling':
        p.update(tilt=-6, legs=((-4, -10), (4, -3)), arms=(-140, -40), scarf=0.5, eyes='squint')
    elif name == 'glide':
        p.update(legs=((-3, -4), (4, -6)), arms=(-95, 95), scarf=1.1, fx='glide')
    elif name == 'jet':
        p.update(legs=((-3, -3), (3, -5)), arms=(-30, 30), scarf=0.9, fx='jet')
    elif name == 'swim':
        p.update(tilt=60, legs=((-6, -2), (6, -6)), arms=(-150, -100), scarf=1.0)
    elif name == 'cheer':
        p.update(bob=-4, arms=(-160, 160), eyes='happy', scarf=0.7, legs=((-5, 0), (5, 0)))
    return p


def limb(d, x0, y0, length, ang_deg, width, color):
    a = math.radians(ang_deg)
    x1 = x0 + math.sin(a) * length
    y1 = y0 + math.cos(a) * length
    d.line(pts([(x0, y0), (x1, y1)]), fill=rgba(color), width=S(width))
    r = width / 2
    d.ellipse(pts([(x1 - r, y1 - r), (x1 + r, y1 + r)]), fill=rgba(color))
    return x1, y1


def draw_hero(name):
    W, H = 128, 128
    p = hero_pose(name)
    img = big(W, H)
    d = ImageDraw.Draw(img)
    cx = 64
    feet = 124
    bob = p['bob']
    sx, sy = p['sx'], p['sy']
    body_h = 46 * sy
    body_w = 40 * sx
    hip = feet - 14
    top = hip - body_h + bob
    # legs
    for i, (lx, ly) in enumerate(p['legs']):
        bx = cx + (-8 if i == 0 else 8) * sx
        fx_, fy_ = bx + lx, feet + ly - 2
        d.line(pts([(bx, hip + bob), (fx_, fy_ - 4)]), fill=rgba(BOOT), width=S(8))
        d.rounded_rectangle(pts([(fx_ - 6, fy_ - 8), (fx_ + 8, fy_ + 1)]), radius=S(4), fill=rgba(BOOT))
        d.line(pts([(fx_ - 4, fy_ - 6), (fx_ + 6, fy_ - 6)]), fill=rgba(lighten(BOOT, 0.25)), width=S(2))
    # scarf tail, behind the body
    sw = p['scarf']
    neck_y = top + 18
    tail = [(cx - 6, neck_y - 2)]
    for k in range(1, 5):
        tx = cx - 6 - k * 9
        ty = neck_y + k * 7 * (1 - sw) - k * 5 * sw + math.sin(k * 1.3 + sw * 3) * 3
        # A tail swept down (jump) must end above the feet: below them it
        # runs off the bottom of the frame and is cut by a straight line.
        tail.append((tx, min(ty, feet - 10)))
    for k in range(len(tail) - 1, -1, -1):
        tx, ty = tail[k]
        tail.append((tx + 2, ty + 7 - k * 0.6))
    d.polygon(pts(tail), fill=rgba(SCARF_D))
    # cloak body
    body = [(cx - body_w / 2 + 4, top + 14), (cx + body_w / 2 - 4, top + 14),
            (cx + body_w / 2 + 2, hip + bob + 2), (cx - body_w / 2 - 2, hip + bob + 2)]
    d.polygon(pts(body), fill=rgba(TEAL))
    d.polygon(pts([(cx + 2, top + 16), (cx + body_w / 2 - 3, top + 16), (cx + body_w / 2 + 2, hip + bob + 2),
                   (cx + 6, hip + bob + 2)]), fill=rgba(TEAL_D))
    d.line(pts([(cx - body_w / 2, hip + bob - 3), (cx + body_w / 2, hip + bob - 3)]),
           fill=rgba(lighten(TEAL, 0.4)), width=S(3))
    # back arm then front arm
    a_back, a_front = p['arms']
    sh_y = top + 22
    limb(d, cx + 10 * sx, sh_y, 16, a_back, 7, TEAL_D)
    # head: hood with a face window
    hr = 22
    hx, hy = cx + 2, top + 2
    d.ellipse(pts([(hx - hr, hy - hr), (hx + hr, hy + hr)]), fill=rgba(TEAL))
    d.polygon(pts([(hx - 8, hy - hr + 2), (hx - 16, hy - hr - 10), (hx - 2, hy - hr + 1)]), fill=rgba(TEAL))
    if not p['back']:
        fr = 15
        d.ellipse(pts([(hx - fr + 3, hy - fr + 3), (hx + fr + 4, hy + fr + 2)]), fill=rgba(SKIN))
        ey = hy + 1
        for ex in (hx + 3, hx + 13):
            if p['eyes'] == 'open':
                d.ellipse(pts([(ex - 3, ey - 5), (ex + 3, ey + 5)]), fill=rgba((34, 30, 60)))
                d.ellipse(pts([(ex - 1.5, ey - 4), (ex + 1, ey - 1)]), fill=(255, 255, 255, 255))
            elif p['eyes'] == 'x':
                d.line(pts([(ex - 3, ey - 3), (ex + 3, ey + 3)]), fill=rgba((34, 30, 60)), width=S(2))
                d.line(pts([(ex - 3, ey + 3), (ex + 3, ey - 3)]), fill=rgba((34, 30, 60)), width=S(2))
            elif p['eyes'] == 'happy':
                d.arc(pts([(ex - 4, ey - 3), (ex + 4, ey + 4)]), 200, 340, fill=rgba((34, 30, 60)), width=S(2))
            else:
                d.line(pts([(ex - 3, ey), (ex + 3, ey)]), fill=rgba((34, 30, 60)), width=S(2))
        d.ellipse(pts([(hx + 15, hy + 6), (hx + 20, hy + 10)]), fill=(255, 150, 150, 160))
    else:
        d.ellipse(pts([(hx - 12, hy - 8), (hx + 10, hy + 12)]), fill=rgba(TEAL_D))
    # scarf wrap
    d.rounded_rectangle(pts([(cx - 16, neck_y - 5), (cx + 18, neck_y + 4)]), radius=S(4), fill=rgba(SCARF))
    d.line(pts([(cx - 14, neck_y - 3), (cx + 16, neck_y - 3)]), fill=rgba(lighten(SCARF, 0.35)), width=S(2))
    limb(d, cx - 4 * sx, sh_y, 16, a_front, 7, TEAL)
    if p['fx'] == 'glide':
        # a leaf parasol held overhead
        d.pieslice(pts([(cx - 40, top - 52), (cx + 40, top + 4)]), 180, 360, fill=rgba((120, 200, 90)))
        for k in range(5):
            a = math.radians(180 + 36 * k + 18)
            d.line(pts([(cx, top - 24), (cx + math.cos(a) * 38, top - 24 + math.sin(a) * 26)]),
                   fill=rgba((80, 150, 70)), width=S(2))
        d.line(pts([(cx, top - 24), (cx, top + 10)]), fill=rgba((120, 80, 50)), width=S(3))
    if p['fx'] == 'jet':
        d.rounded_rectangle(pts([(cx - 26, top + 18), (cx - 14, top + 44)]), radius=S(4), fill=rgba((200, 200, 214)))
        d.polygon(pts([(cx - 25, top + 44), (cx - 15, top + 44), (cx - 20, top + 66)]), fill=(255, 190, 80, 255))
        d.polygon(pts([(cx - 23, top + 44), (cx - 17, top + 44), (cx - 20, top + 56)]), fill=(255, 250, 200, 255))
    if p['tilt']:
        img = img.rotate(-p['tilt'], resample=Image.BICUBIC, center=(S(cx), S(feet - 30)))
    out = outline(small(img), HERO_LINE, 2)
    if p['fx'] == 'dash':
        streak = Image.new('RGBA', out.size, (0, 0, 0, 0))
        sd = ImageDraw.Draw(streak)
        for k, y in enumerate((60, 78, 96)):
            sd.line([(4, y), (40 - k * 6, y)], fill=(160, 220, 255, 170 - k * 30), width=4)
        streak.alpha_composite(out)
        out = streak
    if p['fx'] == 'jet':
        out = soft_glow(out, (255, 180, 80), 4, 0.5)
    return out


def sheet(frames):
    w, h = frames[0].size
    out = Image.new('RGBA', (w * len(frames), h), (0, 0, 0, 0))
    for i, f in enumerate(frames):
        out.alpha_composite(f, (i * w, 0))
    return out


def eye(d, x, y, r, look=1.0, angry=False):
    d.ellipse(pts([(x - r, y - r), (x + r, y + r)]), fill=(255, 255, 255, 255))
    pr = r * 0.55
    d.ellipse(pts([(x - pr + look * r * 0.3, y - pr), (x + pr + look * r * 0.3, y + pr)]), fill=rgba((30, 24, 40)))
    if angry:
        d.line(pts([(x - r * 1.2, y - r * 1.3), (x + r * 1.1, y - r * 0.5)]), fill=rgba((30, 24, 40)), width=S(2.5))


def draw_slime(k):
    img = big(96, 96)
    d = ImageDraw.Draw(img)
    sq = [1.0, 0.86, 1.1, 0.94][k]
    w, h = 56 / math.sqrt(sq), 38 * sq
    base = 92
    green, dark = (120, 210, 90), (70, 160, 70)
    d.ellipse(pts([(48 - w / 2, base - h), (48 + w / 2, base + h * 0.35)]), fill=rgba(dark))
    d.ellipse(pts([(48 - w / 2 + 2, base - h), (48 + w / 2 - 2, base + h * 0.1)]), fill=rgba(green))
    d.rectangle(pts([(0, base), (96, 96)]), fill=(0, 0, 0, 0))
    d.ellipse(pts([(48 - w / 3, base - h * 0.85), (48 - w / 3 + 9, base - h * 0.65)]), fill=(255, 255, 255, 210))
    eye(d, 52, base - h * 0.45, 5)
    eye(d, 66, base - h * 0.45, 5)
    return outline(small(img), (30, 50, 30), 2)


def draw_beetle(k):
    img = big(96, 96)
    d = ImageDraw.Draw(img)
    shell, dark = (150, 96, 220), (96, 56, 160)
    base = 92
    for i in range(3):
        ph = (k + i) % 4
        lx = 30 + i * 16
        d.line(pts([(lx, base - 12), (lx + (4 if ph < 2 else -4), base)]), fill=rgba((40, 30, 50)), width=S(4))
    d.ellipse(pts([(18, base - 44), (78, base - 8)]), fill=rgba(shell))
    d.chord(pts([(18, base - 44), (78, base - 8)]), 0, 180, fill=rgba(dark))
    d.line(pts([(48, base - 44), (48, base - 26)]), fill=rgba(dark), width=S(2))
    d.ellipse(pts([(28, base - 40), (40, base - 33)]), fill=(255, 255, 255, 170))
    d.ellipse(pts([(66, base - 34), (88, base - 14)]), fill=rgba((60, 40, 70)))
    eye(d, 80, base - 26, 4)
    return outline(small(img), (30, 20, 40), 2)


def draw_brute(k):
    img = big(96, 96)
    d = ImageDraw.Draw(img)
    red, dark = (226, 92, 70), (160, 52, 50)
    base = 92
    ph = k * math.pi / 2
    for i, s in enumerate((-1, 1)):
        lx = 48 + s * 12 + math.sin(ph) * 6 * s
        d.rounded_rectangle(pts([(lx - 6, base - 18), (lx + 6, base)]), radius=S(3), fill=rgba(dark))
    bob = abs(math.sin(ph)) * 2
    d.rounded_rectangle(pts([(20, base - 56 - bob), (76, base - 12 - bob)]), radius=S(16), fill=rgba(red))
    d.rounded_rectangle(pts([(20, base - 30 - bob), (76, base - 12 - bob)]), radius=S(10), fill=rgba(dark))
    for s in (-1, 1):
        d.polygon(pts([(48 + s * 18, base - 50 - bob), (48 + s * 30, base - 70 - bob), (48 + s * 10, base - 54 - bob)]),
                  fill=rgba((250, 236, 210)))
    eye(d, 56, base - 40 - bob, 5, angry=True)
    eye(d, 70, base - 40 - bob, 5, angry=True)
    d.line(pts([(56, base - 26 - bob), (72, base - 26 - bob)]), fill=rgba((60, 20, 20)), width=S(3))
    return outline(small(img), (40, 16, 16), 2)


def draw_turret(k):
    img = big(96, 96)
    d = ImageDraw.Draw(img)
    stone, dark = (150, 140, 170), (96, 88, 120)
    base = 92
    d.rounded_rectangle(pts([(22, base - 60), (74, base)]), radius=S(10), fill=rgba(stone))
    d.rectangle(pts([(22, base - 16), (74, base)]), fill=rgba(dark))
    glow = [(255, 120, 80), (255, 180, 80), (255, 240, 160)][k]
    d.ellipse(pts([(38, base - 50), (62, base - 26)]), fill=rgba((40, 30, 50)))
    d.ellipse(pts([(42 + k, base - 46), (58 - k, base - 30)]), fill=rgba(glow))
    d.rounded_rectangle(pts([(60, base - 44), (84, base - 32)]), radius=S(4), fill=rgba(dark))
    out = outline(small(img), (30, 24, 40), 2)
    return soft_glow(out, glow, 3, 0.4 + 0.3 * k)


def draw_frog(k):
    img = big(96, 96)
    d = ImageDraw.Draw(img)
    body, dark = (250, 180, 60), (220, 120, 40)
    base = 92
    if k == 2:  # leap
        d.ellipse(pts([(26, base - 48), (74, base - 18)]), fill=rgba(body))
        d.line(pts([(30, base - 22), (16, base - 4)]), fill=rgba(dark), width=S(6))
        d.line(pts([(66, base - 22), (80, base - 6)]), fill=rgba(dark), width=S(6))
        top = base - 48
    else:
        h = 30 if k == 0 else 24
        d.ellipse(pts([(22, base - h - 4), (76, base)]), fill=rgba(body))
        d.ellipse(pts([(16, base - 14), (36, base)]), fill=rgba(dark))
        d.ellipse(pts([(60, base - 14), (80, base)]), fill=rgba(dark))
        top = base - h - 4
    d.chord(pts([(30, top + 8), (70, top + 30)]), 0, 180, fill=rgba((255, 230, 170)))
    eye(d, 40, top + 2, 7)
    eye(d, 60, top + 2, 7)
    return outline(small(img), (60, 30, 10), 2)


def draw_bat(k):
    img = big(96, 96)
    d = ImageDraw.Draw(img)
    body, wing = (110, 80, 160), (70, 50, 120)
    cy = 60
    flap = [-22, -6, 12, -6][k]
    for s in (-1, 1):
        d.polygon(pts([(48 + s * 8, cy - 4), (48 + s * 40, cy + flap - 8), (48 + s * 34, cy + flap + 6),
                       (48 + s * 22, cy + flap / 2 + 4), (48 + s * 12, cy + 8)]), fill=rgba(wing))
    d.ellipse(pts([(34, cy - 16), (62, cy + 14)]), fill=rgba(body))
    for s in (-1, 1):
        d.polygon(pts([(48 + s * 4, cy - 12), (48 + s * 12, cy - 24), (48 + s * 12, cy - 10)]), fill=rgba(body))
    eye(d, 43, cy - 2, 4, 0.0)
    eye(d, 53, cy - 2, 4, 0.0)
    d.polygon(pts([(45, cy + 7), (47, cy + 11), (49, cy + 7)]), fill=(255, 255, 255, 255))
    return outline(small(img), (24, 16, 40), 2)


def draw_golem(k):
    img = big(192, 192)
    d = ImageDraw.Draw(img)
    rock, dark, lava = (96, 74, 82), (62, 46, 54), (255, 120, 50)
    if k >= 4:
        lava = (255, 70, 40)
    base = 188
    ph = (k % 4) * math.pi / 2
    for s in (-1, 1):
        lx = 96 + s * 30 + math.sin(ph) * 8 * s
        d.rounded_rectangle(pts([(lx - 16, base - 40), (lx + 16, base)]), radius=S(8), fill=rgba(dark))
    bob = abs(math.sin(ph)) * 4
    body = [(46, base - 40 - bob), (36, base - 110 - bob), (70, base - 150 - bob), (126, base - 152 - bob),
            (158, base - 112 - bob), (148, base - 40 - bob)]
    d.polygon(pts(body), fill=rgba(rock))
    d.polygon(pts([(96, base - 150 - bob), (126, base - 152 - bob), (158, base - 112 - bob), (148, base - 40 - bob),
                   (100, base - 40 - bob)]), fill=rgba(dark))
    # glowing cracks and core
    for crack in ([(70, 70), (80, 92), (74, 110)], [(122, 64), (114, 88), (126, 104)], [(92, 120), (102, 136)]):
        d.line(pts([(x, base - 192 + y + 40 - bob) for x, y in crack]), fill=rgba(lava), width=S(4))
    d.ellipse(pts([(78, base - 108 - bob), (118, base - 68 - bob)]), fill=rgba(lava))
    d.ellipse(pts([(88, base - 98 - bob), (108, base - 78 - bob)]), fill=rgba(lighten(lava, 0.6)))
    for s in (-1, 1):
        ax = 96 + s * 66
        d.rounded_rectangle(pts([(ax - 16, base - 120 - bob + math.sin(ph) * 6 * s), (ax + 16, base - 54 - bob)]),
                            radius=S(12), fill=rgba(rock))
    for ex in (84, 112):
        d.ellipse(pts([(ex - 7, base - 134 - bob), (ex + 7, base - 122 - bob)]), fill=rgba(lighten(lava, 0.5)))
    if k == 6:
        img = Image.blend(img, Image.new('RGBA', img.size, (255, 255, 255, 0)), 0.0)
    out = outline(small(img), (24, 14, 18), 3)
    return soft_glow(out, lava, 6, 0.6)


def make_actors():
    save(sheet([draw_hero(n) for n in HERO_FRAMES]), 'hero.png')
    save(sheet([draw_slime(k) for k in range(4)]), 'enemy_slime.png')
    save(sheet([draw_beetle(k) for k in range(4)]), 'enemy_beetle.png')
    save(sheet([draw_brute(k) for k in range(4)]), 'enemy_brute.png')
    save(sheet([draw_turret(k) for k in range(3)]), 'enemy_turret.png')
    save(sheet([draw_frog(k) for k in range(3)]), 'enemy_frog.png')
    save(sheet([draw_bat(k) for k in range(4)]), 'enemy_bat.png')
    save(sheet([draw_golem(k) for k in range(6)]), 'enemy_golem.png')


# --------------------------------------------------------------------- items
GOLD = (255, 204, 64)
GOLD_D = (214, 140, 30)


def item(size, fn, line=(50, 34, 30), glow=None):
    img = big(*size)
    fn(ImageDraw.Draw(img))
    out = outline(small(img), line, 2)
    if glow:
        out = soft_glow(out, glow, 4, 0.7)
    return out


def coin_frame(k):
    def f(d):
        w = 22 * abs(math.cos(k * math.pi / 6)) + 3
        d.ellipse(pts([(32 - w, 14), (32 + w, 50)]), fill=rgba(GOLD_D))
        d.ellipse(pts([(32 - w + 3, 16), (32 + w - 3, 47)]), fill=rgba(GOLD))
        if w > 10:
            d.rounded_rectangle(pts([(32 - w * 0.25, 22), (32 + w * 0.25, 40)]), radius=S(2), fill=rgba(GOLD_D))
        d.ellipse(pts([(32 - w * 0.6, 18), (32 - w * 0.2, 26)]), fill=(255, 255, 230, 220))
    return item((64, 64), f, glow=(255, 220, 120))


def gem_frame(k):
    def f(d):
        c = (90, 210, 255)
        d.polygon(pts([(32, 10), (50, 26), (32, 54), (14, 26)]), fill=rgba(darken(c, 0.25)))
        d.polygon(pts([(32, 10), (50, 26), (32, 30), (14, 26)]), fill=rgba(c))
        d.polygon(pts([(32, 10), (40, 26), (32, 30), (24, 26)]), fill=rgba(lighten(c, 0.5)))
        s = [(20, 18), (44, 20), (36, 40), (26, 34)][k]
        d.polygon(pts([(s[0], s[1] - 4), (s[0] + 2, s[1]), (s[0], s[1] + 4), (s[0] - 2, s[1])]), fill=(255, 255, 255, 255))
    return item((64, 64), f, line=(20, 40, 70), glow=(120, 220, 255))


def heart(d, cx, cy, s, c):
    d.ellipse(pts([(cx - s, cy - s * 0.8), (cx, cy + s * 0.2)]), fill=rgba(c))
    d.ellipse(pts([(cx, cy - s * 0.8), (cx + s, cy + s * 0.2)]), fill=rgba(c))
    d.polygon(pts([(cx - s * 0.96, cy - s * 0.1), (cx + s * 0.96, cy - s * 0.1), (cx, cy + s)]), fill=rgba(c))


def make_items():
    save(sheet([coin_frame(k) for k in range(6)]), 'item_coin.png')
    save(sheet([gem_frame(k) for k in range(4)]), 'item_gem.png')

    def f_heart(d):
        heart(d, 32, 32, 18, (255, 84, 110))
        d.ellipse(pts([(20, 22), (28, 30)]), fill=(255, 255, 255, 200))
    save(item((64, 64), f_heart, line=(70, 20, 30), glow=(255, 120, 140)), 'item_heart.png')

    def f_life(d):
        d.ellipse(pts([(10, 10), (54, 54)]), fill=rgba(TEAL))
        d.ellipse(pts([(18, 18), (50, 50)]), fill=rgba(SKIN))
        d.ellipse(pts([(26, 28), (32, 38)]), fill=rgba((34, 30, 60)))
        d.ellipse(pts([(38, 28), (44, 38)]), fill=rgba((34, 30, 60)))
        d.rounded_rectangle(pts([(12, 46), (52, 56)]), radius=S(4), fill=rgba(SCARF))
    save(item((64, 64), f_life, line=HERO_LINE, glow=(140, 255, 200)), 'item_life.png')

    def f_key(d):
        d.ellipse(pts([(10, 20), (32, 42)]), fill=rgba(GOLD))
        d.ellipse(pts([(16, 26), (26, 36)]), fill=(0, 0, 0, 0))
        d.rectangle(pts([(30, 28), (56, 34)]), fill=rgba(GOLD))
        d.rectangle(pts([(46, 34), (50, 42)]), fill=rgba(GOLD))
        d.rectangle(pts([(52, 34), (56, 40)]), fill=rgba(GOLD))
        d.line(pts([(32, 29), (54, 29)]), fill=(255, 250, 210, 255), width=S(1.5))
    save(item((64, 64), f_key, glow=(255, 220, 120)), 'item_key.png')

    for k in range(2):
        def f_spring(d, k=k):
            top = 30 if k == 0 else 44
            d.rounded_rectangle(pts([(10, 54), (54, 62)]), radius=S(3), fill=rgba((90, 90, 110)))
            n = 4
            for i in range(n):
                y0 = 54 - (54 - top - 6) * i / n
                y1 = 54 - (54 - top - 6) * (i + 1) / n
                d.line(pts([(18, y0), (46, (y0 + y1) / 2), (18, y1)]), fill=rgba((200, 200, 220)), width=S(3))
            d.rounded_rectangle(pts([(8, top), (56, top + 8)]), radius=S(4), fill=rgba((255, 90, 90)))
            d.rounded_rectangle(pts([(10, top), (54, top + 3)]), radius=S(2), fill=rgba((255, 170, 170)))
        save(item((64, 64), f_spring), 'item_spring%d.png' % k)

    for k in range(2):
        def f_flag(d, k=k):
            d.rounded_rectangle(pts([(28, 10), (34, 126)]), radius=S(3), fill=rgba((150, 130, 120)))
            d.ellipse(pts([(24, 4), (38, 18)]), fill=rgba(GOLD))
            c = (110, 230, 140) if k else (170, 160, 170)
            wave = [(34, 16), (60, 22), (54, 32), (62, 44), (34, 42)]
            d.polygon(pts(wave), fill=rgba(c))
            d.ellipse(pts([(18, 118), (44, 128)]), fill=rgba((90, 80, 90)))
        save(item((64, 128), f_flag, glow=(140, 255, 170) if k else None), 'item_checkpoint%d.png' % k)

    def f_door(d):
        d.rounded_rectangle(pts([(4, 2), (60, 126)]), radius=S(8), fill=rgba((120, 76, 50)))
        for x in (16, 32, 48):
            d.line(pts([(x, 8), (x, 122)]), fill=rgba((90, 56, 36)), width=S(2))
        for y in (24, 100):
            d.rectangle(pts([(4, y), (60, y + 6)]), fill=rgba((80, 80, 96)))
        d.ellipse(pts([(24, 54), (40, 70)]), fill=rgba(GOLD))
        d.rectangle(pts([(30, 64), (34, 76)]), fill=rgba((40, 30, 30)))
    save(item((64, 128), f_door), 'item_door.png')

    def f_gate(d):
        d.rectangle(pts([(2, 2), (62, 14)]), fill=rgba((80, 80, 100)))
        for x in (10, 24, 38, 52):
            d.rectangle(pts([(x - 3, 12), (x + 3, 186)]), fill=rgba((150, 150, 170)))
            d.polygon(pts([(x - 5, 184), (x, 192), (x + 5, 184)]), fill=rgba((150, 150, 170)))
            d.line(pts([(x - 1.5, 14), (x - 1.5, 182)]), fill=rgba((220, 220, 236)), width=S(1.5))
        d.rectangle(pts([(2, 90), (62, 98)]), fill=rgba((80, 80, 100)))
    save(item((64, 192), f_gate), 'item_gate.png')

    for k in range(2):
        def f_lever(d, k=k):
            d.rounded_rectangle(pts([(14, 46), (50, 62)]), radius=S(4), fill=rgba((110, 100, 120)))
            a = math.radians(-35 if k == 0 else 35)
            x1, y1 = 32 + math.sin(a) * 30, 50 - math.cos(a) * 30
            d.line(pts([(32, 50), (x1, y1)]), fill=rgba((90, 70, 60)), width=S(5))
            d.ellipse(pts([(x1 - 7, y1 - 7), (x1 + 7, y1 + 7)]), fill=rgba((255, 90, 90) if k == 0 else (110, 230, 140)))
        save(item((64, 64), f_lever), 'item_lever%d.png' % k)

    for k in range(2):
        def f_plate(d, k=k):
            y = 50 if k == 0 else 56
            d.rounded_rectangle(pts([(6, 58), (58, 64)]), radius=S(2), fill=rgba((80, 80, 96)))
            d.rounded_rectangle(pts([(10, y), (54, 60)]), radius=S(3), fill=rgba((230, 190, 80) if k else (190, 170, 120)))
        save(item((64, 64), f_plate), 'item_plate%d.png' % k)

    for k in range(3):
        def f_crumble(d, k=k):
            c = (214, 170, 110)
            d.rounded_rectangle(pts([(2, 2), (62, 62)]), radius=S(6), fill=rgba(c))
            d.rounded_rectangle(pts([(2, 2), (62, 12)]), radius=S(4), fill=rgba(lighten(c, 0.3)))
            d.line(pts([(2, 32), (62, 32)]), fill=rgba(darken(c, 0.2)), width=S(2))
            d.line(pts([(32, 2), (32, 32)]), fill=rgba(darken(c, 0.2)), width=S(2))
            if k >= 1:
                d.line(pts([(12, 8), (24, 26), (18, 44), (30, 58)]), fill=rgba(darken(c, 0.5)), width=S(2.5))
            if k >= 2:
                d.line(pts([(50, 6), (40, 24), (52, 40), (44, 58)]), fill=rgba(darken(c, 0.5)), width=S(2.5))
        save(item((64, 64), f_crumble), 'item_crumble%d.png' % k)

    for name, c, sym in (('jetpack', (255, 160, 70), 'jet'), ('glide', (120, 220, 110), 'leaf'),
                         ('weapon', (130, 200, 255), 'bolt')):
        def f_power(d, c=c, sym=sym):
            d.ellipse(pts([(6, 6), (58, 58)]), fill=rgba(darken(c, 0.2)))
            d.ellipse(pts([(10, 10), (54, 54)]), fill=rgba(c))
            d.ellipse(pts([(16, 14), (30, 24)]), fill=(255, 255, 255, 180))
            if sym == 'jet':
                d.rounded_rectangle(pts([(24, 18), (40, 40)]), radius=S(4), fill=(255, 255, 255, 255))
                d.polygon(pts([(26, 40), (38, 40), (32, 50)]), fill=rgba((255, 220, 120)))
            elif sym == 'leaf':
                d.pieslice(pts([(16, 18), (48, 46)]), 180, 360, fill=(255, 255, 255, 255))
                d.line(pts([(32, 32), (32, 48)]), fill=(255, 255, 255, 255), width=S(3))
            else:
                d.polygon(pts([(34, 14), (22, 34), (32, 34), (28, 50), (42, 28), (32, 28)]), fill=(255, 255, 255, 255))
        save(item((64, 64), f_power, glow=c), 'item_power_%s.png' % name)

    goal = []
    for k in range(4):
        def f_goal(d, k=k):
            d.rounded_rectangle(pts([(8, 20), (88, 160)]), radius=S(40), fill=rgba((90, 70, 140)))
            d.rounded_rectangle(pts([(18, 30), (78, 156)]), radius=S(30), fill=rgba((40, 30, 80)))
            for i in range(4):
                r = 8 + ((i * 7 + k * 3) % 26)
                d.ellipse(pts([(48 - r, 92 - r * 1.4), (48 + r, 92 + r * 1.4)]),
                          outline=rgba(lighten((150, 200, 255), i * 0.15), 200), width=S(2))
            d.ellipse(pts([(40, 2), (56, 18)]), fill=rgba(GOLD))
        goal.append(item((96, 160), f_goal, line=(30, 20, 50), glow=(160, 200, 255)))
    save(sheet(goal), 'item_goal.png')

    def f_orb(d):
        d.ellipse(pts([(4, 4), (28, 28)]), fill=rgba((255, 110, 70)))
        d.ellipse(pts([(9, 9), (19, 19)]), fill=rgba((255, 230, 180)))
    save(soft_glow(small(_draw(32, 32, f_orb)), (255, 120, 60), 3, 0.9), 'shot_orb.png')

    def f_bolt(d):
        d.rounded_rectangle(pts([(4, 8), (44, 16)]), radius=S(4), fill=rgba((130, 220, 255)))
        d.rounded_rectangle(pts([(10, 10), (42, 14)]), radius=S(2), fill=(255, 255, 255, 255))
    save(soft_glow(small(_draw(48, 24, f_bolt)), (120, 200, 255), 3, 0.9), 'shot_bolt.png')


def _draw(w, h, fn):
    img = big(w, h)
    fn(ImageDraw.Draw(img))
    return img


# ----------------------------------------------------------------- backdrops
def periodic_noise(width, octaves, rnd):
    """A 1-D function that repeats every `width` pixels."""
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


def ridge_layer(w, h, color, base, amp, octaves, rnd, top_color=None, extras=None):
    # Drawn supersampled: a backdrop far behind a 2.5D level is scaled up
    # several times, and an aliased edge then shows as stair steps.
    img = big(w, h)
    d = ImageDraw.Draw(img)
    n = periodic_noise(w, octaves, rnd)
    poly = [(0, h)]
    for x in range(0, w + 1, 4):
        poly.append((x, base - n(x) * amp))
    poly.append((w, h))
    d.polygon(pts(poly), fill=rgba(color))
    if top_color:
        for x in range(0, w + 1, 4):
            y = base - n(x) * amp
            d.line(pts([(x, y), (x + 4, base - n(x + 4) * amp)]), fill=rgba(top_color), width=S(4))
    img = small(img)
    d = ImageDraw.Draw(img)
    if extras:
        extras(d, n)
    return img


def make_backdrops():
    W, H = 1024, 1024
    for theme in THEMES:
        rnd = random.Random('bg' + theme)
        if theme == 'meadow':
            sky = vgrad(W, H, (255, 214, 168), (120, 190, 255))
            sky = Image.composite(vgrad(W, H, (92, 150, 240), (255, 200, 160)), sky,
                                  vgrad(W, H, (255, 255, 255), (0, 0, 0)).convert('L'))
            sd = ImageDraw.Draw(sky)
            sd.ellipse([700, 300, 860, 460], fill=(255, 240, 200, 255))
            sky = sky.filter(ImageFilter.GaussianBlur(2))
            for _ in range(7):
                x, y = rnd.uniform(0, W), rnd.uniform(80, 420)
                for k in range(5):
                    r = rnd.uniform(30, 60)
                    for dx in (-W, 0, W):
                        cx = x + k * 40 + dx
                        sd.ellipse([cx - r, y - r * 0.6, cx + r, y + r * 0.6], fill=(255, 250, 245, 200))
            layers = [sky,
                      ridge_layer(W, H, (150, 170, 220), 640, 90, 4, rnd, (190, 205, 240)),
                      ridge_layer(W, H, (96, 160, 120), 760, 60, 4, rnd, (140, 200, 140),
                                  extras=lambda d, n: trees(d, n, 760, 60, W, (70, 130, 100), rnd))]
        elif theme == 'cavern':
            sky = vgrad(W, H, (24, 22, 54), (40, 52, 92))
            sd = ImageDraw.Draw(sky)
            for _ in range(80):
                x, y, r = rnd.uniform(0, W), rnd.uniform(0, H), rnd.uniform(1, 3)
                sd.ellipse([x - r, y - r, x + r, y + r], fill=(160, 255, 240, int(rnd.uniform(60, 200))))
            stal = Image.new('RGBA', (W, H))
            dd = ImageDraw.Draw(stal)
            for i in range(24):
                x = i * W / 24 + rnd.uniform(-10, 10)
                hgt = rnd.uniform(120, 360)
                for dx in (-W, 0, W):
                    dd.polygon([(x + dx - 26, 0), (x + dx + 26, 0), (x + dx, hgt)], fill=(46, 50, 90, 255))
            layers = [sky, stal,
                      ridge_layer(W, H, (52, 60, 104), 780, 80, 5, rnd, (90, 210, 200),
                                  extras=lambda d, n: crystals(d, n, 780, 80, W, rnd))]
        elif theme == 'foundry':
            sky = vgrad(W, H, (64, 30, 40), (210, 110, 70))
            sd = ImageDraw.Draw(sky)
            for _ in range(10):
                x, y, r = rnd.uniform(0, W), rnd.uniform(100, 600), rnd.uniform(60, 140)
                for cx in (x - W, x, x + W):
                    sd.ellipse([cx - r, y - r * 0.5, cx + r, y + r * 0.5], fill=(120, 80, 90, 90))
            sky = sky.filter(ImageFilter.GaussianBlur(6))
            far = Image.new('RGBA', (W, H))
            fd = ImageDraw.Draw(far)
            for i in range(9):
                x = i * W / 9 + rnd.uniform(0, 40)
                w_ = rnd.uniform(30, 60)
                top = rnd.uniform(260, 520)
                fd.rectangle([x, top, x + w_, H], fill=(90, 54, 64, 255))
                fd.rectangle([x - 6, top, x + w_ + 6, top + 14], fill=(110, 66, 76, 255))
            fd.rectangle([0, 700, W, H], fill=(90, 54, 64, 255))
            layers = [sky, far,
                      ridge_layer(W, H, (60, 40, 48), 820, 30, 3, rnd, (255, 140, 70))]
        elif theme == 'sky':
            sky = vgrad(W, H, (110, 170, 255), (255, 220, 240))
            sd = ImageDraw.Draw(sky)
            sd.ellipse([180, 180, 300, 300], fill=(255, 250, 230, 255))
            # One coverage mask, supersampled, then a single alpha: overlapping
            # puffs merge into one cloud, and the edges are antialiased.
            mask = Image.new('L', (W * SS, H * SS), 0)
            fd = ImageDraw.Draw(mask)
            for _ in range(12):
                x, y = rnd.uniform(0, W), rnd.uniform(500, 800)
                for k in range(6):
                    r = rnd.uniform(40, 80)
                    # Drawn again a layer's width either side, so a cloud
                    # crossing an edge carries on in the next copy instead
                    # of ending in a straight cut.
                    for dx in (-W, 0, W):
                        cx = x + k * 50 + dx
                        fd.ellipse(pts([(cx - r, y - r * 0.6), (cx + r, y + r * 0.6)]), fill=255)
            mask = mask.resize((W, H), Image.LANCZOS).point(lambda v: v * 170 // 255)
            far = Image.new('RGBA', (W, H), (255, 255, 255, 0))
            far.putalpha(mask)
            near = ridge_layer(W, H, (250, 246, 255), 860, 40, 5, rnd, (255, 255, 255))
            layers = [sky, far, near]
        else:  # forge
            sky = vgrad(W, H, (30, 12, 20), (120, 30, 20))
            sd = ImageDraw.Draw(sky)
            for _ in range(140):
                x, y, r = rnd.uniform(0, W), rnd.uniform(0, H), rnd.uniform(1, 3)
                sd.ellipse([x - r, y - r, x + r, y + r], fill=(255, 160, 80, int(rnd.uniform(40, 200))))
            layers = [sky,
                      ridge_layer(W, H, (70, 30, 34), 620, 120, 4, rnd, (200, 70, 40)),
                      ridge_layer(W, H, (40, 18, 22), 820, 50, 4, rnd, (255, 110, 50))]
        for i, img in enumerate(layers):
            save(img.convert('RGB') if i == 0 else img, 'bg_%s_%d.png' % (theme, i))


def trees(d, n, base, amp, w, color, rnd):
    for i in range(30):
        x = (i * w / 30 + rnd.uniform(-8, 8)) % w
        y = base - n(x) * amp + 6
        h = rnd.uniform(50, 110)
        # Drawn a layer's width either side too, so the row wraps cleanly.
        for cx in (x - w, x, x + w):
            d.ellipse([cx - h * 0.3, y - h, cx + h * 0.3, y - h * 0.25], fill=rgba(color))
            d.rectangle([cx - 3, y - h * 0.3, cx + 3, y], fill=rgba(darken(color, 0.3)))


def crystals(d, n, base, amp, w, rnd):
    for i in range(18):
        x = (i * w / 18 + rnd.uniform(-10, 10)) % w
        y = base - n(x) * amp + 8
        h = rnd.uniform(30, 90)
        c = (120, 240, 230) if i % 3 else (232, 140, 255)
        for cx in (x - w, x, x + w):
            d.polygon([(cx - 10, y), (cx, y - h), (cx + 10, y)], fill=rgba(c, 220))
            d.polygon([(cx - 2, y), (cx, y - h), (cx + 4, y)], fill=rgba(lighten(c, 0.5), 220))


# ------------------------------------------------------------------------ ui
def make_ui():
    # the app icon: the hero's face on a sunrise
    icon = vgrad(512 * 2, 512 * 2, (255, 190, 120), (90, 150, 240))
    d = ImageDraw.Draw(icon)
    d.ellipse([200, 360, 824, 984], fill=(255, 236, 190, 255))
    d.rectangle([0, 760, 1024, 1024], fill=(98, 186, 84, 255))
    d.rectangle([0, 760, 1024, 790], fill=(170, 230, 120, 255))
    face = draw_hero('cheer').resize((900, 900), Image.LANCZOS)
    icon.alpha_composite(face, (62, 40))
    icon = icon.resize((512, 512), Image.LANCZOS)
    m = shape(512, 512, lambda dd: dd.rounded_rectangle([0, 0, 512 * SS, 512 * SS], radius=110 * SS, fill=255))
    icon.putalpha(small(m))
    # Only the project icon: nothing reads a copy from the app's resources.
    icon.save(os.path.join(HERE, '..', 'common', 'icon.png'))
    # a soft spark for particles and a vignette for the play screen
    spark = big(32, 32)
    ImageDraw.Draw(spark).ellipse(pts([(4, 4), (28, 28)]), fill=(255, 255, 255, 255))
    save(small(spark).filter(ImageFilter.GaussianBlur(2)), 'fx_spark.png')


# ----------------------------------------------------------------------- sfx
RATE = 22050


def tone(freqs, dur, kind='square', vol=0.35, attack=0.005, decay=None, slide=None, noise=0.0):
    n = int(RATE * dur)
    out = []
    ph = 0.0
    rnd = random.Random(int(sum(freqs) * 1000 + dur * 100))
    for i in range(n):
        t = i / n
        f = freqs[min(len(freqs) - 1, int(t * len(freqs)))]
        if slide:
            f *= slide ** t
        ph += f / RATE
        if kind == 'square':
            v = 1.0 if (ph % 1.0) < 0.5 else -1.0
        elif kind == 'tri':
            v = 4 * abs((ph % 1.0) - 0.5) - 1
        else:
            v = math.sin(ph * math.tau)
        if noise:
            v = v * (1 - noise) + rnd.uniform(-1, 1) * noise
        env = min(1.0, i / max(1, attack * RATE))
        env *= (1 - t) ** (decay if decay else 1.5)
        out.append(v * env * vol)
    return out


def write_wav(name, samples):
    path = os.path.join(OUT, name)
    with wave.open(path, 'wb') as w:
        w.setnchannels(1)
        w.setsampwidth(2)
        w.setframerate(RATE)
        w.writeframes(b''.join(struct.pack('<h', int(max(-1, min(1, s)) * 32000)) for s in samples))


def make_sfx():
    write_wav('sfx_jump.wav', tone([330], 0.16, 'square', 0.22, slide=2.2))
    write_wav('sfx_land.wav', tone([110], 0.08, 'sine', 0.35, noise=0.5))
    write_wav('sfx_coin.wav', tone([988, 1319], 0.18, 'square', 0.18))
    write_wav('sfx_gem.wav', tone([784, 988, 1175, 1568], 0.32, 'tri', 0.3))
    write_wav('sfx_hurt.wav', tone([220], 0.25, 'square', 0.25, slide=0.4, noise=0.2))
    write_wav('sfx_death.wav', tone([392, 330, 262, 196], 0.6, 'tri', 0.35))
    write_wav('sfx_stomp.wav', tone([160], 0.14, 'square', 0.3, slide=0.5, noise=0.35))
    write_wav('sfx_fire.wav', tone([880], 0.12, 'square', 0.15, slide=0.3))
    write_wav('sfx_impact.wav', tone([200], 0.1, 'sine', 0.3, noise=0.6))
    write_wav('sfx_checkpoint.wav', tone([523, 659, 784, 1047], 0.45, 'tri', 0.3))
    write_wav('sfx_bounce.wav', tone([200], 0.25, 'sine', 0.4, slide=4))
    write_wav('sfx_open.wav', tone([140, 180], 0.35, 'square', 0.18, noise=0.3))
    write_wav('sfx_crumble.wav', tone([90], 0.3, 'sine', 0.35, noise=0.8))
    write_wav('sfx_dash.wav', tone([600], 0.15, 'sine', 0.3, slide=0.3, noise=0.5))
    write_wav('sfx_complete.wav', tone([523, 659, 784, 659, 784, 1047], 0.9, 'tri', 0.32, decay=0.8))
    write_wav('sfx_gameover.wav', tone([294, 277, 262, 247], 1.0, 'tri', 0.32))
    write_wav('sfx_switch.wav', tone([660, 440], 0.12, 'square', 0.18))
    write_wav('sfx_pickup.wav', tone([660, 880, 1320], 0.25, 'square', 0.16))
    write_wav('sfx_ui.wav', tone([880], 0.05, 'sine', 0.25))


GROUPS = {'tiles': make_tiles, 'actors': make_actors, 'items': make_items,
          'backdrops': make_backdrops, 'ui': make_ui, 'sfx': make_sfx}


def main(argv):
    os.makedirs(OUT, exist_ok=True)
    names = argv or list(GROUPS)
    for n in names:
        if n not in GROUPS:
            print('unknown group', n, 'expected one of', ', '.join(GROUPS), file=sys.stderr)
            return 2
        GROUPS[n]()
        print('drew', n)
    return 0


if __name__ == '__main__':
    sys.exit(main(sys.argv[1:]))
