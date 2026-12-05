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
"""Writes ws_map.tmj, the Tiled map the gallery's Workshop imports.

It is the file Tiled itself saves for a map made by hand: JSON, CSV layer
data, an embedded tileset whose tiles carry a `collision` property, an
object layer with the spawn, the goal, coins and an enemy, and the level's
header as map properties. The Workshop reads it with the engine's
TiledImport, so opening it in Tiled (www.mapeditor.org), changing it and
saving it over this file changes the level.

Run from the gallery's root: python3 tools/make-tiled-sample.py
"""
import json
import os

W, H, T = 36, 12, 16
SOLID, ONEWAY, LADDER, HAZARD = 1, 2, 3, 4   # gids: firstgid 1 + tile id

rows = ["." * W for _ in range(H)]


def put(col, row, ch, n=1):
    r = rows[row]
    rows[row] = r[:col] + ch * n + r[col + n:]


for r in (10, 11):
    put(0, r, "#", W)
put(0, 0, "#", 1)
for r in range(H):
    put(0, r, "#")
    put(W - 1, r, "#")
put(11, 10, "^", 3)          # a spike pit in the floor
put(15, 7, "=", 5)           # a one-way ledge over it
put(22, 4, "#", 13)          # the upper shelf
put(22, 5, "#", 13)
for r in range(4, 10):
    put(21, r, "H")          # the ladder up to it

gid = {".": 0, "#": SOLID, "=": ONEWAY, "H": LADDER, "^": HAZARD}
data = [gid[ch] for row in rows for ch in row]
decor = [0] * (W * H)        # an art-only layer, listed for a game's own renderer


def obj(i, cls, col, row, w=1, h=1, props=None):
    o = {"id": i, "name": "", "class": cls, "x": col * T, "y": row * T, "width": w * T, "height": h * T,
         "rotation": 0, "visible": True}
    if props:
        o["properties"] = [{"name": k, "type": "int" if isinstance(v, int) else "string", "value": v}
                           for k, v in props.items()]
    return o


objects = [obj(1, "spawn", 2, 9), obj(2, "goal", 32, 2, 2, 2)]
for i, c in enumerate((5, 7, 16, 18, 26, 29)):
    objects.append(obj(3 + i, "coin", c, 6 if c < 20 else 3))
objects.append(obj(10, "enemy", 27, 3, props={"brain": "patrol", "kind": "crawler"}))

tileset = {
    "firstgid": 1, "name": "ruins", "tilewidth": T, "tileheight": T, "tilecount": 4, "columns": 4,
    "image": "hd_tiles.png", "imagewidth": 512, "imageheight": 256, "margin": 0, "spacing": 0,
    "tiles": [{"id": i, "properties": [{"name": "collision", "type": "string", "value": k}]}
              for i, k in enumerate(("solid", "oneway", "ladder", "hazard"))],
}
tmj = {
    "type": "map", "version": "1.10", "tiledversion": "1.10.2", "orientation": "orthogonal",
    "renderorder": "right-down", "infinite": False, "width": W, "height": H, "tilewidth": T, "tileheight": T,
    "nextlayerid": 4, "nextobjectid": 11,
    "properties": [{"name": "name", "type": "string", "value": "Tiled ruins"},
                   {"name": "abilities", "type": "string", "value": "move,jump,ladder"},
                   {"name": "lives", "type": "int", "value": 9}],
    "tilesets": [tileset],
    "layers": [
        {"id": 1, "name": "collision", "type": "tilelayer", "width": W, "height": H, "x": 0, "y": 0,
         "opacity": 1, "visible": True, "data": data},
        {"id": 2, "name": "decor", "type": "tilelayer", "width": W, "height": H, "x": 0, "y": 0,
         "opacity": 1, "visible": True, "data": decor},
        {"id": 3, "name": "things", "type": "objectgroup", "draworder": "topdown", "x": 0, "y": 0,
         "opacity": 1, "visible": True, "objects": objects},
    ],
}
out = os.path.join(os.path.dirname(__file__), "..", "common", "src", "main", "resources", "ws_map.tmj")
with open(out, "w") as f:
    json.dump(tmj, f, indent=1)
print("wrote", os.path.relpath(out))
