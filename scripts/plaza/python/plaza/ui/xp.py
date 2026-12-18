"""Points for taking part, and the levels they add up to.

Giving counts and so does being answered: a like given is worth a point, an
answer written five, and what others do to the reader's posts is worth more,
because that is the network working. The points live on this device, per
account; a product would keep them on the server with the badges."""
from java.com.codename1.io import Preferences

from plaza.net import session
from plaza.ui import lang

# The points at which each level starts, and its name.
_LEVELS = (0, 25, 60, 110, 180, 280, 420, 600)
_NAMES = ("Newcomer", "Regular", "Rising", "Connector", "Star", "Trendsetter", "Icon", "Legend")

LIKE_GIVEN = 1
REPOST_GIVEN = 3
ANSWER_GIVEN = 5
POST_WRITTEN = 10
LIKE_RECEIVED = 2
ANSWER_RECEIVED = 5
REPOST_RECEIVED = 8

# Told ``(gained, levelled)``: the points just earned, and whether they took
# the reader to a new level.
_listeners = []


def listen(listener):
    if listener not in _listeners:
        _listeners.append(listener)


def forget(listener):
    if listener in _listeners:
        _listeners.remove(listener)


def _key():
    me = session.user()
    return "plaza-points-" + ("" if me is None else me.username())


def points():
    return Preferences.get(_key(), 0)


def earn(gained):
    if gained <= 0 or session.user() is None:
        return
    before = points()
    after = before + gained
    Preferences.set(_key(), after)
    levelled = level(after) > level(before)
    for listener in list(_listeners):
        listener(gained, levelled)


def level(pts):
    """The level ``pts`` reach, from 1."""
    lv = 1
    for i in range(1, len(_LEVELS)):
        if pts >= _LEVELS[i]:
            lv = i + 1
    return lv


def name(lv):
    return lang.tr(_NAMES[max(0, min(len(_NAMES), lv) - 1)])


def progress(pts):
    """Where ``pts`` are between the start of their level and the next, from 0
    to 1; 1 at the top level."""
    lv = level(pts)
    if lv >= len(_LEVELS):
        return 1.0
    start = _LEVELS[lv - 1]
    end = _LEVELS[lv]
    return (pts - start) / float(end - start)


def next(pts):
    """The points the next level starts at, or the current total at the top."""
    lv = level(pts)
    return pts if lv >= len(_LEVELS) else _LEVELS[lv]
