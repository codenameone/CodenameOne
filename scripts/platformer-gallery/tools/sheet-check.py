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
"""Checks every character sheet against what the engine's SheetImport reads.

For each P_hero*.json beside its P_hero*.png in common/src/main/resources:

- the JSON is Aseprite's "Array" export, its image is the PNG beside it, and
  the PNG's size is the one the JSON records;
- every frame lies inside the image, is untrimmed and unrotated (SheetImport
  takes frames as they are), all frames are one size, every duration is > 0;
- every tag names a state SheetImport knows, covers frames that exist, and
  idle, jump and run or walk -- the states every game reaches -- are there;
- a frame no tag uses is reported, since it is shipped art nothing plays.

Exit status is 0 when every sheet passes, 1 otherwise.

    python3 tools/sheet-check.py [sheet.json ...]
"""
import glob
import json
import os
import struct
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
RES = os.path.join(HERE, "..", "common", "src", "main", "resources")
# The tag names SheetImport maps to a MovementState (SheetImport.stateFor),
# plus the aim poses Hollowdeep's own animator reads.
KNOWN = {"idle", "walk", "run", "jump", "fall", "crouch", "crawl", "climb", "wall", "dash", "glide",
         "jetpack", "swim", "grip", "push", "hurt", "dead", "aim_up", "aim_diag"}
# Every game reaches these; run may be left to walk, which SheetImport plays for it.
REQUIRED = ("idle", "jump")


def png_size(path):
    with open(path, "rb") as f:
        head = f.read(24)
    if head[:8] != b"\x89PNG\r\n\x1a\n":
        raise ValueError("not a PNG")
    return struct.unpack(">II", head[16:24])


def check(path):
    problems = []
    with open(path) as f:
        sheet = json.load(f)
    frames = sheet.get("frames")
    meta = sheet.get("meta", {})
    if not isinstance(frames, list):
        return ["frames is not a list: export with JSON Data set to Array"]
    png = os.path.join(os.path.dirname(path), meta.get("image", ""))
    if not os.path.isfile(png):
        return ["its image %s is missing" % meta.get("image")]
    w, h = png_size(png)
    size = meta.get("size", {})
    if (size.get("w"), size.get("h")) != (w, h):
        problems.append("meta.size %sx%s but the PNG is %dx%d" % (size.get("w"), size.get("h"), w, h))
    dims = set()
    for i, fr in enumerate(frames):
        r = fr["frame"]
        dims.add((r["w"], r["h"]))
        if r["x"] < 0 or r["y"] < 0 or r["x"] + r["w"] > w or r["y"] + r["h"] > h:
            problems.append("frame %d lies outside the image" % i)
        if fr.get("rotated") or fr.get("trimmed"):
            problems.append("frame %d is rotated or trimmed" % i)
        if fr.get("duration", 0) <= 0:
            problems.append("frame %d has no duration" % i)
    if len(dims) > 1:
        problems.append("frames differ in size: %s" % sorted(dims))
    used = set()
    names = set()
    for t in meta.get("frameTags", []):
        n = t["name"].lower()
        names.add(n)
        if n not in KNOWN:
            problems.append("tag %r is not a state SheetImport knows" % t["name"])
        if not (0 <= t["from"] <= t["to"] < len(frames)):
            problems.append("tag %r covers frames %d-%d of %d" % (t["name"], t["from"], t["to"], len(frames)))
        used.update(range(t["from"], t["to"] + 1))
    for n in REQUIRED:
        if n not in names:
            problems.append("no %r tag" % n)
    if "run" not in names and "walk" not in names:
        problems.append("no 'run' or 'walk' tag")
    idle = sorted(set(range(len(frames))) - used)
    if idle:
        problems.append("frames %s belong to no tag" % idle)
    return problems


def main(argv):
    paths = argv or sorted(glob.glob(os.path.join(RES, "*_hero*.json")))
    failed = 0
    for p in paths:
        problems = check(p)
        name = os.path.basename(p)
        if problems:
            failed += 1
            for msg in problems:
                print("FAIL %s: %s" % (name, msg))
        else:
            with open(p) as f:
                s = json.load(f)
            print("ok   %s: %d frames, tags %s" % (name, len(s["frames"]),
                                                    ", ".join(t["name"] for t in s["meta"]["frameTags"])))
    return 1 if failed else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
