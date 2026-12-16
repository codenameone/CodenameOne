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
"""Draws the app icon, common/icon.png: a clay poker chip with an eye at its
centre -- the tell the game is named for -- on dark felt.

Drawn at four times the size and reduced, so every edge is smooth.
Run it again after changing a colour:  python3 tools/make-icon.py
"""
import math
import os

from PIL import Image, ImageDraw, ImageFilter

SIZE = 512
K = 4
S = SIZE * K
OUT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "common", "icon.png")

FELT_IN = (22, 92, 64)
FELT_OUT = (6, 28, 22)
CHIP = (150, 22, 34)
CHIP_DARK = (104, 12, 22)
INSERT = (238, 230, 214)
GOLD = (212, 175, 92)
GOLD_DARK = (150, 116, 52)
IVORY = (246, 240, 226)
INK = (16, 18, 22)


def radial(size, inner, outer, cx, cy, radius):
    img = Image.new("RGB", (size, size))
    px = img.load()
    for y in range(size):
        for x in range(size):
            d = min(1.0, math.hypot(x - cx, y - cy) / radius)
            t = d * d * (3 - 2 * d)
            px[x, y] = tuple(int(inner[i] + (outer[i] - inner[i]) * t) for i in range(3))
    return img


def main():
    # The field: a pool of light on felt, computed small and enlarged (it is
    # a smooth gradient, so nothing is lost).
    small = radial(256, FELT_IN, FELT_OUT, 128, 104, 210)
    img = small.resize((S, S), Image.BICUBIC).convert("RGBA")
    c = S / 2
    r = S * 0.39

    # A soft shadow under the chip.
    shadow = Image.new("RGBA", (S, S), (0, 0, 0, 0))
    ImageDraw.Draw(shadow).ellipse((c - r, c - r + S * 0.025, c + r, c + r + S * 0.045), fill=(0, 0, 0, 150))
    img = Image.alpha_composite(img, shadow.filter(ImageFilter.GaussianBlur(S * 0.025)))

    d = ImageDraw.Draw(img)
    # The chip's body and its edge inserts: six ivory blocks on red.
    d.ellipse((c - r, c - r, c + r, c + r), fill=CHIP)
    for k in range(6):
        a0 = math.degrees(k * math.pi / 3) - 12
        d.pieslice((c - r, c - r, c + r, c + r), a0, a0 + 24, fill=INSERT)
    # The inlay ring, where the edge meets the face.
    ri = r * 0.80
    d.ellipse((c - ri, c - ri, c + ri, c + ri), fill=CHIP_DARK)
    rg = r * 0.74
    d.ellipse((c - rg, c - rg, c + rg, c + rg), fill=GOLD)
    rg2 = r * 0.70
    d.ellipse((c - rg2, c - rg2, c + rg2, c + rg2), fill=GOLD_DARK)
    rf = r * 0.68
    d.ellipse((c - rf, c - rf, c + rf, c + rf), fill=IVORY)

    # The eye: an almond of two arcs, a gold iris, a black pupil, a glint.
    w = rf * 0.78
    h = rf * 0.46
    pts_top, pts_bot = [], []
    for i in range(65):
        t = -1 + 2 * i / 64
        y = h * (1 - t * t) ** 0.9
        pts_top.append((c + t * w, c - y))
        pts_bot.append((c + t * w, c + y))
    almond = pts_top + pts_bot[::-1]
    d.polygon(almond, fill=INK)
    inner = [(c + (x - c) * 0.84, c + (y - c) * 0.70) for x, y in almond]
    d.polygon(inner, fill=(250, 248, 242))
    ir = h * 0.74
    # The iris: dark at its rim, warm gold toward the pupil, with fine spokes.
    for k in range(40):
        t = k / 39.0
        rr = ir * (1 - t * 0.55)
        col = tuple(int(a + (b - a) * t) for a, b in zip((96, 66, 24), (226, 186, 98)))
        d.ellipse((c - rr, c - rr, c + rr, c + rr), fill=col)
    for k in range(72):
        a = k * math.pi / 36
        d.line((c + math.cos(a) * ir * 0.5, c + math.sin(a) * ir * 0.5,
                c + math.cos(a) * ir * 0.93, c + math.sin(a) * ir * 0.93), fill=(120, 84, 30), width=max(1, K))
    pr = ir * 0.42
    d.ellipse((c - pr, c - pr, c + pr, c + pr), fill=INK)
    gr = ir * 0.16
    gx, gy = c - ir * 0.32, c - ir * 0.34
    d.ellipse((gx - gr, gy - gr, gx + gr, gy + gr), fill=(255, 255, 255))
    # Clip the iris to the eye's opening: repaint the lids over it.
    mask = Image.new("L", (S, S), 0)
    ImageDraw.Draw(mask).polygon(inner, fill=255)
    lids = Image.new("RGBA", (S, S), (0, 0, 0, 0))
    ld = ImageDraw.Draw(lids)
    ld.ellipse((c - rf, c - rf, c + rf, c + rf), fill=IVORY)
    ld.polygon(almond, fill=INK)
    lids.putalpha(Image.eval(mask, lambda v: 255 - v).point(lambda v: v) )
    lid_alpha = Image.new("L", (S, S), 0)
    ImageDraw.Draw(lid_alpha).ellipse((c - rf, c - rf, c + rf, c + rf), fill=255)
    lid_alpha = Image.composite(Image.new("L", (S, S), 0), lid_alpha, mask)
    lids.putalpha(lid_alpha)
    img = Image.alpha_composite(img, lids)
    # The upper lid casts a little shade into the eye.
    shade = Image.new("RGBA", (S, S), (0, 0, 0, 0))
    ImageDraw.Draw(shade).ellipse((c - w, c - h * 1.9, c + w, c - h * 0.25), fill=(0, 0, 0, 70))
    shade = shade.filter(ImageFilter.GaussianBlur(S * 0.012))
    shade.putalpha(Image.composite(shade.getchannel("A"), Image.new("L", (S, S), 0), mask))
    img = Image.alpha_composite(img, shade)

    # A gloss across the top of the chip.
    gloss = Image.new("RGBA", (S, S), (0, 0, 0, 0))
    ImageDraw.Draw(gloss).ellipse((c - r * 0.9, c - r * 1.02, c + r * 0.9, c + r * 0.15), fill=(255, 255, 255, 26))
    chip_mask = Image.new("L", (S, S), 0)
    ImageDraw.Draw(chip_mask).ellipse((c - r, c - r, c + r, c + r), fill=255)
    gloss.putalpha(Image.composite(gloss.getchannel("A"), Image.new("L", (S, S), 0), chip_mask))
    img = Image.alpha_composite(img, gloss.filter(ImageFilter.GaussianBlur(S * 0.01)))

    img.convert("RGB").resize((SIZE, SIZE), Image.LANCZOS).save(OUT, optimize=True)
    print("wrote", os.path.relpath(OUT))


if __name__ == "__main__":
    main()
