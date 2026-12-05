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
"""Writes the hand-built levels of the gallery's games as level JSON
(common/src/main/resources/<prefix>_level.json), the format the engine's
LevelData reads. Skyline Sprint has none: it builds its city from a seed.

Each level is drawn as rows of tile characters (see the engine's Tile class:
'.' empty, '#' solid, '=' one-way, 'H' ladder, '^' hazard, '~' water, '/' and
'\\' slopes), then entities are placed by tile. Edit a map, re-run, and
re-record the demo with the DemoRecorder test.

    tools/make-levels.py
"""
import json
import os

OUT = os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', 'common', 'src', 'main', 'resources')


class Map:
    def __init__(self, cols, rows):
        self.g = [['.'] * cols for _ in range(rows)]
        self.cols, self.rows = cols, rows

    def fill(self, c0, r0, c1, r1, ch='#'):
        for r in range(r0, r1 + 1):
            for c in range(c0, c1 + 1):
                self.g[r][c] = ch

    def stamp(self, c0, r0, rows):
        for dr, line in enumerate(rows):
            for dc, ch in enumerate(line):
                if ch != ' ':
                    self.g[r0 + dr][c0 + dc] = ch

    def tiles(self):
        return [''.join(r) for r in self.g]


def write(name, level):
    with open(os.path.join(OUT, name), 'w') as f:
        json.dump(level, f, indent=1)
        f.write('\n')
    print(name, len(level['tiles'][0]), 'x', len(level['tiles']))


def crate_duo():
    m = Map(46, 14)
    m.fill(0, 0, 0, 13)
    m.fill(45, 0, 45, 13)
    m.fill(0, 12, 45, 13)
    m.fill(40, 9, 45, 11)            # the step only a crate lets you climb
    ents = [
        {"type": "crate", "at": [6, 11]},
        {"type": "plate", "at": [10, 11], "channel": 1},
        {"type": "gate", "at": [14, 6], "channel": 1, "h": 6},
        {"type": "plate", "at": [18, 11], "channel": 2},
        {"type": "gate", "at": [27, 6], "channel": 2, "h": 6},
        {"type": "plate", "at": [31, 11], "channel": 2},
        {"type": "crate", "at": [35, 11]},
    ]
    for c, r in [(4, 9), (12, 9), (20, 10), (22, 10), (24, 9), (29, 9), (37, 9), (42, 7)]:
        ents.append({"type": "coin", "at": [c, r]})
    write('cd_level.json', {
        "name": "Crate Duo", "tileSize": 16, "players": 2, "tiles": m.tiles(),
        "spawn": [2, 11], "goal": [42, 5, 2, 3],
        "abilities": ["move", "jump"], "entities": ents})


RW, RH = 26, 15   # a Hollowdeep room, in tiles


def hollowdeep():
    m = Map(RW * 4, RH * 3)
    rooms = {}

    def room(rc, rr, left=False, right=False, up=False, down=False):
        x, y = rc * RW, rr * RH
        rooms[(rc, rr)] = [x, y, RW, RH]
        m.fill(x, y, x + RW - 1, y)                       # ceiling
        m.fill(x, y + RH - 2, x + RW - 1, y + RH - 1)     # floor, two thick
        m.fill(x, y, x, y + RH - 1)                       # walls
        m.fill(x + RW - 1, y, x + RW - 1, y + RH - 1)
        if left:
            m.fill(x, y + 10, x, y + 12, '.')
        if right:
            m.fill(x + RW - 1, y + 10, x + RW - 1, y + 12, '.')
        if up:
            m.fill(x + 11, y, x + 14, y, '.')
        if down:
            m.fill(x + 11, y + RH - 2, x + 14, y + RH - 1, '.')
        return x, y

    ents = []

    def put(t, c, r, **kw):
        e = {"type": t, "at": [c, r]}
        e.update(kw)
        ents.append(e)

    # (0,0) the sanctum: the portal out, above the start, the last room you reach.
    x, y = room(0, 0, down=True)
    m.fill(x + 11, y + RH - 2, x + 14, y + RH - 2, '=')
    m.stamp(x + 3, y + 6, ['=====', '', '', '', ''])
    m.stamp(x + 18, y + 6, ['=====', '', '', '', ''])
    m.fill(x + 1, y + 1, x + 2, y + 4)
    m.fill(x + RW - 3, y + 1, x + RW - 2, y + 4)
    put("gem", x + 5, y + 5)
    put("gem", x + 20, y + 5)
    goal = [x + 12, y + 9, 2, 4]

    # (0,1) the start. The shaft up is in plain sight and out of reach:
    # its ledges are four tiles apart, a double jump each.
    x, y = room(0, 1, right=True, up=True)
    for r in (9, 5, 1):
        m.fill(x + 10, y + r, x + 15, y + r, '=')
    m.fill(x + 1, y + 10, x + 3, y + 12)
    m.stamp(x + 18, y + 11, ['/#', '##'])
    spawn = [x + 5, y + 12]
    put("checkpoint", x + 6, y + 12)
    put("coin", x + 12, y + 8)
    put("coin", x + 13, y + 4)

    # (1,1) the armoury: the gun, behind two crawlers.
    x, y = room(1, 1, left=True, right=True)
    m.stamp(x + 4, y + 9, ['====', '', '', ''])
    m.fill(x + 10, y + 7, x + 15, y + 7, '#')          # the shrine's roof
    m.fill(x + 18, y + 9, x + 21, y + 9, '=')
    put("relic", x + 12, y + 12, name="weapon")
    put("enemy", x + 6, y + 12, kind="crawler", brain="patrol", hp=2)
    put("enemy", x + 19, y + 12, kind="crawler", brain="patrol", hp=2)
    put("coin", x + 5, y + 8)
    put("coin", x + 19, y + 8)

    # (2,1) the chasm: a spike pit too wide to jump -- until you can dash --
    # and a drop down to the flooded vault.
    x, y = room(2, 1, left=True, right=True, down=True)
    m.fill(x + 16, y + RH - 2, x + 22, y + RH - 2, '^')
    m.fill(x + 11, y + RH - 2, x + 14, y + RH - 1, 'H')
    m.fill(x + 11, y + 6, x + 14, y + 6, '=')
    put("enemy", x + 6, y + 6, kind="wisp", brain="flyer", hp=1, stompable=False)
    put("checkpoint", x + 4, y + 12)
    put("coin", x + 12, y + 5)

    # (2,2) the flooded vault: a sentry guards the gate to the dash relic;
    # shoot it to open the gate. The ladder leads back up.
    x, y = room(2, 2, up=True)
    m.fill(x + 11, y, x + 14, y + 4, 'H')
    m.fill(x + 1, y + 9, x + 24, y + 12, '~')
    m.fill(x + 1, y + 9, x + 24, y + 9, '~')
    m.fill(x + 9, y + 5, x + 16, y + 5, '#')
    m.fill(x + 1, y + 8, x + 5, y + 8, '#')
    m.fill(x + 20, y + 8, x + 24, y + 8, '#')
    put("gate", x + 19, y + 5, channel=1, h=8)
    put("enemy", x + 16, y + 4, kind="sentry", brain="turret", hp=3, opens=1, stompable=False)
    put("relic", x + 22, y + 7, name="dash")
    put("coin", x + 3, y + 7)

    # (3,1) the far hall, past the chasm: the boots of the double jump,
    # guarded by a brute.
    x, y = room(3, 1, left=True)
    m.fill(x + 6, y + 11, x + 9, y + 11, '=')
    m.fill(x + 11, y + 9, x + 14, y + 9, '=')
    m.fill(x + 16, y + 7, x + 17, y + 7, '=')
    m.fill(x + 19, y + 5, x + 23, y + 5, '#')
    put("relic", x + 21, y + 4, name="doublejump")
    put("enemy", x + 14, y + 11, kind="brute", brain="patrol", hp=4, damage=1)
    put("checkpoint", x + 3, y + 12)
    put("coin", x + 12, y + 8)

    # The rooms nobody visits are rock.
    for rc, rr in [(1, 0), (2, 0), (3, 0), (0, 2), (1, 2), (3, 2)]:
        m.fill(rc * RW, rr * RH, rc * RW + RW - 1, rr * RH + RH - 1)

    write('hd_level.json', {
        "name": "Hollowdeep", "tileSize": 16, "health": 5, "tiles": m.tiles(),
        "spawn": spawn, "goal": goal, "rooms": [rooms[k] for k in sorted(rooms)],
        "abilities": ["move", "ladder", "swim", "jump", "crouch"],
        "entities": ents})


def cliffside():
    m = Map(84, 16)
    m.fill(0, 0, 0, 15)
    m.fill(83, 0, 83, 15)
    m.fill(0, 13, 18, 15)                     # the meadow
    m.stamp(12, 11, ['/#', '##'])
    m.fill(14, 11, 18, 12)
    m.fill(22, 13, 30, 15)                    # over the first gap, onto a shelf
    m.fill(26, 11, 30, 12)
    m.fill(19, 15, 21, 15, '^')
    m.fill(31, 14, 36, 14, '^')               # brambles in the ravine
    m.fill(31, 15, 39, 15)
    m.fill(40, 8, 47, 15)                     # the cliff, climbed by spring
    m.fill(52, 8, 54, 8, '=')
    m.fill(58, 8, 60, 8, '=')
    m.fill(48, 14, 63, 15, '^')
    m.fill(64, 11, 82, 15)                    # the far ridge
    m.fill(70, 4, 70, 7)                     # the wall the door is in
    ents = [
        {"type": "spring", "at": [38, 14], "power": 8.2},
        {"type": "crumble", "at": [49, 8]},
        {"type": "crumble", "at": [50, 8]},
        {"type": "crumble", "at": [55, 8]},
        {"type": "crumble", "at": [56, 8]},
        {"type": "crumble", "at": [61, 8]},
        {"type": "crumble", "at": [62, 8]},
        {"type": "checkpoint", "at": [43, 7]},
        {"type": "key", "at": [28, 10]},
        {"type": "door", "at": [70, 8], "h": 3},
        {"type": "enemy", "at": [8, 12], "kind": "minion", "brain": "patrol", "hp": 1},
        {"type": "enemy", "at": [24, 12], "kind": "minion", "brain": "walker", "hp": 1},
        {"type": "enemy", "at": [67, 10], "kind": "warrior", "brain": "patrol", "hp": 2},
        {"type": "heart", "at": [45, 7]},
    ]
    for c, r in [(5, 11), (6, 11), (7, 11), (20, 10), (24, 11), (33, 10), (34, 9), (35, 10),
                 (53, 7), (59, 7), (66, 9), (75, 9), (76, 9)]:
        ents.append({"type": "coin", "at": [c, r]})
    write('cs_level.json', {
        "name": "Cliffside", "tileSize": 16, "health": 3, "tiles": m.tiles(),
        "spawn": [3, 12], "goal": [79, 7, 2, 4],
        "abilities": ["move", "jump", "crouch"], "entities": ents})


if __name__ == '__main__':
    crate_duo()
    hollowdeep()
    cliffside()
