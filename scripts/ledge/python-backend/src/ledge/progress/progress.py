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
"""``Progress``: a player's stars per level, one digit 0-3 per level in
``LevelPack`` order."""
from ledge import levels


def _digit(progress, i):
    if progress is None or i < 0 or i >= len(progress):
        return "0"
    c = progress[i]
    return c if "0" <= c <= "3" else "0"


def of(progress):
    return "".join(_digit(progress, i) for i in range(len(levels.IDS)))


EMPTY = of("")


def at(progress, index):
    return ord(_digit(progress, index)) - ord("0")


def raise_to(progress, index, stars):
    p = of(progress)
    if index < 0 or index >= len(p) or stars <= at(p, index):
        return p
    return p[:index] + str(min(3, stars)) + p[index + 1:]


def stars(progress):
    return sum(at(progress, i) for i in range(len(levels.IDS)))


def cleared(progress):
    return sum(1 for i in range(len(levels.IDS)) if at(progress, i) > 0)
