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
"""``Goals``: the quests and achievements, as data. A quest or an
achievement counts one of the ``Progress`` statistics; adding one is a line
here."""
from dash import ids

WINS = 0
RACES = 1
METRES = 2
PICKUPS = 3
PODIUMS = 4
STREAK = 5
TUTORIAL = 6
LEVEL = 7


class Goal:
    """A goal: the statistic it counts, how many, and what reaching it pays."""

    def __init__(self, id, title, detail, stat, goal, coins, gems, xp):
        self.id = id
        self.title = title
        self.detail = detail
        self.stat = stat
        self.goal = goal
        self.coins = coins
        self.gems = gems
        self.xp = xp


# The daily pool. Each player gets three of these a day, picked by quests_for.
QUESTS = [
    Goal("win-1", "Win a race", "", WINS, 1, 25, 0, 40),
    Goal("win-2", "Win 2 races", "", WINS, 2, 45, 0, 70),
    Goal("play-3", "Run 3 races", "", RACES, 3, 35, 0, 50),
    Goal("metres-2000", "Run 2,000 metres", "", METRES, 2000, 30, 0, 40),
    Goal("pickups-60", "Grab 60 coins", "", PICKUPS, 60, 35, 0, 45),
    Goal("podium-3", "Finish 3 races on the podium", "", PODIUMS, 3, 50, 0, 70),
]

ACHIEVEMENTS = [
    Goal("recruit", "Recruit", "Finish the tutorial run", TUTORIAL, 1, 0, 10, 50),
    Goal("first-blood", "First Blood", "Win your first race", WINS, 1, 0, 10, 50),
    Goal("veteran", "Veteran", "Run 10 races", RACES, 10, 0, 15, 80),
    Goal("conqueror", "Conqueror", "Win 10 races", WINS, 10, 0, 25, 120),
    Goal("medalist", "Medalist", "Finish 10 races on the podium", PODIUMS, 10, 0, 20, 100),
    Goal("marathon", "Marathon", "Run 42,195 metres", METRES, 42195, 0, 20, 100),
    Goal("magpie", "Magpie", "Grab 1,000 coins", PICKUPS, 1000, 0, 20, 100),
    Goal("unstoppable", "Unstoppable", "Win 3 races in a row", STREAK, 3, 0, 25, 120),
    Goal("seasoned", "Seasoned", "Reach level 5", LEVEL, 5, 0, 30, 0),
]


def quests_for(username, day):
    """Today's three quests for a player: the same all day, different between
    players and days, never two alike -- and the same three the Java server
    picks, since both hash ``username:day`` with Java's ``String.hashCode``."""
    h = ids.java_hash(username + ":" + str(day))
    n = len(QUESTS)
    first = (h & 0x7fffffff) % n
    # Java's h >>> 8: the unsigned shift of the 32-bit value.
    step = 1 + (((h & 0xFFFFFFFF) >> 8) & 0x7fffffff) % (n - 1)
    out = []
    for k in range(3):
        at = (first + k * step) % n
        while QUESTS[at] in out:
            at = (at + 1) % n
        out.append(QUESTS[at])
    return out


def quest(id):
    for g in QUESTS:
        if g.id == id:
            return g
    return None


def level_start(level):
    """Experience at which ``level`` starts: 0, 100, 300, 600, 1000..."""
    return 50 * level * (level - 1)


def level_of(xp):
    level = 1
    while xp >= level_start(level + 1):
        level += 1
    return level
