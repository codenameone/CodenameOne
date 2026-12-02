#!/usr/bin/env python3
"""Composes the App Review video of a computer push from what
record-review-video.sh wrote: the simulator recording on the right, and on
the left a terminal panel drawn from the push tool's time-stamped output.
Nothing outside the simulator is ever recorded; the terminal is rendered.

    scripts/cn1-device-runtime/store/compose-review-video.py [dir] [out.mp4]

Needs Pillow and ffmpeg. The computer's name, which the push tool and the
pairing prompt both show, is masked: replaced in the panel, blurred in the
simulator footage.
"""
import os
import re
import subprocess
import sys

from PIL import Image, ImageDraw, ImageFont

HERE = os.path.dirname(os.path.abspath(__file__))
DIR = sys.argv[1] if len(sys.argv) > 1 else HERE
OUT = sys.argv[2] if len(sys.argv) > 2 else os.path.join(DIR, "review-video.mp4")
FPS = 15
W, H = 1600, 1000
PANEL_W = 1100
COMMAND = "scripts/cn1-push.sh scripts/cn1-device-runtime/sample-push"
FONT_PATHS = ["/System/Library/Fonts/Menlo.ttc", "/System/Library/Fonts/Monaco.ttf",
              "/usr/share/fonts/truetype/dejavu/DejaVuSansMono.ttf"]
# The pairing prompt's "Pair with ..." and "Approve connection from ..."
# lines, in simulator pixels (an iPhone 18 Pro at 3x).
BLUR_BANDS = [(1165, 1245), (1285, 1360)]


def font(size):
    for p in FONT_PATHS:
        if os.path.exists(p):
            return ImageFont.truetype(p, size)
    return ImageFont.load_default()


ROOT = os.path.dirname(os.path.dirname(os.path.dirname(HERE)))


def mask(line):
    # The checkout's absolute path names the home directory.
    line = line.replace(ROOT + "/", "").replace(ROOT, ".")
    # user@host as the push tool prints it, and bare host names it may add.
    line = re.sub(r'"[^"@\s]+@[^"\s]+"', '"you@your-computer"', line)
    return re.sub(r'\b(?:\d{1,3}\.){3}\d{1,3}\b', 'x.x.x.x', line)


def main():
    t0 = float(open(os.path.join(DIR, "t0")).read().strip())
    events = []
    for raw in open(os.path.join(DIR, "push.log"), encoding="utf-8", errors="replace"):
        if "\t" not in raw:
            continue
        ts, text = raw.rstrip("\n").split("\t", 1)
        events.append((float(ts) - t0, mask(text)))
    sim = os.path.join(DIR, "simulator.mp4")
    dur = float(subprocess.check_output(["ffprobe", "-v", "error", "-show_entries", "format=duration",
                                         "-of", "csv=p=0", sim]).decode().strip())
    first = events[0][0] if events else 2.0
    # Blur only while a prompt can be up: from the code's appearance until
    # the program shows.
    shown = [ts for ts, text in events if "Pairing code" in text]
    done = [ts for ts, text in events if text.startswith("OK: showed")]
    blur_from = shown[0] - 0.5 if shown else 0
    blur_to = done[0] + 0.5 if done else dur
    type_start = max(0.5, first - 1.6)

    frames = os.path.join(DIR, "panel")
    os.makedirs(frames, exist_ok=True)
    f = font(22)
    title = font(26)
    line_h = 30
    rows = (H - 120) // line_h
    for i in range(int(dur * FPS) + 1):
        t = i / float(FPS)
        img = Image.new("RGB", (PANEL_W, H), (24, 26, 33))
        d = ImageDraw.Draw(img)
        d.rectangle((0, 0, PANEL_W, 56), fill=(44, 47, 58))
        for k, c in enumerate([(255, 95, 86), (255, 189, 46), (39, 201, 63)]):
            d.ellipse((20 + k * 28, 20, 36 + k * 28, 36), fill=c)
        d.text((130, 14), "Terminal, on the developer's computer", font=title, fill=(200, 204, 214))
        typed = COMMAND[:max(0, min(len(COMMAND), int((t - type_start) * 28)))] if t >= type_start else ""
        lines = [("$ " + typed, (120, 220, 140))]
        for ts, text in events:
            if ts <= t:
                colour = (235, 235, 235)
                if text.startswith("OK"):
                    colour = (120, 220, 140)
                elif "Pairing code" in text:
                    colour = (255, 214, 102)
                elif text.startswith("FAILED"):
                    colour = (255, 150, 120)
                lines.append((text, colour))
        lines = lines[-rows:]
        y = 80
        for text, colour in lines:
            d.text((24, y), text[:78], font=f, fill=colour)
            y += line_h
        img.save(os.path.join(frames, "%05d.png" % i))

    blur = "".join(
        "[s{n}]crop=1000:{h}:100:{y},boxblur=14:3[b{n}];".format(n=n, h=b - a, y=a)
        for n, (a, b) in enumerate(BLUR_BANDS))
    split = "[0:v]split={c}[sim]{outs};".format(
        c=len(BLUR_BANDS) + 1, outs="".join("[s%d]" % n for n in range(len(BLUR_BANDS))))
    over = "[sim]"
    chain = ""
    for n, (a, _) in enumerate(BLUR_BANDS):
        chain += "{inp}[b{n}]overlay=100:{y}:enable='between(t,{f:.2f},{u:.2f})'[o{n}];".format(
            inp=over, n=n, y=a, f=blur_from, u=blur_to)
        over = "[o%d]" % n
    graph = (split + blur + chain
             + "{o}scale=-2:{h}[simr];".format(o=over, h=H)
             + "[1:v][simr]hstack=2,pad={w}:{h}:(ow-iw)/2:0:color=0x181a21[out]".format(w=W, h=H))
    subprocess.check_call(["ffmpeg", "-v", "error", "-i", sim, "-framerate", str(FPS), "-i",
                           os.path.join(frames, "%05d.png"), "-filter_complex", graph, "-map", "[out]",
                           "-an", "-r", str(FPS), "-c:v", "libx264", "-crf", "22", "-pix_fmt", "yuv420p",
                           "-movflags", "+faststart", "-shortest", "-y", OUT])
    for name in os.listdir(frames):
        os.remove(os.path.join(frames, name))
    os.rmdir(frames)
    print("video: %s" % OUT)


if __name__ == "__main__":
    main()
