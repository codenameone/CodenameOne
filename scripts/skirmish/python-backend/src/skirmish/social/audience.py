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
"""``Audience``: the player query the console's query tool and every
engagement pipeline share: a list of conditions such as ``daysAway >= 7``
and ``purchases = 0``, all of which a player must meet.

The fields are what the game itself knows about a player -- their account,
battles, purchases and invites -- never events tracked for analytics, which
live in Codename One analytics.

It reads every account into memory, which is right for a sample and a game
of a few thousand players. A larger game turns the conditions into a
``where`` clause instead; the list of fields stays the same.

A condition is a dict ``{"field", "op", "value"}`` (``ConditionDto``).
"""
from skirmish import clock
from skirmish.web import Status

FIELDS = ["daysAway", "daysSinceJoin", "trophies", "battles", "wins", "gems", "coins", "purchases", "friends"]
OPS = [">=", "<=", "=", ">", "<", "!="]
MAX_CONDITIONS = 6
# Every field is a count of something, never negative.
MAX_VALUE = 1000000


def _value_of(c):
    """A condition's value as a whole number; -1 when it is not one."""
    v = c.get("value") if isinstance(c, dict) else None
    if v is None:
        return 0
    if isinstance(v, bool) or not isinstance(v, (int, float)):
        return -1
    return int(v)


def check(conditions):
    """Refuses an unknown field or operator, and more than
    ``MAX_CONDITIONS``."""
    if conditions is None or len(conditions) > MAX_CONDITIONS:
        raise Status(400, "Up to %d conditions" % MAX_CONDITIONS)
    for c in conditions:
        if (not isinstance(c, dict) or c.get("field") not in FIELDS or c.get("op") not in OPS
                or _value_of(c) < 0 or _value_of(c) > MAX_VALUE):
            raise Status(400, "Unknown condition " + ("" if not isinstance(c, dict)
                                                     else "%s %s" % (c.get("field"), c.get("op"))))


def _days(millis):
    return 0 if millis <= 0 else millis // clock.DAY


def _test(v, op, against):
    if op == ">=":
        return v >= against
    if op == "<=":
        return v <= against
    if op == "=":
        return v == against
    if op == ">":
        return v > against
    if op == "<":
        return v < against
    return v != against


class Audience:
    def __init__(self, conditions, now, purchases, friends):
        self.conditions = conditions
        self.now = now
        self.purchases = purchases
        self.friends = friends

    def _value(self, p, field):
        if field == "daysAway":
            return _days(self.now - p.last_seen)
        if field == "daysSinceJoin":
            return _days(self.now - p.created_at)
        if field == "trophies":
            return p.trophies
        if field == "battles":
            return p.wins + p.losses + p.draws
        if field == "wins":
            return p.wins
        if field == "gems":
            return p.gems
        if field == "coins":
            return p.coins
        if field == "purchases":
            return self.purchases.get(p.username, 0)
        return self.friends.get(p.username, 0)

    def matches(self, p):
        """True when the player meets every condition. Banned players never
        do."""
        if p.banned != 0:
            return False
        for c in self.conditions:
            if not _test(self._value(p, c["field"]), c["op"], _value_of(c)):
                return False
        return True

    def filter(self, players):
        """The players who match, in the order given."""
        return [p for p in players if self.matches(p)]


def of(conditions, sales, invites):
    """Checks the conditions and gathers what they need to be tested."""
    check(conditions)
    paid = {}
    for sale in sales:
        paid[sale.username] = paid.get(sale.username, 0) + 1
    brought = {}
    for r in invites:
        brought[r.inviter] = brought.get(r.inviter, 0) + 1
    return Audience(conditions, clock.now(), paid, brought)


def encode(conditions):
    """Conditions as one line, ``daysAway >= 7; purchases = 0``, for the
    database."""
    return "; ".join("%s %s %d" % (c["field"], c["op"], _value_of(c)) for c in conditions)


def decode(line):
    out = []
    if line is None:
        return out
    for part in [w.strip() for w in line.split(";")]:
        w = part.split()
        if len(w) == 3:
            out.append({"field": w[0], "op": w[1], "value": int(w[2])})
    return out
