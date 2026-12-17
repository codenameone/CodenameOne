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
"""The game rules, from the Java the app and this server share.

A run is accepted only if replaying its input on the server reaches the
exit and lands on the hash the app computed, so the server must run the
very simulation the app ran: ``com.codename1.gaming.platformer`` and the
template's ``shared`` module (``com.codenameone.examples.ledge.levels``).
They are Java, imported the Codename One way under ``java.``; this module
is the only one that does, and it hands the rest of the server plain
Python values.

Under CPython the same imports work through scripts/python-backend/
javabridge.py, which the tests install.
"""
from java.com.codename1.gaming.platformer import Input, InputLog, Replay, WorldEvent
from java.com.codenameone.examples.ledge.levels import LevelGenerator, LevelPack, Scoring

IDS = [str(i) for i in LevelPack.IDS]
PAR = [int(p) for p in LevelPack.PAR]
TICKS_PER_SECOND = int(Scoring.TICKS_PER_SECOND)
MAX_TICKS = int(Scoring.MAX_TICKS)
MAX_LOG_CHARS = int(Scoring.MAX_LOG_CHARS)
RIGHT = int(Input.RIGHT)
JUMP = int(Input.JUMP)


class Result:
    """A replayed run: ``Replay.Result``, read once into Python values.
    The Java object stays inside for ``points`` and ``stars``."""

    def __init__(self, r):
        self.java = r
        self.complete = bool(r.isComplete())
        self.ticks = int(r.getTicks())
        self.hash = int(r.getHash())
        self.coins = int(r.getCoins())
        self.deaths = int(r.getDeaths())


def index_of(level_id):
    """The index of a level id such as ``1-1``, or -1."""
    return int(LevelPack.indexOf(level_id))


def demo(index):
    """The recorded route that finishes a level, encoded."""
    return str(LevelPack.demo(index))


def replay(index, seed, log):
    """Replays an encoded input log; None when it cannot be (bad level,
    bad log, too long)."""
    r = Scoring.replay(index, seed, log)
    return None if r is None else Result(r)


def points(index, result):
    return int(Scoring.points(index, result.java))


def stars(index, result):
    return int(Scoring.stars(index, result.java))


def daily_level(day):
    return int(Scoring.dailyLevel(day))


def decode(log, max_ticks):
    """An encoded input log as a list of per-tick input bits; raises
    ValueError when it is not one."""
    return [int(t) for t in InputLog.decode(log, max_ticks).toArray()]


def encode(ticks):
    """A list of per-tick input bits, encoded."""
    log = InputLog()
    for t in ticks:
        log.add(t)
    return str(log.encode())


def grid(index):
    """The columns and rows of a level's tiles."""
    g = LevelPack.load(index).createWorld(1).getGrid()
    return int(g.getCols()), int(g.getRows())


def add_deaths(index, seed, log, counts):
    """``Heatmap.add``: adds one run's hero deaths to ``counts``, one entry
    per tile, row by row. Returns the deaths added, or -1 when the log could
    not be replayed.

    Written here rather than called: Java receives a Python list as a new
    array, so the counts Heatmap.add writes would never come back."""
    if index < 0 or index >= len(IDS) or log is None or len(log) > MAX_LOG_CHARS:
        return -1
    try:
        inputs = decode(log, MAX_TICKS)
    except Exception:
        return -1
    w = LevelPack.load(index).createWorld(seed)
    g = w.getGrid()
    cols = int(g.getCols())
    rows = int(g.getRows())
    tile = int(g.getTileSize())
    death = int(WorldEvent.DEATH)
    added = 0
    for bits in inputs:
        if w.isComplete() or w.isGameOver():
            break
        w.step(bits)
        for e in w.getEvents():
            if int(e.getType()) == death and str(e.getDetail()) == "hero":
                c = max(0, min(cols - 1, int(e.getX()) // tile))
                r = max(0, min(rows - 1, int(e.getY()) // tile))
                counts[r * cols + c] += 1
                added += 1
    return added


def solvable(words, seed, budget):
    """A level sketch built from the words that the solver can finish, or
    None."""
    s = LevelGenerator.solvable(words, seed, budget)
    return None if s is None else str(s)


def check(sketch, budget):
    """True when the solver finishes the sketch within the budget."""
    return LevelGenerator.check(sketch, budget) is not None
