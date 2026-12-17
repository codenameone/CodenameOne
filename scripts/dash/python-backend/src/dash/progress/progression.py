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
"""``Progression``: experience and levels, daily quests, chests and
achievements -- the reasons to play one more race. Every reward is computed
and granted here; the client only shows what it is told.

Each function takes the request's session first and works on the
``Profile`` and ``Progress`` rows it loads; the endpoint commits them.
"""
from dash import clock
from dash.domain import Profile, Progress
from dash.progress import goals
from dash.web import Status

# Chests wait in slots; a win with every slot full earns none.
CHEST_SLOTS = 4
WIN_XP = 40
PODIUM_XP = 25
RACE_XP = 15
# A metre is worth a hundredth of an experience point, up to this.
METRE_XP_CAP = 30
TUTORIAL_XP = 100
TUTORIAL_COINS = 100
LEVEL_UP_COINS = 60
LEVEL_UP_GEMS = 5


class Reward:
    """A reward being put together; granting through it keeps the popup and
    the balances in step."""

    def __init__(self, title):
        self.title = title
        self.unlocked = []
        self.coins = 0
        self.gems = 0
        self.xp = 0
        self.chests = 0
        self.level_up = False

    def add_coins(self, p, n):
        p.coins = p.coins + n
        self.coins += n

    def add_gems(self, p, n):
        p.gems = p.gems + n
        self.gems += n

    def add_xp(self, g, p, n):
        """Adds experience; each level gained pays coins, gems and a chest."""
        start = goals.level_of(g.xp)
        g.xp = g.xp + n
        self.xp += n
        end = goals.level_of(g.xp)
        for _ in range(start, end):
            self.level_up = True
            self.add_coins(p, LEVEL_UP_COINS)
            self.add_gems(p, LEVEL_UP_GEMS)
            if g.chests < CHEST_SLOTS:
                g.chests = g.chests + 1
                self.chests += 1

    def dto(self, g):
        """``RewardDto``, its keys in the record's order."""
        return {"title": self.title, "coins": self.coins, "gems": self.gems, "xp": self.xp,
                "chests": self.chests, "level": goals.level_of(g.xp), "levelUp": self.level_up,
                "unlocked": list(self.unlocked)}


def after_race(s, p, place, runners, metres, pickups):
    """Counts a finished race for one runner. Called from inside the
    transaction that records the race, with the profile it is about to save,
    so the coins and gems this grants are saved with it."""
    g = _load(s, p.username)
    before = _stats(g)
    won = place == 0
    podium = place < 3 and runners > 1
    g.races = g.races + 1
    g.metres = g.metres + metres
    g.pickups = g.pickups + pickups
    g.podiums = g.podiums + (1 if podium else 0)
    chests = 0
    if won:
        g.wins = g.wins + 1
        g.streak = g.streak + 1
        g.best_streak = max(g.best_streak, g.streak)
        if g.chests < CHEST_SLOTS:
            g.chests = g.chests + 1
            chests = 1
    else:
        g.streak = 0
    after = _stats(g)
    quests = goals.quests_for(p.username, g.quest_day)
    for i in range(3):
        gained = after[quests[i].stat] - before[quests[i].stat]
        _set_quest(g, i, min(quests[i].goal, _quest(g, i) + gained))
    xp = (WIN_XP if won else PODIUM_XP if podium else RACE_XP) + min(METRE_XP_CAP, metres // 100)
    r = Reward("First place!" if won else "On the podium" if podium else "Race over")
    r.chests = chests
    r.add_xp(g, p, xp)
    _unlock(g, p, r)
    return r.dto(g)


def view(s, username):
    """``GET /api/progress``. Reading never creates the row: the first race's
    result, recorded on the race ticker's thread, may be inserting it at this
    moment, and a second insert of the same key fails."""
    p = _profile(s, username)
    g = _load(s, username) if s.get(Progress, username) is not None else _fresh(username)
    return _dto(g, p)


def claim(s, username, quest_id):
    p = _profile(s, username)
    g = _load(s, username)
    quests = goals.quests_for(username, g.quest_day)
    index = -1
    for i in range(3):
        if quests[i].id == quest_id:
            index = i
    if index < 0:
        raise Status(404, "That is not one of today's quests")
    if (g.claimed & (1 << index)) != 0:
        raise Status(409, "Already claimed")
    q = quests[index]
    if _quest(g, index) < q.goal:
        raise Status(409, "Not finished yet")
    g.claimed = g.claimed | (1 << index)
    r = Reward(q.title)
    r.add_coins(p, q.coins)
    r.add_xp(g, p, q.xp)
    _unlock(g, p, r)
    return r.dto(g)


def open_chest(s, username):
    """Opens the oldest chest. What is inside grows with the level; every
    third chest also holds gems."""
    p = _profile(s, username)
    g = _load(s, username)
    if g.chests <= 0:
        raise Status(409, "No chest to open")
    level = goals.level_of(g.xp)
    g.chests = g.chests - 1
    g.chests_opened = g.chests_opened + 1
    rare = g.chests_opened % 3 == 0
    r = Reward("Gold Chest" if rare else "Wooden Chest")
    r.add_coins(p, 40 + 15 * level + (40 if rare else 0))
    if rare:
        r.add_gems(p, 4 + level)
    r.add_xp(g, p, 20)
    _unlock(g, p, r)
    return r.dto(g)


def tutorial_done(s, username):
    """The tutorial run pays once."""
    p = _profile(s, username)
    g = _load(s, username)
    r = Reward("Training complete")
    if not g.tutorial_done:
        g.tutorial_done = 1
        r.add_coins(p, TUTORIAL_COINS)
        if g.chests < CHEST_SLOTS:
            g.chests = g.chests + 1
            r.chests = 1
        r.add_xp(g, p, TUTORIAL_XP)
        _unlock(g, p, r)
    return r.dto(g)


def level_reward(s, username, title, coins, xp):
    """Pays for stars won in a level. The caller has already verified the
    result and decided the amounts; this only books them."""
    p = _profile(s, username)
    g = _load(s, username)
    r = Reward(title)
    if coins > 0 or xp > 0:
        r.add_coins(p, coins)
        r.add_xp(g, p, xp)
        _unlock(g, p, r)
    return r.dto(g)


class _Scratch:
    """A throwaway profile: what ``seed_demo`` unlocks with, never saved."""
    coins = 0
    gems = 0


def seed_demo(s, username):
    """Gives a demo account some history -- a few levels, two chests, a
    finished quest waiting to be claimed -- so the development server's home
    screen shows what a regular player sees, and the tutorial does not start
    on every sign-in."""
    g = _load(s, username)
    if g.races > 0:
        return
    g.tutorial_done = 1
    g.xp = 420
    g.chests = 2
    g.chests_opened = 1
    g.races = 7
    g.wins = 4
    g.metres = 6200
    g.pickups = 140
    g.podiums = 6
    g.streak = 2
    g.best_streak = 2
    today = goals.quests_for(username, g.quest_day)
    g.quest0 = today[0].goal
    g.quest1 = today[1].goal // 2
    # Unlocked for what the counters say, without paying for it.
    _unlock(g, _Scratch(), Reward(""))
    g.xp = 420


def _profile(s, username):
    p = s.get(Profile, username)
    if p is None:
        raise Status(404, "No such player")
    return p


def _fresh(username):
    return Progress(username=username, xp=0, tutorial_done=0, chests=0, chests_opened=0, races=0, wins=0,
                    metres=0, pickups=0, podiums=0, streak=0, best_streak=0, achievements="",
                    quest_day=clock.day_of(clock.now()), quest0=0, quest1=0, quest2=0, claimed=0)


def _load(s, username):
    """The player's row, created on first use, with today's quests reset when
    the day has turned."""
    g = s.get(Progress, username)
    today = clock.day_of(clock.now())
    if g is None:
        g = _fresh(username)
        s.add(g)
        s.flush()
    if g.quest_day != today:
        g.quest_day = today
        g.quest0 = 0
        g.quest1 = 0
        g.quest2 = 0
        g.claimed = 0
    return g


def _stats(g):
    return [g.wins, g.races, g.metres, g.pickups, g.podiums, g.best_streak, 1 if g.tutorial_done else 0,
            goals.level_of(g.xp)]


def _quest(g, i):
    return g.quest0 if i == 0 else g.quest1 if i == 1 else g.quest2


def _set_quest(g, i, value):
    if i == 0:
        g.quest0 = value
    elif i == 1:
        g.quest1 = value
    else:
        g.quest2 = value


def _unlocked(g, id):
    return ("," + g.achievements + ",").find("," + id + ",") >= 0


def _unlock(g, p, r):
    """Unlocks every achievement now reached. Unlocking pays experience,
    which can level up, which can reach the level achievement: hence the
    loop."""
    more = True
    while more:
        more = False
        s = _stats(g)
        for a in goals.ACHIEVEMENTS:
            if not _unlocked(g, a.id) and s[a.stat] >= a.goal:
                g.achievements = a.id if len(g.achievements) == 0 else g.achievements + "," + a.id
                r.unlocked.append(a.title)
                r.add_gems(p, a.gems)
                r.add_xp(g, p, a.xp)
                more = True


def _dto(g, p):
    """``ProgressDto``, its keys in the record's order."""
    level = goals.level_of(g.xp)
    today = goals.quests_for(g.username, g.quest_day)
    quests = []
    for i in range(3):
        q = today[i]
        quests.append({"id": q.id, "title": q.title, "progress": _quest(g, i), "goal": q.goal, "coins": q.coins,
                       "xp": q.xp, "claimed": (g.claimed & (1 << i)) != 0})
    st = _stats(g)
    achievements = []
    for a in goals.ACHIEVEMENTS:
        achievements.append({"id": a.id, "title": a.title, "detail": a.detail, "progress": min(a.goal, st[a.stat]),
                             "goal": a.goal, "unlocked": _unlocked(g, a.id)})
    return {"level": level, "xp": g.xp, "levelStart": goals.level_start(level),
            "levelEnd": goals.level_start(level + 1), "tutorialDone": g.tutorial_done != 0, "chests": g.chests,
            "coins": p.coins, "gems": p.gems, "streak": g.streak, "wins": g.wins, "quests": quests,
            "achievements": achievements}
