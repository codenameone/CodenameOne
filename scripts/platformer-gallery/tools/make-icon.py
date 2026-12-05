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
"""Draws the gallery's icon: the four games' heroes, one per quarter.

Reads the first idle frame of each game's hero sheet, so run it after the
art scripts (make-art.py does).

    python3 tools/make-icon.py
"""
import json
import os

from PIL import Image, ImageDraw

HERE = os.path.dirname(os.path.abspath(__file__))
RES = os.path.join(HERE, '..', 'common', 'src', 'main', 'resources')
SIZE = 1024
# (sheet prefix, top colour, bottom colour), clockwise from the top left
QUARTERS = [('ss', (255, 196, 120), (238, 110, 90)),
            ('hd', (70, 84, 140), (28, 30, 60)),
            ('cs', (150, 196, 120), (70, 130, 90)),
            ('cd', (120, 190, 240), (70, 110, 200))]


def frame(prefix):
    with open(os.path.join(RES, prefix + '_hero.json')) as f:
        frames = json.load(f)['frames']
    first = next((fr for fr in frames if fr['filename'].startswith('idle')), frames[0])['frame']
    sheet = Image.open(os.path.join(RES, prefix + '_hero.png')).convert('RGBA')
    return sheet.crop((first['x'], first['y'], first['x'] + first['w'], first['y'] + first['h']))


def main():
    icon = Image.new('RGBA', (SIZE, SIZE))
    half = SIZE // 2
    for i, (prefix, top, bottom) in enumerate(QUARTERS):
        ox, oy = (i % 2) * half, (i // 2) * half
        tile = Image.new('RGBA', (half, half))
        d = ImageDraw.Draw(tile)
        for y in range(half):
            t = y / float(half - 1)
            d.line([(0, y), (half, y)], fill=tuple(int(a + (b - a) * t) for a, b in zip(top, bottom)) + (255,))
        hero = frame(prefix)
        hero = hero.resize((int(half * 0.92), int(half * 0.92)), Image.NEAREST if hero.width <= 64 else Image.LANCZOS)
        tile.alpha_composite(hero, ((half - hero.width) // 2, half - hero.height))
        icon.alpha_composite(tile, (ox, oy))
    d = ImageDraw.Draw(icon)
    d.line([(half, 0), (half, SIZE)], fill=(255, 255, 255, 255), width=12)
    d.line([(0, half), (SIZE, half)], fill=(255, 255, 255, 255), width=12)
    mask = Image.new('L', (SIZE, SIZE), 0)
    ImageDraw.Draw(mask).rounded_rectangle([0, 0, SIZE - 1, SIZE - 1], radius=220, fill=255)
    icon.putalpha(mask)
    icon.resize((512, 512), Image.LANCZOS).save(os.path.join(HERE, '..', 'common', 'icon.png'))


if __name__ == '__main__':
    main()
