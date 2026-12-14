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
"""``Insights``: the console's reports and its query tool, read from the
game's own records: accounts, finished battles, store purchases and invites.

These are the numbers the game can answer about itself. What players do
inside the app -- screens, taps, sessions, invite shares, push opens -- is
reported by the app to Codename One analytics and read there.
"""
from sqlalchemy import select

from skirmish import clock
from skirmish.account import accounts
from skirmish.domain import Profile, MatchRecord, Referral, StorePurchase
from skirmish.social import audience as audiences

MAX_DAYS = 90
# How many matching players a query lists; the count covers them all.
LISTED = 50
# Players read per keyset page when a sweep has to see every player.
PAGE = 500
_RETURNED_AFTER = [1, 7, 30]
_BANDS = [0, 100, 300, 600, 1000]
_IN_CHUNK = 500


def after(s, cursor, size):
    """``ProfileRepository.after``: the next page of players by username."""
    return list(s.scalars(select(Profile).where(Profile.username > cursor).order_by(Profile.username.asc())
                          .limit(size)).all())


def report(s, days):
    n = 1 if days < 1 else MAX_DAYS if days > MAX_DAYS else days
    now = clock.now()
    first = clock.day_of(now) - (n - 1) * clock.DAY
    # One keyset sweep over the players, a page at a time, folding every
    # per-player figure as it goes; nothing holds the whole table.
    joined = [0] * n
    total = 0
    played = 0
    won = 0
    cohort = [0] * len(_RETURNED_AFTER)
    back = [0] * len(_RETURNED_AFTER)
    band_counts = [0] * len(_BANDS)
    cursor = ""
    page = after(s, cursor, PAGE)
    while page:
        cursor = page[-1].username
        for p in page:
            total += 1
            _bump(joined, first, p.created_at)
            if p.wins + p.losses + p.draws > 0:
                played += 1
            if p.wins > 0:
                won += 1
            _retention(p, now, cohort, back)
            band_counts[_band(p)] += 1
        page = after(s, cursor, PAGE)
    battles = [0] * n
    fought = [set() for _ in range(n)]
    for m in s.scalars(select(MatchRecord).where(MatchRecord.ended_at >= first)).all():
        d = _day_index(first, m.ended_at, n)
        if d >= 0:
            battles[d] += 1
            fought[d].add(m.player0)
            fought[d].add(m.player1)
    active = [0] * n
    for i in range(n):
        # A bot is a match's second side, not a player.
        if fought[i]:
            fought[i] = fought[i] & _existing(s, fought[i])
        active[i] = len(fought[i])
    gems = [0] * n
    paid = set()
    for sale in s.scalars(select(StorePurchase)).all():
        d = _day_index(first, sale.created_at, n)
        if d >= 0:
            gems[d] += sale.gems
        paid.add(sale.username)
    inviters = set(r.inviter for r in s.scalars(select(Referral)).all())
    funnel = [_named("Joined", total), _named("Played", played), _named("Won", won), _named("Paid", len(paid)),
              _named("Invited", len(inviters))]
    # InsightsDto(firstDay, active, joined, battles, gems, funnel, retention, trophies)
    return {"firstDay": first, "active": active, "joined": joined, "battles": battles, "gems": gems,
            "funnel": funnel, "retention": _retention_rows(cohort, back), "trophies": _bands(band_counts)}


def _named(name, count):
    return {"name": name, "count": count}


def _retention(p, now, cohort, back):
    """Of the players who joined at least N days ago, the share seen N days
    or more after joining. The server keeps when a player was last seen, not
    every visit, so this is "came back at least once that late"."""
    for i in range(len(_RETURNED_AFTER)):
        span = _RETURNED_AFTER[i] * clock.DAY
        if p.created_at <= now - span:
            cohort[i] += 1
            if p.last_seen - p.created_at >= span:
                back[i] += 1


def _retention_rows(cohort, back):
    return [_named("Day %d" % _RETURNED_AFTER[i], 0 if cohort[i] == 0 else back[i] * 100 // cohort[i])
            for i in range(len(_RETURNED_AFTER))]


def _band(p):
    b = 0
    while b + 1 < len(_BANDS) and p.trophies >= _BANDS[b + 1]:
        b += 1
    return b


def _bands(counts):
    out = []
    for b in range(len(_BANDS)):
        label = "%d-%d" % (_BANDS[b], _BANDS[b + 1] - 1) if b + 1 < len(_BANDS) else "%d+" % _BANDS[b]
        out.append(_named(label, counts[b]))
    return out


def query(s, conditions):
    """The players meeting every condition: how many, and the first
    ``LISTED`` of them, the longest away first."""
    audience = audience_of(s, conditions)
    # Page through the players, counting every match and keeping only the
    # first LISTED by the order below; the order is total (usernames are
    # unique), so the kept head equals sorting the whole match set.
    found = []
    count = 0
    cursor = ""
    page = after(s, cursor, PAGE)
    while page:
        cursor = page[-1].username
        hit = audience.filter(page)
        count += len(hit)
        found.extend(hit)
        found.sort(key=lambda p: (p.last_seen, p.username))
        del found[LISTED:]
        page = after(s, cursor, PAGE)
    # PlayerDto, as ``Accounts.toDto`` writes it
    return {"count": count, "players": [accounts.to_dto(s, p) for p in found[:LISTED]]}


def audience_of(s, conditions):
    """The audience for a list of conditions, with the purchases and invites
    the conditions may ask about."""
    audiences.check(conditions)
    return audiences.of(conditions, s.scalars(select(StorePurchase)).all(), s.scalars(select(Referral)).all())


def _bump(series, first, at):
    d = _day_index(first, at, len(series))
    if d >= 0:
        series[d] += 1


def _day_index(first, at, n):
    if at < first:
        return -1
    d = (at - first) // clock.DAY
    return -1 if d >= n else d


def _existing(s, names):
    """The names that are players. The bound ``in`` list is chunked: a busy
    day's players can exceed the database's bind-parameter cap."""
    out = set()
    names = list(names)
    for i in range(0, len(names), _IN_CHUNK):
        out.update(s.scalars(select(Profile.username).where(Profile.username.in_(names[i:i + _IN_CHUNK]))).all())
    return out
