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
"""Turns a level sketch into level JSON.

    tools/sketch.py levels/src/1-1.sketch > levels/1-1.json
    tools/sketch.py --all            # every levels/src/*.sketch

A sketch is the level's tile rows with its things drawn in, which is the
quickest way for a person or a language model to lay a level out. The first
block is a JSON header (name, theme, abilities, tuning, platforms...); the
rows follow a line holding only `---`. Tile characters are the engine's own
(see com.codename1.gaming.platformer.Tile); these letters place things and
leave an empty cell behind:

    S spawn     X goal       C checkpoint  o coin     * gem      h heart
    1 life      k key        D door (2 tall, needs a key)        s spring
    % crumble   L lever      P plate        | gate (channel 1, 3 tall)
    e slime (patrol)          w beetle (walks off edges)          B brute (chase)
    T turret    F frog (hopper)            V bat (flyer)          Z boss
    J jetpack powerup         G glide powerup

Things stand on the cell below them: an `e` drawn just above the floor walks
on it.
"""
import json
import os
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.join(HERE, '..', 'levels')

ENEMIES = {
    'e': {'kind': 'slime', 'brain': 'patrol', 'speed': 0.6},
    'w': {'kind': 'beetle', 'brain': 'walker', 'speed': 0.8},
    'B': {'kind': 'brute', 'brain': 'chase', 'speed': 1.1, 'range': 7, 'hp': 2},
    'T': {'kind': 'turret', 'brain': 'turret', 'interval': 90, 'range': 12},
    'F': {'kind': 'frog', 'brain': 'hopper', 'interval': 80},
    'V': {'kind': 'bat', 'brain': 'flyer', 'speed': 0.9, 'range': 6},
    'Z': {'kind': 'golem', 'brain': 'boss', 'hp': 8, 'opens': 1, 'w': 2, 'h': 2, 'speed': 1.0, 'range': 14},
}
SIMPLE = {'o': 'coin', '*': 'gem', 'h': 'heart', '1': 'life', 's': 'spring',
          'C': 'checkpoint'}


def compile_sketch(text):
    head, _, body = text.partition('\n---\n')
    level = json.loads(head)
    rows = [r.rstrip('\n') for r in body.split('\n')]
    while rows and not rows[-1].strip():
        rows.pop()
    width = max(len(r) for r in rows)
    rows = [r.ljust(width, '.') for r in rows]
    tiles = []
    entities = list(level.pop('entities', []))
    for r, line in enumerate(rows):
        out = []
        for c, ch in enumerate(line):
            at = [c, r]
            if ch == 'S':
                level['spawn'] = at
            elif ch == 'X':
                level['goal'] = [c, r - 1, 1, 2]
            elif ch in SIMPLE:
                entities.append({'type': SIMPLE[ch], 'at': at})
            elif ch == 'k':
                entities.append({'type': 'key', 'at': at, 'name': 'gold'})
            elif ch == 'D':
                entities.append({'type': 'door', 'at': [c, r - 1], 'key': 'gold', 'h': 2})
            elif ch == '%':
                entities.append({'type': 'crumble', 'at': at, 'delay': 24, 'respawn': 240})
            elif ch == 'L':
                entities.append({'type': 'lever', 'at': at, 'channel': 1})
            elif ch == 'P':
                entities.append({'type': 'plate', 'at': at, 'channel': 1})
            elif ch == '|':
                entities.append({'type': 'gate', 'at': [c, r - 2], 'channel': 1, 'h': 3})
            elif ch == 'J':
                entities.append({'type': 'powerup', 'at': at, 'name': 'jetpack'})
            elif ch == 'G':
                entities.append({'type': 'powerup', 'at': at, 'name': 'glide'})
            elif ch in ENEMIES:
                e = {'type': 'enemy', 'at': at}
                e.update(ENEMIES[ch])
                entities.append(e)
            else:
                out.append(ch)
                continue
            out.append('.')
        tiles.append(''.join(out))
    level['tiles'] = tiles
    level['entities'] = entities
    return level


def dump(level):
    """JSON with one tile row per line, so a diff reads like the level."""
    tiles = level.pop('tiles')
    ents = level.pop('entities')
    parts = ['{']
    for k, v in level.items():
        parts.append('  %s: %s,' % (json.dumps(k), json.dumps(v)))
    parts.append('  "tiles": [')
    parts.append(',\n'.join('    ' + json.dumps(t) for t in tiles))
    parts.append('  ],')
    parts.append('  "entities": [')
    parts.append(',\n'.join('    ' + json.dumps(e) for e in ents))
    parts.append('  ]')
    parts.append('}')
    return '\n'.join(parts) + '\n'


def main(argv):
    if argv == ['--all']:
        src = os.path.join(ROOT, 'src')
        for name in sorted(os.listdir(src)):
            if name.endswith('.sketch'):
                with open(os.path.join(src, name)) as f:
                    level = compile_sketch(f.read())
                out = os.path.join(ROOT, name[:-len('.sketch')] + '.json')
                with open(out, 'w') as f:
                    f.write(dump(level))
                print('wrote', os.path.relpath(out))
        return 0
    if len(argv) != 1:
        print(__doc__, file=sys.stderr)
        return 2
    with open(argv[0]) as f:
        sys.stdout.write(dump(compile_sketch(f.read())))
    return 0


if __name__ == '__main__':
    sys.exit(main(sys.argv[1:]))
