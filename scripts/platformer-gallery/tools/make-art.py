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
"""Draws every game's art, then checks it: the one command to remake the gallery's assets.

Runs the two art scripts (Hollowdeep and Skyline Sprint; Crate Duo and
Cliffside), writes the levels and the Tiled sample map, and finishes with
sheet-check.py over every character sheet. The glTF models are fetched
separately by pack-models.py, which needs the network.

    python3 tools/make-art.py
"""
import os
import subprocess
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
STEPS = ["art_hollowdeep_skyline.py", "art_duo_cliffside.py", "make-levels.py", "make-tiled-sample.py", "make-icon.py",
         "sheet-check.py"]

for step in STEPS:
    print("== " + step, flush=True)
    rc = subprocess.call([sys.executable, os.path.join(HERE, step)])
    if rc != 0:
        sys.exit("%s failed with status %d" % (step, rc))
