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
"""Finishes the demo recording: a title card, the captions, an end card.

    tools/finish-demo.py <raw.mp4> <captions.txt> <out.mp4>

The simulator's recorder films the app; this adds what a viewer reads. The
captions come from DemoVideoTest, one per line as start and end in
milliseconds and the text, tab separated. They are drawn here with Pillow
as rounded pills in the app's own palette and laid over the film with
ffmpeg, so the type is real type rather than the recorder's overlay. The
output is H.264 at 1080 wide, ready to share.

Needs ffmpeg and Pillow. Run with `python3 -I`.
"""
import os
import subprocess
import sys
import tempfile

from PIL import Image, ImageDraw, ImageFilter, ImageFont

BG = (11, 14, 19)
SURFACE = (20, 25, 34)
LINE = (42, 51, 66)
TEXT = (243, 241, 236)
MUTED = (139, 149, 165)
GOLD = (214, 180, 106)

WIDTH = 1080
INTRO = 3.2
OUTRO = 3.6

# The first face found wins: the system UI face on a Mac, DejaVu elsewhere.
FACES = ['/System/Library/Fonts/SFNS.ttf', '/System/Library/Fonts/HelveticaNeue.ttc',
         '/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf']


def font(size, weight):
    for path in FACES:
        if os.path.exists(path):
            f = ImageFont.truetype(path, size)
            try:
                f.set_variation_by_name(weight)
            except (OSError, ValueError, AttributeError):
                pass
            return f
    return ImageFont.load_default()


def probe(path):
    out = subprocess.run(['ffprobe', '-v', 'error', '-select_streams', 'v:0', '-show_entries',
                          'stream=width,height:format=duration', '-of', 'default=nw=1', path],
                         capture_output=True, text=True, check=True).stdout
    vals = dict(line.split('=', 1) for line in out.split() if '=' in line)
    return int(vals['width']), int(vals['height']), float(vals['duration'])


def spaced(draw, text, f, spacing):
    """The width of `text` with `spacing` pixels between its letters."""
    return sum(draw.textlength(ch, font=f) for ch in text) + spacing * (len(text) - 1)


def draw_spaced(draw, x, y, text, f, spacing, fill):
    for ch in text:
        draw.text((x, y), ch, font=f, fill=fill)
        x += draw.textlength(ch, font=f) + spacing


def card(w, h, path, lines):
    """A full-frame card: the dark room, a soft pool of light, and lines of
    (text, size, weight, color, letter spacing, gap above)."""
    img = Image.new('RGB', (w, h), BG)
    glow = Image.new('L', (w, h), 0)
    ImageDraw.Draw(glow).ellipse((w * 0.05, h * 0.30, w * 0.95, h * 0.62), fill=70)
    glow = glow.filter(ImageFilter.GaussianBlur(w // 6))
    img = Image.composite(Image.new('RGB', (w, h), (28, 52, 40)), img, glow)
    d = ImageDraw.Draw(img)
    total = 0
    sized = []
    for text, size, weight, color, spacing, gap in lines:
        f = font(size, weight)
        box = d.textbbox((0, 0), text, font=f)
        sized.append((text, f, color, spacing, gap, box[3] - box[1], box[1]))
        total += gap + box[3] - box[1]
    y = (h - total) / 2
    for text, f, color, spacing, gap, th, top in sized:
        y += gap
        if text == '-':
            d.line((w / 2 - 60, y + th / 2, w / 2 + 60, y + th / 2), fill=GOLD, width=3)
        else:
            tw = spaced(d, text, f, spacing)
            draw_spaced(d, (w - tw) / 2, y - top, text, f, spacing, color)
        y += th
    img.save(path)


def pill(text, path):
    f = font(46, 'Semibold')
    probe_img = ImageDraw.Draw(Image.new('RGBA', (1, 1)))
    box = probe_img.textbbox((0, 0), text, font=f)
    tw, th = box[2] - box[0], box[3] - box[1]
    padx, pady = 44, 26
    w, h = int(tw + padx * 2), int(th + pady * 2)
    scale = 3
    big = Image.new('RGBA', (w * scale + 40, h * scale + 40), (0, 0, 0, 0))
    shadow = Image.new('RGBA', big.size, (0, 0, 0, 0))
    ImageDraw.Draw(shadow).rounded_rectangle((20, 32, 20 + w * scale, 32 + h * scale), radius=h * scale // 2,
                                             fill=(0, 0, 0, 150))
    big = Image.alpha_composite(big, shadow.filter(ImageFilter.GaussianBlur(18)))
    d = ImageDraw.Draw(big)
    d.rounded_rectangle((20, 20, 20 + w * scale, 20 + h * scale), radius=h * scale // 2,
                        fill=SURFACE + (236,), outline=GOLD + (150,), width=scale * 2)
    img = big.resize((big.width // scale, big.height // scale), Image.LANCZOS)
    ImageDraw.Draw(img).text((7 + padx - box[0], 7 + pady - box[1]), text, font=f, fill=TEXT)
    img.save(path)
    return img.width, img.height


def main():
    if len(sys.argv) != 4:
        raise SystemExit(__doc__)
    raw, captions, out = sys.argv[1:]
    sw, sh, duration = probe(raw)
    # 1080 wide for a phone; a desktop window keeps up to 1920.
    w = WIDTH if sh > sw else min(1920, sw - sw % 2)
    h = int(round(sh * w / sw / 2)) * 2
    rows = []
    with open(captions, encoding='utf-8') as f:
        for line in f:
            parts = line.rstrip('\n').split('\t')
            if len(parts) == 3:
                rows.append((int(parts[0]) / 1000.0, int(parts[1]) / 1000.0, parts[2]))
    with tempfile.TemporaryDirectory() as tmp:
        intro = os.path.join(tmp, 'intro.png')
        outro = os.path.join(tmp, 'outro.png')
        card(w, h, intro, [('TELLS', 150, 'Light', GOLD, 34, 0), ('-', 6, 'Regular', GOLD, 0, 54),
                           ("Texas Hold'em with friends", 50, 'Regular', TEXT, 0, 60),
                           ('Keep a straight face.', 40, 'Regular', MUTED, 0, 26)])
        card(w, h, outro, [('TELLS', 120, 'Light', GOLD, 28, 0), ('-', 6, 'Regular', GOLD, 0, 46),
                           ('A Codename One sample', 44, 'Regular', TEXT, 0, 50),
                           ('One Java codebase: phone, tablet and the server', 32, 'Regular', MUTED, 0, 22)])
        cmd = ['ffmpeg', '-v', 'error', '-y', '-i', raw,
               '-loop', '1', '-framerate', '30', '-t', str(INTRO), '-i', intro,
               '-loop', '1', '-framerate', '30', '-t', str(OUTRO), '-i', outro]
        filters = ['[0:v]scale=%d:%d:flags=lanczos,setsar=1,fps=30,format=yuv420p,fade=t=in:st=0:d=0.5[base0]' % (w, h)]
        last = 'base0'
        for i, (start, end, text) in enumerate(rows):
            png = os.path.join(tmp, 'c%d.png' % i)
            pill(text, png)
            cmd += ['-loop', '1', '-framerate', '30', '-t', '%.3f' % duration, '-i', png]
            k = 3 + i
            end = min(end, duration - 0.1)
            filters.append('[%d:v]format=rgba,fade=t=in:st=%.3f:d=0.3:alpha=1,fade=t=out:st=%.3f:d=0.3:alpha=1[c%d]'
                           % (k, start, max(start + 0.3, end - 0.3), i))
            filters.append("[%s][c%d]overlay=x=(W-w)/2:y=H*0.106:enable='between(t,%.3f,%.3f)'[base%d]"
                           % (last, i, start, end, i + 1))
            last = 'base%d' % (i + 1)
        filters.append('[1:v]format=yuv420p,setsar=1,fade=t=in:st=0:d=0.6,fade=t=out:st=%.2f:d=0.5[in]' % (INTRO - 0.5))
        filters.append('[2:v]format=yuv420p,setsar=1,fade=t=in:st=0:d=0.5,fade=t=out:st=%.2f:d=0.7[out]' % (OUTRO - 0.7))
        filters.append('[%s]fade=t=out:st=%.3f:d=0.4[main]' % (last, duration - 0.4))
        filters.append('anullsrc=r=48000:cl=stereo,atrim=0:%.2f[ain]' % INTRO)
        filters.append('anullsrc=r=48000:cl=stereo,atrim=0:%.2f[aout]' % OUTRO)
        filters.append('[0:a]aresample=48000,aformat=channel_layouts=stereo,afade=t=out:st=%.3f:d=0.4[amain]'
                       % (duration - 0.4))
        filters.append('[in][ain][main][amain][out][aout]concat=n=3:v=1:a=1[v][a]')
        cmd += ['-filter_complex', ';'.join(filters), '-map', '[v]', '-map', '[a]',
                '-c:v', 'libx264', '-preset', 'slow', '-crf', '18', '-pix_fmt', 'yuv420p',
                '-c:a', 'aac', '-b:a', '160k', '-movflags', '+faststart', out]
        subprocess.run(cmd, check=True)


if __name__ == '__main__':
    main()
