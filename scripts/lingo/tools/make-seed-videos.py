#!/usr/bin/env python3
# Copyright (c) 2026, Codename One and/or its affiliates. MIT-0, see LICENSE.
"""Renders the two recorded lessons the demo server seeds, as slide decks.

Each slide is drawn with Pillow and held for a few seconds; ffmpeg encodes the
deck as a small H.264 MP4 that every port's media player can play. Run it
again after editing a slide; the outputs are committed under
backend/src/main/resources/seed.

    python3 tools/make-seed-videos.py
"""
import os
import shutil
import subprocess
import sys
import tempfile

from PIL import Image, ImageDraw, ImageFont

W, H = 960, 540
HERE = os.path.dirname(os.path.abspath(__file__))
OUT = os.path.join(HERE, "..", "backend", "src", "main", "resources", "seed")
FONTS = ["/System/Library/Fonts/Supplemental/Arial Bold.ttf",
         "/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf"]
REGULAR = ["/System/Library/Fonts/Supplemental/Arial.ttf",
           "/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf"]

DECKS = {
    "the-spanish-r.mp4": ("#e5484d", [
        ("Sounds of Spanish", "Rolling your R", "Lesson 1 of 3"),
        ("Tap R", "pero  (but)", "One quick flick of the tongue, like the tt in 'butter'"),
        ("Trilled R", "perro  (dog)", "Several taps in a row. Relax the tongue and blow"),
        ("Where each one goes", "rojo  |  carro", "R at the start of a word, or RR: always trilled"),
        ("Practice", "Tres tristes tigres", "Three sad tigers. Say it slowly, then faster"),
        ("Your turn", "Open the next lesson", "Lingo listens and scores every R"),
    ]),
    "madrid-cafe.mp4": ("#f59e0b", [
        ("Cafe culture in Madrid", "Ordering like a local", "A recorded lesson"),
        ("Morning", "Un cafe con leche", "Coffee with milk: the classic breakfast order"),
        ("Short and strong", "Un cortado", "Espresso with a drop of milk, after lunch"),
        ("Something to eat", "Una tostada con tomate", "Toast rubbed with tomato and olive oil"),
        ("Paying", "La cuenta, por favor", "Nobody brings the bill until you ask"),
        ("Your turn", "Order your breakfast", "Practise it in the next lesson"),
    ]),
}


def font(paths, size):
    for path in paths:
        if os.path.exists(path):
            return ImageFont.truetype(path, size)
    return ImageFont.load_default()


def centred(draw, text, y, fnt, fill):
    box = draw.textbbox((0, 0), text, font=fnt)
    draw.text(((W - (box[2] - box[0])) / 2, y), text, font=fnt, fill=fill)


def slide(accent, kicker, title, body, index, count):
    img = Image.new("RGB", (W, H), "#12161c")
    d = ImageDraw.Draw(img)
    d.rectangle([0, 0, W, 10], fill=accent)
    d.rounded_rectangle([60, 70, W - 60, H - 70], radius=36, fill="#1c222b")
    centred(d, kicker.upper(), 130, font(FONTS, 26), accent)
    centred(d, title, 200, font(FONTS, 64), "#f2f4f7")
    centred(d, body, 320, font(REGULAR, 28), "#98a2b3")
    # Progress dots along the bottom.
    for i in range(count):
        x = W / 2 - (count - 1) * 14 + i * 28
        d.ellipse([x - 6, H - 120, x + 6, H - 108], fill=accent if i <= index else "#3b4452")
    centred(d, "LINGO", H - 60, font(FONTS, 20), "#8b8cff")
    return img


def main():
    if shutil.which("ffmpeg") is None:
        sys.exit("ffmpeg is needed on the PATH")
    os.makedirs(OUT, exist_ok=True)
    for name, (accent, slides) in DECKS.items():
        work = tempfile.mkdtemp(prefix="lingo-seed-")
        try:
            listing = []
            for i, (kicker, title, body) in enumerate(slides):
                path = os.path.join(work, "s%02d.png" % i)
                slide(accent, kicker, title, body, i, len(slides)).save(path)
                listing.append("file '%s'\nduration 4\n" % path)
            # The concat demuxer needs the last file named again to hold it.
            listing.append("file '%s'\n" % os.path.join(work, "s%02d.png" % (len(slides) - 1)))
            concat = os.path.join(work, "deck.txt")
            with open(concat, "w") as f:
                f.write("".join(listing))
            subprocess.check_call([
                "ffmpeg", "-y", "-loglevel", "error", "-f", "concat", "-safe", "0",
                "-i", concat, "-vf", "fps=12,format=yuv420p", "-c:v", "libx264",
                "-profile:v", "baseline", "-level", "3.0", "-crf", "30",
                "-movflags", "+faststart", os.path.join(OUT, name)])
            print(name, os.path.getsize(os.path.join(OUT, name)), "bytes")
        finally:
            shutil.rmtree(work)


if __name__ == "__main__":
    main()
