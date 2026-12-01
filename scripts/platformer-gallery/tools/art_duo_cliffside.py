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
"""Draws the art of two platformer-gallery games into common/src/main/resources.

    tools/art_duo_cliffside.py

* cd_*  "Crate Duo": a two-player co-op puzzle game in a pastel toy workshop.
* cs_*  "Cliffside": a 2.5D game on a sunlit mountain path; its characters are
  3D models supplied elsewhere, so only the world and items are drawn here.

Conventions (same as Ledge's tools/make-art.py, whose helpers are copied here):
4 art pixels per world pixel, 64 px tiles, an 8 x 4 tile atlas (0-15 solid by
open sides, bit 1 top, 2 right, 4 bottom, 8 left; 16-21 slopes; 22-25 one-way
ledges; 26 ladder; 27 hazard; 28 water surface; 29 water), a 192 x 32 moving
platform, three 1024 x 1024 backdrops that tile horizontally, and the hero
sheets as one row of 128 x 128 frames with an Aseprite "Array" JSON beside it.
Nothing is downloaded. Needs Pillow.
"""
import json
import math
import os
import random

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


def box(x0, y0, x1, y1):
    return [x0 * SS, y0 * SS, x1 * SS, y1 * SS]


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


def drop_shadow(img, dx, dy, blur, alpha=90, color=(40, 30, 60)):
    a = img.split()[3].filter(ImageFilter.GaussianBlur(blur)).point(lambda v: v * alpha // 255)
    sh = Image.new('RGBA', img.size, rgba(color))
    sh.putalpha(a)
    out = Image.new('RGBA', img.size, (0, 0, 0, 0))
    out.alpha_composite(sh, (dx, dy))
    out.alpha_composite(img)
    return out


def save(img, name):
    img.save(os.path.join(OUT, name), optimize=True)


def shape(w, h, draw_fn):
    m = Image.new('L', (w * SS, h * SS), 0)
    draw_fn(ImageDraw.Draw(m))
    return m


def periodic_noise(width, octaves, rnd, falloff=0.5):
    terms = []
    for o in range(octaves):
        f = 2 ** o
        terms.append((f, rnd.uniform(0, math.tau), falloff ** o))

    def fn(x):
        return sum(math.sin(x / width * math.tau * f + ph) * a for f, ph, a in terms)
    return fn


def wrap_ellipse(d, cx, cy, rx, ry, fill, period):
    for dx in (-period, 0, period):
        d.ellipse([cx + dx - rx, cy - ry, cx + dx + rx, cy + ry], fill=fill)


def wrap_poly(d, poly, fill, period, vertical=False):
    for o in (-period, 0, period):
        if vertical:
            d.polygon([(x, y + o) for x, y in poly], fill=fill)
        else:
            d.polygon([(x + o, y) for x, y in poly], fill=fill)


def round_corners(img, mask, rad=12, brad=8):
    """Clears the corners where two open sides meet (img at big size)."""
    top, right, bottom, left = mask & 1, mask & 2, mask & 4, mask & 8
    m = Image.new('L', img.size, 255)
    md = ImageDraw.Draw(m)
    for on, corner in ((top and left, 'tl'), (top and right, 'tr'),
                       (bottom and left, 'bl'), (bottom and right, 'br')):
        if not on:
            continue
        r = rad if corner[0] == 't' else brad
        cx = r if corner[1] == 'l' else 64 - r
        cy = r if corner[0] == 't' else 64 - r
        x0 = 0 if corner[1] == 'l' else 64 - r
        y0 = 0 if corner[0] == 't' else 64 - r
        md.rectangle(box(x0, y0, x0 + r, y0 + r), fill=0)
        md.ellipse(box(cx - r, cy - r, cx + r, cy + r), fill=255)
    img.putalpha(ImageChops.multiply(img.split()[3], m))
    return img


SLOPES = {
    16: ((0, 64), (64, 0)),
    17: ((0, 0), (64, 64)),
    18: ((0, 64), (64, 32)),
    19: ((0, 32), (64, 0)),
    20: ((0, 0), (64, 32)),
    21: ((0, 32), (64, 64)),
}


def atlas_save(prefix, cells):
    atlas = Image.new('RGBA', (8 * T, 4 * T), (0, 0, 0, 0))
    for i, c in cells.items():
        atlas.alpha_composite(c, ((i % 8) * T, (i // 8) * T))
    save(atlas, prefix + '_tiles.png')


def slope_from(body_big, cap_fn, idx):
    """body_big: a big-size body texture; cap_fn(w) -> big band image."""
    (x0, y0), (x1, y1) = SLOPES[idx]
    img = body_big.copy()
    m = shape(T, T, lambda d: d.polygon(pts([(x0, y0), (x1, y1), (64, 64), (0, 64)]), fill=255))
    img.putalpha(ImageChops.multiply(img.split()[3], m))
    out = small(img)
    band = small(cap_fn(100))
    ang = math.degrees(math.atan2(y1 - y0, x1 - x0))
    rot = band.rotate(-ang, resample=Image.BICUBIC, expand=True)
    cap = Image.new('RGBA', (T, T), (0, 0, 0, 0))
    cx, cy = (x0 + x1) / 2, (y0 + y1) / 2
    bh = band.height / 2.0
    sa, ca = math.sin(math.radians(ang)), math.cos(math.radians(ang))
    cap.alpha_composite(rot, (int(round(cx - rot.width / 2 - bh * sa)), int(round(cy - rot.height / 2 + bh * ca))))
    out.alpha_composite(cap)
    keep = small(shape(T, T, lambda d: d.polygon(pts([(x0, y0 - 8), (x1, y1 - 8), (64, 64), (0, 64)]), fill=255)))
    out.putalpha(ImageChops.multiply(out.split()[3], keep))
    return out


def water_cell(surface, deep, light, a=150):
    img = big(T, T)
    d = ImageDraw.Draw(img)
    top = 8 if surface else -2
    poly = [(0, 64)]
    for i in range(17):
        poly.append((i * 4, top + (3 * math.sin(i * math.pi / 4) if surface else 0)))
    poly.append((64, 64))
    d.polygon(pts(poly), fill=rgba(deep, a))
    if surface:
        d.line(pts(poly[1:-1]), fill=rgba(light, 230), width=S(2.5))
        for x in (10, 38):
            d.line(pts([(x, 20), (x + 12, 20)]), fill=rgba(light, 90), width=S(1.5))
    else:
        for x, y in ((12, 22), (44, 48)):
            d.line(pts([(x, y), (x + 10, y)]), fill=rgba(light, 60), width=S(1.5))
    return small(img)


def sheet(frames):
    w = frames[0].width
    out = Image.new('RGBA', (w * len(frames), frames[0].height), (0, 0, 0, 0))
    for i, f in enumerate(frames):
        out.alpha_composite(f, (i * w, 0))
    return out


def aseprite_json(image_name, names, durations, tags):
    frames = []
    for i, n in enumerate(names):
        frames.append({"filename": n, "frame": {"x": i * 128, "y": 0, "w": 128, "h": 128},
                       "rotated": False, "trimmed": False,
                       "spriteSourceSize": {"x": 0, "y": 0, "w": 128, "h": 128},
                       "sourceSize": {"w": 128, "h": 128}, "duration": durations[i]})
    return {"frames": frames,
            "meta": {"app": "https://www.aseprite.org/", "image": image_name,
                     "size": {"w": 128 * len(names), "h": 128},
                     "frameTags": [{"name": n, "from": a, "to": b, "direction": dr} for n, a, b, dr in tags]}}


def star_poly(cx, cy, r, inner=0.45, n=5, rot=-90, sx=1.0):
    out = []
    for k in range(n * 2):
        rr = r if k % 2 == 0 else r * inner
        a = math.radians(rot + k * 180.0 / n)
        out.append((cx + math.cos(a) * rr * sx, cy + math.sin(a) * rr))
    return out


def heart(d, cx, cy, s, c, hl):
    d.ellipse(box(cx - s, cy - s * 0.7, cx, cy + s * 0.3), fill=rgba(c))
    d.ellipse(box(cx, cy - s * 0.7, cx + s, cy + s * 0.3), fill=rgba(c))
    d.polygon(pts([(cx - s * 0.97, cy - 0.1 * s), (cx + s * 0.97, cy - 0.1 * s), (cx, cy + s)]), fill=rgba(c))
    d.ellipse(box(cx - s * 0.72, cy - s * 0.5, cx - s * 0.32, cy - s * 0.15), fill=rgba(hl, 220))


def key_shape(d, col, dark, hl):
    d.ellipse(box(10, 18, 34, 42), fill=rgba(col))
    d.ellipse(box(16, 24, 28, 36), fill=(0, 0, 0, 0))
    d.rounded_rectangle(box(30, 27, 56, 33), radius=S(2), fill=rgba(col))
    d.rectangle(box(44, 33, 48, 41), fill=rgba(col))
    d.rectangle(box(51, 33, 55, 39), fill=rgba(col))
    d.line(pts([(32, 28.5), (54, 28.5)]), fill=rgba(hl), width=S(1.5))
    d.arc(box(12, 20, 32, 40), 190, 280, fill=rgba(hl), width=S(2))


def fit(img, w, h):
    out = Image.new('RGBA', (w, h), (0, 0, 0, 0))
    out.alpha_composite(img, ((w - img.width) // 2, (h - img.height) // 2))
    return out


# ============================================================ CRATE DUO (cd)
CD = dict(
    block=(196, 186, 240), blockd=(150, 136, 210), blockl=(232, 226, 255),
    wood=(232, 170, 104), woodd=(186, 118, 64), woodl=(255, 214, 160),
    line=(74, 58, 104), mint=(128, 214, 186), yellow=(255, 210, 92),
    coral=(255, 116, 104), sky=(92, 178, 246), wall=(255, 236, 214))


def cd_body():
    """A seamless cell of a toy block: pastel square with a soft inset bevel."""
    img = big(T, T)
    d = ImageDraw.Draw(img)
    d.rectangle(box(0, 0, 64, 64), fill=rgba(CD['blockd']))
    d.rounded_rectangle(box(1.5, 1.5, 62.5, 62.5), radius=S(9), fill=rgba(CD['block']))
    d.rounded_rectangle(box(1.5, 1.5, 62.5, 40), radius=S(9), fill=rgba(lighten(CD['block'], 0.12)))
    d.rounded_rectangle(box(6, 6, 58, 58), radius=S(7), fill=rgba(CD['block']))
    # a little stud -- toy-block detail
    d.ellipse(box(25, 25, 39, 39), fill=rgba(darken(CD['block'], 0.06)))
    d.ellipse(box(25, 24, 39, 37), fill=rgba(lighten(CD['block'], 0.18)))
    d.arc(box(8, 8, 56, 56), 200, 250, fill=rgba(CD['blockl']), width=S(2))
    return img


def cd_cap(w):
    img = big(w, 22)
    d = ImageDraw.Draw(img)
    d.rectangle(box(0, 0, w, 14), fill=rgba(CD['wood']))
    d.rectangle(box(0, 0, w, 4), fill=rgba(CD['woodl']))
    d.rectangle(box(0, 12, w, 15), fill=rgba(CD['woodd']))
    d.rectangle(box(0, 15, w, 20), fill=(60, 40, 90, 50))
    for x in range(0, w, 32):
        d.line(pts([(x + 0.5, 4), (x + 0.5, 12)]), fill=rgba(CD['woodd'], 160), width=S(1.2))
        d.line(pts([(x + 8, 7.5), (x + 22, 7.5)]), fill=rgba(lighten(CD['wood'], 0.15), 200), width=S(1))
    return img


def cd_solid(mask):
    img = cd_body()
    d = ImageDraw.Draw(img)
    sh = darken(CD['blockd'], 0.15)
    if mask & 2:
        d.rectangle(box(60, 0, 64, 64), fill=rgba(sh))
    if mask & 8:
        d.rectangle(box(0, 0, 3, 64), fill=rgba(CD['blockl']))
    if mask & 4:
        d.rectangle(box(0, 59, 64, 64), fill=rgba(sh))
    if mask & 1:
        img.alpha_composite(cd_cap(64), (0, 0))
    img = round_corners(img, mask, 10, 8)
    return small(img)


def cd_tiles():
    cells = {m: cd_solid(m) for m in range(16)}
    for idx in SLOPES:
        cells[idx] = slope_from(cd_body(), cd_cap, idx)
    for e in range(4):
        img = big(T, T)
        d = ImageDraw.Draw(img)
        l = 3 if e & 1 else -4
        r = 61 if e & 2 else 68
        for x in (14, 50):
            d.rounded_rectangle(box(x - 3, 10, x + 3, 30), radius=S(2), fill=rgba(CD['woodd']))
        d.rounded_rectangle(box(l, 0, r, 15), radius=S(5), fill=rgba(CD['wood']))
        d.rounded_rectangle(box(l, 0, r, 5), radius=S(3), fill=rgba(CD['woodl']))
        d.line(pts([(l + 3, 12), (r - 3, 12)]), fill=rgba(CD['woodd']), width=S(2))
        for x in (20, 44):
            d.ellipse(box(x - 1.6, 6.5, x + 1.6, 9.7), fill=rgba(CD['woodd']))
        cells[22 + e] = small(img)
    # ladder: pastel mint rungs on wooden rails
    img = big(T, T)
    d = ImageDraw.Draw(img)
    for x in (12, 46):
        d.rounded_rectangle(box(x, -3, x + 7, 67), radius=S(3), fill=rgba(CD['wood']))
        d.line(pts([(x + 2, 0), (x + 2, 64)]), fill=rgba(CD['woodl']), width=S(1.5))
    for y in (8, 30, 52):
        d.rounded_rectangle(box(17, y, 49, y + 6), radius=S(3), fill=rgba(CD['mint']))
        d.line(pts([(20, y + 1.5), (46, y + 1.5)]), fill=rgba(lighten(CD['mint'], 0.4)), width=S(1.2))
    cells[26] = outline(small(img), CD['line'], 1)
    # hazard: a tray of upturned pastel push-pins
    img = big(T, T)
    d = ImageDraw.Draw(img)
    d.rounded_rectangle(box(0, 50, 64, 64), radius=S(3), fill=rgba((120, 106, 160)))
    d.rectangle(box(0, 50, 64, 53), fill=rgba((160, 146, 200)))
    cols = [CD['coral'], CD['yellow'], CD['sky'], CD['mint']]
    for i in range(4):
        x = i * 16 + 8
        d.polygon(pts([(x - 1.6, 50), (x, 26), (x + 1.6, 50)]), fill=rgba((214, 220, 236)))
        d.ellipse(box(x - 6, 40, x + 6, 52), fill=rgba(cols[i]))
        d.ellipse(box(x - 4, 41, x + 1, 45), fill=rgba(lighten(cols[i], 0.5)))
    cells[27] = outline(small(img), CD['line'], 1)
    cells[28] = water_cell(True, (120, 200, 240), (240, 252, 255), 150)
    cells[29] = water_cell(False, (120, 200, 240), (240, 252, 255), 150)
    atlas_save('cd', cells)
    # platform: a pastel toy plank with bolts
    p = big(192, 32)
    d = ImageDraw.Draw(p)
    d.rounded_rectangle(box(3, 3, 189, 27), radius=S(10), fill=rgba(CD['mint']))
    d.rounded_rectangle(box(3, 3, 189, 11), radius=S(5), fill=rgba(lighten(CD['mint'], 0.35)))
    d.rounded_rectangle(box(3, 21, 189, 27), radius=S(5), fill=rgba(darken(CD['mint'], 0.18)))
    for x in (20, 96, 172):
        d.ellipse(box(x - 4, 11, x + 4, 19), fill=rgba(CD['yellow']))
        d.ellipse(box(x - 2, 12, x + 1, 15), fill=rgba(lighten(CD['yellow'], 0.6)))
    save(outline(small(p), CD['line'], 2), 'cd_platform.png')


# ---- heroes: two round chunky robots
def cd_robot(main, pose):
    """pose: dict with bob, sq (squash), lean, legs (lf, rf as (dx, lift)),
    arms (angles in degrees, 0 = down, + = forward), eyes ('open','happy','hurt','up'),
    climb (bool) ."""
    img = big(128, 128)
    d = ImageDraw.Draw(img)
    line = (54, 40, 74)
    dark = darken(main, 0.28)
    light = lighten(main, 0.4)
    bob = pose.get('bob', 0)
    sq = pose.get('sq', 1.0)
    lean = pose.get('lean', 0)
    cx = 64 + lean
    bw = 31 * (2 - sq) ** 0.5
    bh = 30 * sq
    cy = 128 - 14 - bh + bob   # body centre
    # legs (behind body)
    lf, rf = pose.get('legs', ((-12, 0), (12, 0)))
    for (lx, lift), shade in ((rf, darken(dark, 0.15)), (lf, dark)):
        fx = 64 + lx + lean * 0.3
        fy = 128 - lift
        d.rounded_rectangle(box(fx - 4, cy + bh * 0.5, fx + 4, fy - 6), radius=S(3), fill=rgba((90, 84, 110)))
        d.rounded_rectangle(box(fx - 10, fy - 11, fx + 11, fy - 1), radius=S(5), fill=rgba(shade))
        d.rounded_rectangle(box(fx - 9, fy - 10.5, fx + 10, fy - 7), radius=S(3), fill=rgba(lighten(shade, 0.25)))
    arms = pose.get('arms', (10, -10))

    def arm(ang, back):
        sx = cx + (-bw * 0.75 if back else bw * 0.75) * (0.6 if pose.get('climb') else 1)
        sy = cy + 4
        a = math.radians(ang)
        ex = sx + math.sin(a) * 20 * (1 if not back else 1)
        ey = sy + math.cos(a) * 20
        col = dark if back else main
        d.line([(sx * SS, sy * SS), (ex * SS, ey * SS)], fill=rgba((90, 84, 110)), width=S(5))
        d.ellipse(box(ex - 6.5, ey - 6.5, ex + 6.5, ey + 6.5), fill=rgba(col))
        d.ellipse(box(ex - 4, ey - 5, ex, ey - 1), fill=rgba(lighten(col, 0.4)))
    arm(arms[1], True)
    # antenna
    tip = pose.get('ant', 0)
    ax, ay = cx - 4 + tip, cy - bh - 14
    d.line([((cx - 2) * SS, (cy - bh + 4) * SS), (ax * SS, ay * SS)], fill=rgba((90, 84, 110)), width=S(3))
    d.ellipse(box(ax - 5, ay - 5, ax + 5, ay + 5), fill=rgba(CD['yellow']))
    d.ellipse(box(ax - 3, ay - 3.5, ax, ay - 0.5), fill=rgba((255, 250, 220)))
    # body: one round chunky shell
    d.ellipse(box(cx - bw, cy - bh, cx + bw, cy + bh), fill=rgba(dark))
    d.ellipse(box(cx - bw + 1, cy - bh, cx + bw - 1, cy + bh - 5), fill=rgba(main))
    d.ellipse(box(cx - bw * 0.7, cy - bh * 0.88, cx + bw * 0.1, cy - bh * 0.45), fill=rgba(light, 200))
    # belly band
    d.chord(box(cx - bw + 1, cy - bh, cx + bw - 1, cy + bh - 5), 25, 155, fill=rgba(lighten(main, 0.18)))
    d.ellipse(box(cx + 4, cy + bh * 0.42, cx + 12, cy + bh * 0.42 + 8), fill=rgba(CD['yellow']))
    # visor, shifted forward (facing right)
    vx = cx + 6 if not pose.get('climb') else cx
    vy = cy - bh * 0.22
    d.rounded_rectangle(box(vx - 20, vy - 12, vx + 20, vy + 12), radius=S(11), fill=rgba((44, 40, 70)))
    d.rounded_rectangle(box(vx - 18, vy - 10, vx + 18, vy - 3), radius=S(6), fill=rgba((70, 66, 104)))
    eyes = pose.get('eyes', 'open')
    ec = (140, 250, 230)
    if pose.get('climb'):
        pass   # back to camera: visor shows no eyes
    else:
        for ex in (vx - 7, vx + 9):
            if eyes == 'open':
                d.rounded_rectangle(box(ex - 3.5, vy - 6, ex + 3.5, vy + 6), radius=S(3.5), fill=rgba(ec))
                d.ellipse(box(ex - 2, vy - 5, ex + 0.5, vy - 2), fill=(255, 255, 255, 255))
            elif eyes == 'blink':
                d.line(pts([(ex - 4, vy + 1), (ex + 4, vy + 1)]), fill=rgba(ec), width=S(2.5))
            elif eyes == 'happy':
                d.arc(box(ex - 5, vy - 3, ex + 5, vy + 7), 200, 340, fill=rgba(ec), width=S(2.5))
            elif eyes == 'hurt':
                d.line(pts([(ex - 4, vy - 4), (ex + 4, vy + 4)]), fill=rgba((255, 140, 140)), width=S(2.5))
                d.line(pts([(ex - 4, vy + 4), (ex + 4, vy - 4)]), fill=rgba((255, 140, 140)), width=S(2.5))
            elif eyes == 'focus':
                d.rounded_rectangle(box(ex - 3.5, vy - 3, ex + 3.5, vy + 5), radius=S(3), fill=rgba(ec))
                d.line(pts([(ex - 5, vy - 6), (ex + 4, vy - 3)]), fill=rgba(ec), width=S(2))
    if pose.get('climb'):
        # seen from behind: a back panel instead of a face
        d.rounded_rectangle(box(cx - 12, cy - 10, cx + 12, cy + 10), radius=S(5), fill=rgba(dark))
        for k in range(3):
            d.line(pts([(cx - 7, cy - 5 + k * 5), (cx + 7, cy - 5 + k * 5)]), fill=rgba(light), width=S(1.5))
    else:
        # cheek light
        d.ellipse(box(vx + 14, vy + 9, vx + 20, vy + 13), fill=rgba(lighten(main, 0.5), 200))
    arm(arms[0], False)
    out = outline(small(img), line, 2)
    return out


def cd_heroes():
    P = []
    names = []
    dur = []

    def add(n, ms, **pose):
        names.append(n)
        dur.append(ms)
        P.append(pose)
    add('idle0', 420, bob=0, sq=1.0, arms=(8, -8))
    add('idle1', 420, bob=1, sq=0.97, arms=(10, -10), ant=1)
    add('idle2', 420, bob=2, sq=0.94, arms=(12, -12), ant=2, eyes='blink')
    for k in range(4):
        s = math.sin(k * math.pi / 2)
        c = math.cos(k * math.pi / 2)
        add('walk%d' % k, 110, bob=-abs(c) * 3, sq=1.0 + 0.03 * abs(c),
            legs=((-10 + 9 * c, max(0, s) * 8), (10 - 9 * c, max(0, -s) * 8)),
            arms=(-30 * c, 30 * c), ant=-2 * c, lean=2)
    add('jump', 100, bob=-6, sq=1.08, legs=((-8, 10), (12, 4)), arms=(150, 160), ant=-4, eyes='happy')
    add('fall', 100, bob=-4, sq=0.96, legs=((-13, 2), (13, 6)), arms=(120, -120), ant=4)
    for k in range(4):
        c = math.cos(k * math.pi / 2)
        s = math.sin(k * math.pi / 2)
        add('push%d' % k, 140, bob=-abs(s), sq=0.96, lean=7,
            legs=((-16 + 6 * c, max(0, s) * 5), (-2 - 6 * c, max(0, -s) * 5)),
            arms=(92, 82), eyes='focus', ant=-4)
    add('climb0', 160, climb=True, arms=(170, 150), legs=((-10, 8), (10, 0)), ant=-1)
    add('climb1', 160, climb=True, arms=(150, 170), legs=((-10, 0), (10, 8)), ant=1)
    add('hurt', 200, bob=-2, sq=0.9, lean=-6, legs=((-14, 6), (10, 0)), arms=(-120, 120), eyes='hurt', ant=6)
    add('cheer0', 180, bob=-2, sq=1.04, arms=(170, -170), eyes='happy', ant=-2)
    add('cheer1', 180, bob=-12, sq=1.08, legs=((-10, 6), (10, 6)), arms=(150, -150), eyes='happy', ant=3)
    tags = [('idle', 0, 2, 'pingpong'), ('walk', 3, 6, 'forward'), ('jump', 7, 7, 'forward'),
            ('fall', 8, 8, 'forward'), ('push', 9, 12, 'forward'), ('climb', 13, 14, 'forward'),
            ('hurt', 15, 15, 'forward'), ('cheer', 16, 17, 'forward')]
    for fn, col in (('cd_hero', CD['coral']), ('cd_hero2', CD['sky'])):
        frames = [cd_robot(col, p) for p in P]
        save(sheet(frames), fn + '.png')
        with open(os.path.join(OUT, fn + '.json'), 'w') as f:
            json.dump(aseprite_json(fn + '.png', names, dur, tags), f, indent=1)
    return tags


def cd_items():
    L = CD['line']

    def it(w, h, fn, glow=None, ow=2):
        img = big(w, h)
        fn(ImageDraw.Draw(img))
        out = outline(small(img), L, ow)
        return soft_glow(out, glow, 4, 0.7) if glow else out

    def crate(d):
        w, wd, wl = CD['wood'], CD['woodd'], CD['woodl']
        d.rounded_rectangle(box(3, 3, 61, 61), radius=S(7), fill=rgba(wd))
        d.rounded_rectangle(box(4, 4, 60, 57), radius=S(6), fill=rgba(w))
        d.rounded_rectangle(box(12, 12, 52, 50), radius=S(4), fill=rgba(mix(w, wd, 0.35)))
        d.rounded_rectangle(box(13, 13, 51, 47), radius=S(4), fill=rgba(lighten(w, 0.08)))
        d.rounded_rectangle(box(4, 4, 60, 9), radius=S(4), fill=rgba(wl))
        for (x, y) in ((8, 8), (56, 8), (8, 53), (56, 53)):
            d.ellipse(box(x - 2, y - 2, x + 2, y + 2), fill=rgba(wd))
        d.polygon(pts(star_poly(32, 31, 13)), fill=rgba(CD['yellow']))
        d.polygon(pts(star_poly(31, 29, 6)), fill=rgba(lighten(CD['yellow'], 0.55)))
    save(drop_shadow(it(64, 64, crate), 0, 1, 1, 60), 'cd_item_crate.png')

    for pressed in (0, 1):
        def plate(d, p=pressed):
            d.rounded_rectangle(box(2, 10, 62, 16), radius=S(2), fill=rgba((150, 140, 180)))
            top = 9 if p else 3
            c = CD['mint'] if p else CD['yellow']
            d.rounded_rectangle(box(7, top, 57, 12), radius=S(3), fill=rgba(darken(c, 0.2)))
            d.rounded_rectangle(box(7, top, 57, top + 3), radius=S(2), fill=rgba(lighten(c, 0.3)))
        save(it(64, 16, plate, glow=(CD['mint'] if pressed else None), ow=1), 'cd_item_plate%d.png' % pressed)

    def gate(d):
        for x in (6, 58):
            d.rounded_rectangle(box(x - 5, 4, x + 5, 126), radius=S(4), fill=rgba(CD['wood']))
            d.ellipse(box(x - 7, 0, x + 7, 14), fill=rgba(CD['yellow']))
        bar = Image.new('L', (64 * SS, 128 * SS), 0)
        bd = ImageDraw.Draw(bar)
        bd.rounded_rectangle(box(12, 8, 52, 122), radius=S(5), fill=255)
        stripes = Image.new('RGBA', bar.size, rgba((255, 250, 245)))
        sd = ImageDraw.Draw(stripes)
        for k in range(-4, 12):
            y = k * 16
            sd.polygon(pts([(0, y), (64, y - 20), (64, y - 12), (0, y + 8)]), fill=rgba(CD['coral']))
        img_ = Image.new('RGBA', bar.size)
        img_.paste(stripes, (0, 0), bar)
        d._image.alpha_composite(img_)
        d.rounded_rectangle(box(12, 8, 52, 14), radius=S(4), fill=(255, 255, 255, 110))
    save(it(64, 128, gate), 'cd_item_gate.png')

    for on in (0, 1):
        def lever(d, o=on):
            ang = math.radians(35 if o else -35)
            bx, by = 32, 50
            ex, ey = bx + math.sin(ang) * 30, by - math.cos(ang) * 30
            d.line([(bx * SS, by * SS), (ex * SS, ey * SS)], fill=rgba((120, 112, 150)), width=S(5))
            c = CD['mint'] if o else CD['coral']
            d.ellipse(box(ex - 8, ey - 8, ex + 8, ey + 8), fill=rgba(c))
            d.ellipse(box(ex - 5, ey - 6, ex - 1, ey - 2), fill=rgba(lighten(c, 0.6)))
            d.chord(box(14, 40, 50, 76), 180, 360, fill=rgba(CD['wood']))
            d.rounded_rectangle(box(10, 54, 54, 62), radius=S(3), fill=rgba(CD['woodd']))
            d.rectangle(box(16, 48, 48, 50), fill=rgba(CD['woodl']))
        save(it(64, 64, lever), 'cd_item_lever%d.png' % on)

    save(it(64, 64, lambda d: key_shape(d, CD['yellow'], CD['woodd'], (255, 248, 210)), glow=(255, 230, 140)),
         'cd_item_key.png')

    def door(d):
        d.rounded_rectangle(box(4, 6, 60, 127), radius=S(26), fill=rgba(CD['woodd']))
        d.rounded_rectangle(box(9, 11, 55, 127), radius=S(22), fill=rgba(CD['sky']))
        d.rounded_rectangle(box(15, 20, 49, 60), radius=S(16), fill=rgba(lighten(CD['sky'], 0.3)))
        d.rounded_rectangle(box(15, 68, 49, 118), radius=S(5), fill=rgba(lighten(CD['sky'], 0.18)))
        d.ellipse(box(42, 80, 50, 88), fill=rgba(CD['yellow']))
        d.polygon(pts(star_poly(32, 40, 9)), fill=rgba(CD['yellow']))
    save(it(64, 128, door), 'cd_item_door.png')

    frames = []
    for k in range(6):
        sx = max(0.12, abs(math.cos(k * math.pi / 6)))
        edge = k in (2, 3, 4)

        def coin(d, sx=sx, k=k):
            d.polygon(pts(star_poly(32, 33, 25, 0.5, sx=sx)), fill=rgba((230, 150, 60)))
            d.polygon(pts(star_poly(32, 31, 23, 0.5, sx=sx)), fill=rgba(CD['yellow']))
            d.polygon(pts(star_poly(32, 30, 10, 0.5, sx=sx)), fill=rgba(lighten(CD['yellow'], 0.6)))
        frames.append(it(64, 64, coin, glow=(255, 236, 160)))
    save(sheet(frames), 'cd_item_coin.png')

    def goal(d):
        # a shared exit: a tall arched toy door with a two-colour pennant on top
        d.rounded_rectangle(box(10, 40, 86, 159), radius=S(36), fill=rgba(CD['wood']))
        d.rounded_rectangle(box(18, 48, 78, 159), radius=S(30), fill=rgba((255, 246, 220)))
        d.rounded_rectangle(box(24, 56, 72, 159), radius=S(24), fill=rgba((255, 226, 150)))
        d.polygon(pts(star_poly(48, 92, 14)), fill=rgba((255, 255, 240)))
        d.rounded_rectangle(box(46, 2, 50, 44), radius=S(2), fill=rgba((120, 112, 150)))
        d.polygon(pts([(50, 4), (80, 11), (50, 18)]), fill=rgba(CD['coral']))
        d.polygon(pts([(50, 18), (80, 25), (50, 32)]), fill=rgba(CD['sky']))
        d.ellipse(box(44, 0, 52, 8), fill=rgba(CD['yellow']))
        d.rounded_rectangle(box(6, 150, 90, 159), radius=S(3), fill=rgba(CD['woodd']))
    save(soft_glow(it(96, 160, goal), (255, 220, 140), 6, 0.6), 'cd_item_goal.png')
    save(it(64, 64, lambda d: heart(d, 32, 30, 20, CD['coral'], (255, 220, 214))), 'cd_item_heart.png')


def cd_backdrops():
    W = H = 1024
    rnd = random.Random('cd-bg')
    # far: a warm playroom wall with soft wallpaper stripes, a window and bunting
    bg = vgrad(W, H, (255, 240, 222), (250, 214, 196))
    d = ImageDraw.Draw(bg)
    for i in range(0, W, 64):
        d.rectangle([i, 0, i + 30, H], fill=(255, 246, 232, 255))
    for i in range(0, W, 64):
        for y in range(40, H, 96):
            d.ellipse([i + 44, y, i + 52, y + 8], fill=(246, 206, 196, 255))
    for wx in (200, 712):
        d.rounded_rectangle([wx - 120, 170, wx + 120, 470], radius=40, fill=(222, 196, 170, 255))
        d.rounded_rectangle([wx - 106, 184, wx + 106, 456], radius=30, fill=(190, 226, 250, 255))
        d.rounded_rectangle([wx - 106, 340, wx + 106, 456], radius=30, fill=(214, 240, 252, 255))
        d.ellipse([wx - 70, 250, wx + 10, 290], fill=(255, 255, 255, 255))
        d.ellipse([wx - 40, 236, wx + 40, 286], fill=(255, 255, 255, 255))
        d.rectangle([wx - 4, 184, wx + 4, 456], fill=(222, 196, 170, 255))
        d.rectangle([wx - 106, 316, wx + 106, 324], fill=(222, 196, 170, 255))
    cols = [CD['coral'], CD['yellow'], CD['sky'], CD['mint'], CD['block']]
    for k in range(32):
        x = k * 32
        yy = 80 + 30 * math.sin(k / 32 * math.tau * 2) ** 2
        d.polygon([(x, yy), (x + 26, yy + 2), (x + 13, yy + 34)], fill=rgba(lighten(cols[k % 5], 0.35)))
    d.line([(x, 80) for x in (0,)] + [(W, 80)], fill=(200, 170, 150, 255), width=1)
    d.rectangle([0, 900, W, H], fill=(236, 196, 160, 255))
    d.rectangle([0, 892, W, 904], fill=(250, 226, 200, 255))
    bg = bg.filter(ImageFilter.GaussianBlur(1.2))
    save(bg, 'cd_bg_0.png')
    # mid: shelves of toys, soft desaturated
    mid = Image.new('RGBA', (W, H), (0, 0, 0, 0))
    d = ImageDraw.Draw(mid)
    shelf = (226, 186, 168)
    for sy in (560, 760):
        d.rectangle([0, sy, W, sy + 18], fill=rgba(shelf))
        d.rectangle([0, sy + 18, W, sy + 26], fill=rgba(darken(shelf, 0.08)))
        x = 10
        while x < W - 60:
            kind = rnd.randrange(4)
            c = mix(cols[rnd.randrange(5)], (236, 210, 200), 0.45)
            if kind == 0:
                s = rnd.uniform(40, 70)
                d.rounded_rectangle([x, sy - s, x + s, sy], radius=10, fill=rgba(c))
                d.text((x + s / 2 - 4, sy - s / 2 - 6), 'ABC'[rnd.randrange(3)], fill=rgba(lighten(c, 0.5)))
                x += s + rnd.uniform(6, 20)
            elif kind == 1:
                r = rnd.uniform(22, 34)
                d.ellipse([x, sy - 2 * r, x + 2 * r, sy], fill=rgba(c))
                d.ellipse([x + r * 0.4, sy - 1.6 * r, x + r * 0.9, sy - 1.2 * r], fill=rgba(lighten(c, 0.4)))
                x += 2 * r + rnd.uniform(8, 20)
            elif kind == 2:
                hgt = rnd.uniform(60, 110)
                d.rounded_rectangle([x, sy - hgt, x + 26, sy], radius=6, fill=rgba(c))
                d.rounded_rectangle([x + 30, sy - hgt * 0.8, x + 52, sy], radius=6, fill=rgba(lighten(c, 0.15)))
                x += 60
            else:
                s = rnd.uniform(50, 80)
                d.polygon([(x, sy), (x + s, sy), (x + s / 2, sy - s * 0.9)], fill=rgba(c))
                x += s + 10
    for x in (0, 512):
        d.rectangle([x, 520, x + 18, H], fill=rgba(darken(shelf, 0.04)))
    d.rectangle([0, 960, W, H], fill=rgba((214, 170, 140)))
    save(mid.filter(ImageFilter.GaussianBlur(0.8)), 'cd_bg_1.png')
    # near: big soft toy blocks and a rug edge along the bottom
    near = Image.new('RGBA', (W, H), (0, 0, 0, 0))
    d = ImageDraw.Draw(near)
    d.rectangle([0, 940, W, H], fill=rgba((200, 150, 170)))
    for x in range(0, W, 32):
        d.rectangle([x, 940, x + 16, 950], fill=rgba((230, 186, 204)))
    x = 0
    stack = [(0, 150, CD['coral']), (140, 110, CD['mint']), (360, 170, CD['sky']),
             (520, 120, CD['yellow']), (700, 140, CD['block']), (860, 120, CD['coral'])]
    for sx, s, c in stack:
        c = mix(c, (190, 160, 170), 0.35)
        d.rounded_rectangle([sx, 940 - s, sx + s, 945], radius=22, fill=rgba(darken(c, 0.12)))
        d.rounded_rectangle([sx + 6, 946 - s, sx + s - 6, 920], radius=18, fill=rgba(c))
        d.ellipse([sx + s * 0.3, 940 - s * 0.7, sx + s * 0.7, 940 - s * 0.3], fill=rgba(lighten(c, 0.25)))
    for sx, s in ((70, 90), (600, 80)):
        c = mix(CD['yellow'], (190, 160, 170), 0.35)
        top = 940 - 150 if sx < 140 else 940 - 120
        d.rounded_rectangle([sx, top - s, sx + s, top + 4], radius=16, fill=rgba(darken(c, 0.1)))
        d.rounded_rectangle([sx + 5, top - s + 4, sx + s - 5, top - 6], radius=14, fill=rgba(c))
    save(near, 'cd_bg_2.png')


# ============================================================ CLIFFSIDE (cs)
CS = dict(rock=(196, 140, 96), rockd=(140, 92, 66), rockl=(236, 186, 130), rockx=(110, 70, 56),
          grass=(126, 176, 64), grassd=(80, 130, 52), grassl=(206, 226, 104),
          plank=(176, 112, 64), plankd=(118, 70, 42), plankl=(226, 164, 98),
          line=(70, 40, 34), gold=(255, 200, 70), goldd=(206, 128, 34))


def cs_body(seed=0):
    """Seamless warm sandstone: strata bands, blocky cracks, warm light."""
    rnd = random.Random('cs-rock%d' % seed)
    P = T * SS
    img = vgrad(P, P, CS['rock'], CS['rock'])
    d = ImageDraw.Draw(img)
    # strata: horizontal bands with a periodic wobble
    n = periodic_noise(P, 3, rnd)
    for y0, c in ((10, CS['rockl']), (26, mix(CS['rock'], CS['rockd'], 0.4)), (44, lighten(CS['rock'], 0.1)),
                  (56, mix(CS['rock'], CS['rockd'], 0.25))):
        poly = [(x, S(y0) + n(x) * S(1.6)) for x in range(0, P + 1, 8)]
        poly += [(x, S(y0 + 5) + n(x + 50) * S(1.3)) for x in range(P, -1, -8)]
        d.polygon(poly, fill=rgba(c, 120))
    # stone blocks: soft dark cracks, wrapping both ways
    for (x, y, w, h) in ((4, 2, 30, 20), (36, 6, 26, 18), (-10, 26, 30, 18), (24, 28, 28, 16), (54, 26, 22, 20),
                         (8, 48, 26, 18), (38, 48, 28, 18)):
        for ox in (-64, 0, 64):
            for oy in (-64, 0, 64):
                bx, by = x + ox, y + oy
                d.rounded_rectangle(box(bx, by, bx + w, by + h), radius=S(5), outline=rgba(CS['rockd'], 150), width=S(1.4))
                d.line(pts([(bx + 4, by + 1.5), (bx + w - 5, by + 1.5)]), fill=rgba(CS['rockl'], 120), width=S(1.2))
    for _ in range(40):
        x, y, r = rnd.uniform(0, P), rnd.uniform(0, P), rnd.uniform(1, 3) * SS
        c = CS['rockl'] if rnd.random() < 0.5 else CS['rockd']
        for ox in (-P, 0, P):
            for oy in (-P, 0, P):
                d.ellipse([x + ox - r, y + oy - r * 0.7, x + ox + r, y + oy + r * 0.7], fill=rgba(c, 70))
    img.putalpha(255)   # ImageDraw writes alpha; a texture must stay opaque
    return img


def cs_cap(w, rnd=None):
    rnd = rnd or random.Random('cs-cap')
    img = big(w, 26)
    d = ImageDraw.Draw(img)
    d.rectangle(box(0, 2, w, 14), fill=rgba(CS['grassd']))
    poly = [(0, 2), (w, 2), (w, 12)]
    for i in range(w // 6, -1, -1):
        x = i * 6
        poly.append((x, 13 + (6 if i % 3 == 0 else (3 if i % 3 == 1 else 9))))
    poly.append((0, 12))
    d.polygon(pts(poly), fill=rgba(CS['grassd']))
    d.rectangle(box(0, 2, w, 10), fill=rgba(CS['grass']))
    d.rectangle(box(0, 2, w, 5), fill=rgba(CS['grassl']))
    for i in range(w // 4 + 1):
        x = i * 4 + (i * 7 % 3)
        h = 2 + (i * 5 % 4)
        d.polygon(pts([(x, 3), (x + 1.5, 3 - h), (x + 3, 3)]), fill=rgba(CS['grassl'] if i % 2 else CS['grass']))
    # a few flowers
    for i in range(0, w, 23):
        fx = i + 9
        d.ellipse(box(fx - 1.6, 0.4, fx + 1.6, 3.6), fill=rgba((255, 236, 170) if i % 2 else (255, 160, 120)))
    return img


def cs_solid(mask):
    img = cs_body()
    d = ImageDraw.Draw(img)
    sh = CS['rockx']
    if mask & 2:
        for k in range(8):
            d.line(pts([(63.5 - k, 0), (63.5 - k, 64)]), fill=rgba(sh, int(150 * (1 - k / 8))), width=SS)
    if mask & 8:
        for k in range(6):
            d.line(pts([(k + 0.5, 0), (k + 0.5, 64)]), fill=rgba(CS['rockl'], int(150 * (1 - k / 6))), width=SS)
    if mask & 4:
        for k in range(8):
            d.line(pts([(0, 63.5 - k), (64, 63.5 - k)]), fill=rgba(sh, int(160 * (1 - k / 8))), width=SS)
    if mask & 1:
        # warm sunlit lip under the grass
        for k in range(10):
            d.line(pts([(0, 12 + k), (64, 12 + k)]), fill=rgba(CS['rockl'], int(110 * (1 - k / 10))), width=SS)
    img = Image.alpha_composite(cs_body(), img)
    if mask & 1:
        img.alpha_composite(cs_cap(64), (0, 0))
    img = round_corners(img, mask, 12, 9)
    return small(img)


def cs_tiles():
    cells = {m: cs_solid(m) for m in range(16)}
    for idx in SLOPES:
        cells[idx] = slope_from(cs_body(), cs_cap, idx)
    for e in range(4):
        img = big(T, T)
        d = ImageDraw.Draw(img)
        l = 2 if e & 1 else -3
        r = 62 if e & 2 else 67
        # rope-lashed planks on a beam with a bracket
        for x in ((10, 54) if True else ()):
            d.polygon(pts([(x - 3, 14), (x + 3, 14), (x + 1, 34), (x - 1, 34)]), fill=rgba(CS['plankd']))
        d.rectangle(box(l, 12, r, 17), fill=rgba(CS['plankd']))
        for k, x in enumerate(range(-4, 68, 16)):
            x0, x1 = max(l, x), min(r, x + 15)
            if x1 - x0 < 3:
                continue
            c = CS['plank'] if k % 2 else mix(CS['plank'], CS['plankl'], 0.3)
            d.rounded_rectangle(box(x0, 0, x1, 13), radius=S(2.5), fill=rgba(c))
            d.line(pts([(x0 + 1.5, 2), (x1 - 1.5, 2)]), fill=rgba(CS['plankl']), width=S(1.5))
            d.line(pts([(x0 + 3, 7), (x1 - 4, 8)]), fill=rgba(darken(c, 0.18)), width=S(1))
        for x in (10, 54):
            d.rectangle(box(x - 3, 9, x + 3, 15), fill=rgba((216, 190, 130)))
            d.line(pts([(x - 3, 11), (x + 3, 13)]), fill=rgba((160, 130, 80)), width=S(1))
        cells[22 + e] = outline(small(img), CS['line'], 1)
    img = big(T, T)
    d = ImageDraw.Draw(img)
    for x in (13, 45):
        d.rounded_rectangle(box(x, -3, x + 7, 67), radius=S(2), fill=rgba(CS['plank']))
        d.line(pts([(x + 2, 0), (x + 2, 64)]), fill=rgba(CS['plankl']), width=S(1.5))
    for y in (10, 32, 54):
        d.rounded_rectangle(box(17, y, 48, y + 5), radius=S(2), fill=rgba(CS['plankd']))
        d.line(pts([(18, y + 1), (47, y + 1)]), fill=rgba(CS['plankl']), width=S(1))
        for x in (16, 48):
            d.ellipse(box(x - 3, y - 1, x + 3, y + 6), fill=rgba((214, 188, 128)))
    cells[26] = outline(small(img), CS['line'], 1)
    # hazard: jagged slate shards
    img = big(T, T)
    d = ImageDraw.Draw(img)
    d.rectangle(box(0, 52, 64, 64), fill=rgba(CS['rockd']))
    for i, (x, h) in enumerate(((0, 28), (14, 20), (26, 32), (40, 22), (52, 30))):
        d.polygon(pts([(x - 2, 56), (x + 6, 56 - h), (x + 14, 56)]), fill=rgba((96, 100, 116)))
        d.polygon(pts([(x + 3, 56), (x + 6, 56 - h), (x + 8, 56)]), fill=rgba((176, 182, 196)))
    cells[27] = outline(small(img), CS['line'], 1)
    cells[28] = water_cell(True, (60, 150, 170), (230, 250, 240), 165)
    cells[29] = water_cell(False, (40, 120, 150), (200, 240, 240), 175)
    atlas_save('cs', cells)
    p = big(192, 32)
    d = ImageDraw.Draw(p)
    d.rounded_rectangle(box(3, 4, 189, 26), radius=S(6), fill=rgba(CS['rockd']))
    d.rounded_rectangle(box(3, 4, 189, 22), radius=S(6), fill=rgba(CS['rock']))
    d.rounded_rectangle(box(3, 4, 189, 9), radius=S(4), fill=rgba(CS['rockl']))
    for x in (64, 128):
        d.line(pts([(x, 6), (x - 2, 22)]), fill=rgba(CS['rockd']), width=S(1.5))
    for x in (12, 180):
        d.rectangle(box(x - 4, 4, x + 4, 26), fill=rgba(CS['plankd']))
    save(outline(small(p), CS['line'], 2), 'cs_platform.png')


def cs_items():
    L = CS['line']

    def it(w, h, fn, glow=None, ow=2):
        img = big(w, h)
        fn(ImageDraw.Draw(img))
        out = outline(small(img), L, ow)
        return soft_glow(out, glow, 4, 0.7) if glow else out

    frames = []
    for k in range(6):
        def coin(d, k=k):
            w = 22 * abs(math.cos(k * math.pi / 6)) + 3
            d.ellipse(box(32 - w, 10, 32 + w, 54), fill=rgba(CS['goldd']))
            d.ellipse(box(32 - w + 2.5, 12, 32 + w - 2.5, 50), fill=rgba(CS['gold']))
            if w > 10:
                d.ellipse(box(32 - w * 0.6, 18, 32 + w * 0.6, 44), outline=rgba(CS['goldd']), width=S(2))
                d.polygon(pts([(32, 22), (32 + w * 0.22, 31), (32, 40), (32 - w * 0.22, 31)]), fill=rgba(lighten(CS['gold'], 0.5)))
            if w > 7:
                d.arc(box(32 - w + 4, 14, 32 + w - 4, 48), 200, 250, fill=(255, 250, 220, 255), width=S(2))
        frames.append(it(64, 64, coin, glow=(255, 220, 120)))
    save(sheet(frames), 'cs_item_coin.png')
    save(it(64, 64, lambda d: heart(d, 32, 30, 20, (226, 64, 64), (255, 190, 170))), 'cs_item_heart.png')
    save(it(64, 64, lambda d: key_shape(d, CS['gold'], CS['goldd'], (255, 244, 200)), glow=(255, 220, 120)),
         'cs_item_key.png')

    def door(d):
        d.rounded_rectangle(box(2, 4, 62, 127), radius=S(28), fill=rgba(CS['rockd']))
        d.rounded_rectangle(box(8, 10, 56, 127), radius=S(24), fill=rgba(CS['plankd']))
        for x in (8, 20, 32, 44):
            d.rectangle(box(x + 1, 10, x + 11, 127), fill=rgba(CS['plank'] if x % 24 else mix(CS['plank'], CS['plankl'], 0.3)))
        dm = shape(64, 128, lambda m: m.rounded_rectangle(box(8, 10, 56, 127), radius=S(24), fill=255))
        d._image.putalpha(ImageChops.lighter(ImageChops.multiply(d._image.split()[3], dm),
                                             shape(64, 128, lambda m: m.rounded_rectangle(box(2, 4, 62, 127), radius=S(28), outline=255, width=S(6)))))
        for y in (40, 96):
            d.rectangle(box(8, y, 56, y + 6), fill=rgba((90, 80, 84)))
            for x in (14, 50):
                d.ellipse(box(x - 2, y + 1, x + 2, y + 5), fill=rgba((180, 170, 160)))
        d.ellipse(box(44, 66, 52, 74), fill=rgba(CS['gold']))
    save(it(64, 128, door), 'cs_item_door.png')

    for up in (0, 1):
        def cp(d, u=up):
            d.rounded_rectangle(box(28, 6, 34, 92), radius=S(2), fill=rgba(CS['plankd']))
            d.ellipse(box(26, 2, 36, 12), fill=rgba(CS['gold'] if u else (170, 160, 150)))
            d.rounded_rectangle(box(18, 86, 46, 95), radius=S(3), fill=rgba(CS['rockd']))
            if u:
                d.polygon(pts([(34, 10), (60, 14), (54, 24), (60, 34), (34, 36)]), fill=rgba((230, 80, 60)))
                d.polygon(pts([(34, 10), (60, 14), (58, 18), (34, 16)]), fill=rgba((255, 140, 100)))
                d.polygon(pts(star_poly(44, 23, 5)), fill=rgba(CS['gold']))
            else:
                d.polygon(pts([(34, 60), (44, 62), (42, 86), (34, 86)]), fill=rgba((160, 80, 70)))
        save(it(64, 96, cp, glow=((255, 210, 120) if up else None)), 'cs_item_checkpoint%d.png' % up)

    def goal(d):
        d.ellipse(box(26, 40, 70, 150), fill=(255, 236, 170, 255))
        d.ellipse(box(34, 56, 62, 150), fill=(255, 252, 230, 255))
        arch = shape(96, 160, lambda m: (m.rounded_rectangle(box(4, 10, 92, 160), radius=S(44), fill=255),
                                         m.rounded_rectangle(box(22, 30, 74, 160), radius=S(26), fill=0)))
        stone = Image.new('RGBA', arch.size, rgba(CS['rock']))
        sd = ImageDraw.Draw(stone)
        for k in range(9):
            a = math.radians(180 + k * 22.5)
            sd.line([(48 * SS, 54 * SS), ((48 + math.cos(a) * 60) * SS, (54 + math.sin(a) * 60) * SS)],
                    fill=rgba(CS['rockd']), width=S(1.6))
        for y in range(70, 160, 18):
            sd.line(pts([(4, y), (22, y)]), fill=rgba(CS['rockd']), width=S(1.6))
            sd.line(pts([(74, y), (92, y)]), fill=rgba(CS['rockd']), width=S(1.6))
        sd.rectangle(box(0, 0, 96, 30), fill=rgba(CS['rockl'], 90))
        d._image.paste(stone, (0, 0), arch)
        d.polygon(pts(star_poly(48, 14, 7)), fill=rgba(CS['gold']))
        d.rectangle(box(0, 150, 96, 160), fill=rgba(CS['rockd']))
    save(soft_glow(it(96, 160, goal), (255, 220, 140), 8, 0.8), 'cs_item_goal.png')

    for s in (0, 1):
        def spring(d, s=s):
            top = 22 if s == 0 else 4
            d.rounded_rectangle(box(12, 54, 52, 63), radius=S(3), fill=rgba(CS['plankd']))
            n = 4
            for k in range(n):
                y0 = 54 - (54 - top - 8) * k / n
                y1 = 54 - (54 - top - 8) * (k + 0.5) / n
                d.line(pts([(18, y0), (46, y1)]), fill=rgba((150, 156, 170)), width=S(3))
                d.line(pts([(46, y1), (18, y1 - (54 - top - 8) / n / 2)]), fill=rgba((200, 206, 220)), width=S(3))
            d.rounded_rectangle(box(8, top, 56, top + 9), radius=S(4), fill=rgba((230, 80, 60)))
            d.rounded_rectangle(box(8, top, 56, top + 3.5), radius=S(2), fill=rgba((255, 150, 120)))
        save(it(64, 64, spring), 'cs_item_spring%d.png' % s)

    for c in range(3):
        def crumble(d, c=c):
            rnd = random.Random('crumble%d' % c)
            pieces = [(0, 0, 22, 30), (21, 0, 43, 30), (42, 0, 64, 30)]
            for i, (x0, y0, x1, y1) in enumerate(pieces):
                dy = 0 if c == 0 else (c * 3 + i * 2) * (1 if i != 1 else 1.6)
                dx = 0 if c == 0 else (i - 1) * c * 2
                rot = (i - 1) * c
                poly = [(x0 + 1, y0 + 1), (x1 - 1, y0 + 1), (x1 - 2, y1 - 3), (x0 + 2, y1 - 1)]
                poly = [(x + dx + rot * (y - 15) * 0.05, y + dy + 16) for x, y in poly]
                d.polygon(pts(poly), fill=rgba(CS['rock']))
                d.line(pts([poly[0], poly[1]]), fill=rgba(CS['rockl']), width=S(3))
                if c > 0:
                    cx = (x0 + x1) / 2 + dx
                    d.line(pts([(cx, 20 + dy), (cx + 3, 30 + dy), (cx - 1, 38 + dy)]), fill=rgba(CS['rockx']), width=S(1.5))
            if c == 0:
                d.rectangle(box(1, 16, 63, 21), fill=rgba(CS['grass']))
            if c == 2:
                for _ in range(6):
                    x, y = rnd.uniform(6, 58), rnd.uniform(50, 62)
                    d.ellipse(box(x - 2, y - 2, x + 2, y + 2), fill=rgba(CS['rockd']))
        save(it(64, 64, crumble), 'cs_item_crumble%d.png' % c)


def cs_backdrops():
    W = H = 1024
    rnd = random.Random('cs-bg')
    sky = vgrad(W, H, (110, 150, 214), (255, 206, 150))
    low = vgrad(W, H, (0, 0, 0), (0, 0, 0))
    d = ImageDraw.Draw(sky)
    # sun glow
    glow = Image.new('RGBA', (W, H), (0, 0, 0, 0))
    gd = ImageDraw.Draw(glow)
    for r in range(320, 0, -16):
        gd.ellipse([700 - r, 520 - r, 700 + r, 520 + r], fill=(255, 236, 190, int(40 * (1 - r / 320)) + 4))
    gd.ellipse([660, 480, 740, 560], fill=(255, 250, 230, 255))
    sky.alpha_composite(glow.filter(ImageFilter.GaussianBlur(8)))
    # drifting cloud bands
    for _ in range(6):
        x, y = rnd.uniform(0, W), rnd.uniform(100, 380)
        for k in range(6):
            wrap_ellipse(d, x + k * 46, y + rnd.uniform(-8, 8), rnd.uniform(40, 80), rnd.uniform(10, 18), (255, 244, 232, 220), W)
    # far peaks with snow, lit from the right
    n = periodic_noise(W, 5, rnd, 0.55)
    peaks = Image.new('RGBA', (W, H), (0, 0, 0, 0))
    pd = ImageDraw.Draw(peaks)
    ys = [(x, 620 - (1 - abs(n(x)) / 1.9) ** 2 * 300 - abs(n(x * 3 + 300)) * 22) for x in range(0, W + 1, 4)]
    pd.polygon([(0, H)] + ys + [(W, H)], fill=(150, 156, 196, 255))
    snow = Image.new('L', (W, H), 0)
    sd2 = ImageDraw.Draw(snow)
    sd2.polygon([(0, H)] + [(x, y) for x, y in ys] + [(W, H)], fill=255)
    snowcap = Image.new('L', (W, H), 0)
    ImageDraw.Draw(snowcap).polygon([(x, 430 + 14 * math.sin(x / W * math.tau * 9)) for x in range(0, W + 1, 4)] + [(W, 0), (0, 0)], fill=255)
    capm = ImageChops.multiply(snow, snowcap)
    peaks.paste(Image.new('RGBA', (W, H), (250, 244, 246, 255)), (0, 0), capm)
    m = peaks.split()[3]
    peaks.putalpha(m)
    sky.alpha_composite(peaks)
    haze = vgrad(W, H, (0, 0, 0), (255, 214, 170))
    hm = Image.new('L', (W, H), 0)
    ImageDraw.Draw(hm).rectangle([0, 520, W, H], fill=255)
    hm = vgrad(W, H, (0, 0, 0), (180, 180, 180)).convert('L')
    sky = Image.composite(Image.new('RGBA', (W, H), (255, 214, 170, 255)), sky, hm.point(lambda v: max(0, v - 60)))
    save(sky.convert('RGBA'), 'cs_bg_0.png')

    def pines(d, n, base, amp, color, light, count, hmin, hmax, wrap):
        for i in range(count):
            x = i * W / count + rnd.uniform(-8, 8)
            y = base - n(x) * amp + rnd.uniform(0, 14)
            h = rnd.uniform(hmin, hmax)
            w = h * 0.36
            for o in (-W, 0, W):
                xx = x + o
                d.rectangle([xx - w * 0.06, y - h * 0.15, xx + w * 0.06, y + 10], fill=rgba(darken(color, 0.2)))
                for t in range(4):
                    ty = y - h * (0.15 + t * 0.22)
                    tw = w * (1 - t * 0.2)
                    d.polygon([(xx - tw, ty), (xx + tw, ty), (xx, ty - h * 0.38)], fill=rgba(color))
                    d.polygon([(xx, ty), (xx + tw, ty), (xx, ty - h * 0.38)], fill=rgba(light))

    mid = Image.new('RGBA', (W, H), (0, 0, 0, 0))
    d = ImageDraw.Draw(mid)
    for band, (col, lt, base, amp, cnt) in enumerate((((150, 150, 170), (190, 180, 180), 640, 50, 44),
                                                       ((110, 124, 130), (160, 160, 150), 720, 40, 38))):
        n2 = periodic_noise(W, 4, rnd)
        d.polygon([(0, H)] + [(x, base - n2(x) * amp) for x in range(0, W + 1, 4)] + [(W, H)], fill=rgba(col))
        pines(d, n2, base, amp, col, lt, cnt, 40, 80, True)
        mist = vgrad(W, 80, (255, 220, 190), (255, 220, 190))
        mm = vgrad(W, 80, (0, 0, 0), (170, 170, 170)).convert('L')
        layer = Image.new('RGBA', (W, H), (0, 0, 0, 0))
        layer.paste(mist, (0, base + 30), mm)
        mid.alpha_composite(Image.composite(layer, Image.new('RGBA', (W, H), (0, 0, 0, 0)), mid.split()[3]))
    save(mid, 'cs_bg_1.png')

    near = Image.new('RGBA', (W, H), (0, 0, 0, 0))
    d = ImageDraw.Draw(near)
    n3 = periodic_noise(W, 4, rnd, 0.6)
    # stepped cliffs: quantised noise gives flat-topped mesas
    top = [(x, 840 - round(n3(x) * 3) * 24) for x in range(0, W + 1, 4)]
    cliff = (150, 96, 74)
    d.polygon([(0, H)] + top + [(W, H)], fill=rgba(cliff))
    for i in range(1, len(top)):
        if top[i][1] != top[i - 1][1]:
            x = top[i][0]
            y0, y1 = min(top[i][1], top[i - 1][1]), H
            lit = top[i][1] > top[i - 1][1]
            d.rectangle([x - 2, y0, x + 24, y1], fill=rgba(darken(cliff, 0.18) if not lit else lighten(cliff, 0.18)))
    for x, y in top:
        d.rectangle([x, y, x + 4, y + 10], fill=rgba((96, 132, 60)))
        d.rectangle([x, y, x + 4, y + 3], fill=rgba((150, 180, 80)))
    for y in range(880, H, 40):
        d.line([(0, y), (W, y)], fill=rgba(darken(cliff, 0.1)), width=3)
    rnd2 = random.Random('cs-near')
    for i in range(9):
        x = i * W / 9 + rnd2.uniform(-10, 10)
        y = 840 - round(n3(x) * 3) * 24 + 4
        h = rnd2.uniform(80, 130)
        w = h * 0.34
        for o in (-W, 0, W):
            xx = x + o
            d.rectangle([xx - 5, y - h * 0.2, xx + 5, y], fill=rgba((70, 44, 36)))
            for t in range(5):
                ty = y - h * (0.12 + t * 0.17)
                tw = w * (1 - t * 0.17)
                d.polygon([(xx - tw, ty), (xx + tw, ty), (xx, ty - h * 0.32)], fill=rgba((70, 96, 66)))
                d.polygon([(xx, ty), (xx + tw, ty), (xx + tw * 0.2, ty - h * 0.3)], fill=rgba((150, 150, 80)))
    save(near, 'cs_bg_2.png')


def main():
    os.makedirs(OUT, exist_ok=True)
    cd_tiles()
    tags = cd_heroes()
    cd_items()
    cd_backdrops()
    cs_tiles()
    cs_items()
    cs_backdrops()
    print('tags:', ', '.join('%s %d-%d' % (n, a, b) for n, a, b, _ in tags))


if __name__ == '__main__':
    main()
