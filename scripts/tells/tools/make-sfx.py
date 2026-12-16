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
"""Synthesizes the table's sounds into common/src/main/resources.

Every sound is made here from noise and decaying partials, with nothing
recorded or downloaded, so the set belongs to this game alone:

  sfx_snap.wav   a card turned face up and snapped onto the felt
  sfx_deal.wav   a card sliding across the cloth from the dealer
  sfx_chip.wav   two clay chips knocking together
  sfx_bell.wav   the bell rung for a pot
  sfx_splat.wav  a thrown tomato landing

Run it again after changing an envelope:  python3 tools/make-sfx.py
Standard library only; the output is deterministic (seeded noise).
"""
import math
import os
import random
import struct
import wave

RATE = 22050
OUT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "common", "src", "main", "resources")


def noise(n, rng):
    return [rng.uniform(-1.0, 1.0) for _ in range(n)]


def lowpass(xs, cutoff):
    """One-pole low-pass at `cutoff` Hz."""
    a = math.exp(-2.0 * math.pi * cutoff / RATE)
    y = 0.0
    out = []
    for x in xs:
        y = (1 - a) * x + a * y
        out.append(y)
    return out


def highpass(xs, cutoff):
    lp = lowpass(xs, cutoff)
    return [x - l for x, l in zip(xs, lp)]


def bandpass(xs, low, high):
    return lowpass(highpass(xs, low), high)


def partials(seconds, parts, rng=None):
    """Sum of decaying sines: parts is [(freq, amp, decay_per_second)]."""
    n = int(seconds * RATE)
    out = [0.0] * n
    for f, amp, decay in parts:
        phase = rng.uniform(0, 2 * math.pi) if rng else 0.0
        w = 2 * math.pi * f / RATE
        for i in range(n):
            out[i] += amp * math.exp(-decay * i / RATE) * math.sin(w * i + phase)
    return out


def envelope(xs, attack, decay):
    n = len(xs)
    out = []
    for i, x in enumerate(xs):
        t = i / RATE
        e = min(1.0, t / attack) if attack > 0 else 1.0
        out.append(x * e * math.exp(-decay * t))
    return out


def mix(*tracks):
    n = max(len(t) for t, _ in tracks)
    out = [0.0] * n
    for t, offset in tracks:
        start = int(offset * RATE)
        for i, x in enumerate(t):
            if start + i < n + start and start + i < len(out):
                out[start + i] += x
            elif start + i >= len(out):
                out.append(x)
    return out


def fade_tail(xs, seconds=0.01):
    k = int(seconds * RATE)
    for i in range(min(k, len(xs))):
        xs[-1 - i] *= i / k
    return xs


def write(name, xs, peak=0.85):
    top = max(abs(x) for x in xs) or 1.0
    xs = fade_tail([x * peak / top for x in xs])
    path = os.path.join(OUT, name)
    with wave.open(path, "wb") as w:
        w.setnchannels(1)
        w.setsampwidth(2)
        w.setframerate(RATE)
        w.writeframes(b"".join(struct.pack("<h", int(max(-1, min(1, x)) * 32767)) for x in xs))
    print("wrote", os.path.relpath(path))


def snap(rng):
    # The card's edge hits the cloth: a bright, very short burst over a dull
    # thump of the table under it.
    click = envelope(highpass(noise(int(0.05 * RATE), rng), 2500), 0.0005, 90)
    body = envelope(bandpass(noise(int(0.09 * RATE), rng), 180, 900), 0.002, 45)
    thump = partials(0.08, [(120, 0.5, 60), (190, 0.25, 80)])
    return mix((click, 0.0), (body, 0.004), (thump, 0.002))


def deal(rng):
    # Cardboard sliding on felt: band-limited noise that swells and fades as
    # the card travels, ending in a soft stop.
    n = int(0.22 * RATE)
    swish = bandpass(noise(n, rng), 900, 5200)
    shaped = []
    for i, x in enumerate(swish):
        t = i / n
        shaped.append(x * math.sin(math.pi * min(1.0, t * 1.15)) ** 1.6)
    stop = envelope(bandpass(noise(int(0.04 * RATE), rng), 300, 1500), 0.001, 80)
    return mix((shaped, 0.0), ([s * 0.6 for s in stop], 0.19))


def chip(rng):
    # Clay composite chips: a hard, slightly inharmonic knock, twice, the
    # second softer, like a chip set down on another.
    def knock(scale):
        ring = partials(0.12, [(3150, 0.55, 55), (4710, 0.35, 70), (6380, 0.25, 90), (2240, 0.2, 45)], rng)
        tick = envelope(highpass(noise(int(0.01 * RATE), rng), 4000), 0.0002, 400)
        return [x * scale for x in mix((ring, 0.0), (tick, 0.0))]
    return mix((knock(1.0), 0.0), (knock(0.55), 0.075))


def bell(rng):
    # A desk bell: a struck shell's inharmonic partials, long decay, a tap on top.
    ring = partials(1.4, [(1480, 0.7, 3.2), (3990, 0.35, 5.5), (5420, 0.2, 8.0), (2960, 0.15, 4.0),
                          (7900, 0.08, 14.0)], rng)
    tap = envelope(highpass(noise(int(0.006 * RATE), rng), 3000), 0.0001, 600)
    return mix((ring, 0.0), (tap, 0.0))


def splat(rng):
    # Something soft and wet: a low thud, a spray of mid noise that dies fast,
    # and a few drips after.
    thud = partials(0.18, [(85, 0.9, 22), (140, 0.4, 30)])
    spray = envelope(bandpass(noise(int(0.3 * RATE), rng), 400, 3000), 0.003, 14)
    tracks = [(thud, 0.0), (spray, 0.0)]
    for k in range(4):
        drip = envelope(bandpass(noise(int(0.03 * RATE), rng), 1200, 4000), 0.001, 120)
        tracks.append(([d * 0.25 for d in drip], 0.14 + k * 0.07 + rng.uniform(0, 0.03)))
    return mix(*tracks)


def main():
    rng = random.Random(0x7E115)
    write("sfx_snap.wav", snap(rng))
    write("sfx_deal.wav", deal(rng), peak=0.6)
    write("sfx_chip.wav", chip(rng), peak=0.7)
    write("sfx_bell.wav", bell(rng), peak=0.6)
    write("sfx_splat.wav", splat(rng))


if __name__ == "__main__":
    main()
