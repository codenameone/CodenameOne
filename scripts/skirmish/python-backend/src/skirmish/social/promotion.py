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
"""``Promotion``: the operator's side of growing the game: who brought whom
in, pushes to a segment of players, and the banner on every home screen.

Engagement itself -- daily players, retention, the invite funnel, revenue
per campaign -- is measured by Codename One analytics, from the events the
app reports, and read in the Codename One console. This module keeps only
what the game needs to act on: the invites it paid for, the pushes it sent
and the banner. Pushes go out through Codename One push
(``push.game_pushes``), with the campaign in their data so an open is
attributed in analytics.

A broadcast is a dict as ``BroadcastDto`` (``segment``, ``days``, ``title``,
``body``, ``screen``, ``campaign``), a spotlight as ``SpotlightDto``
(``text``, ``packId``, ``screen``).
"""
from sqlalchemy import func, select

from skirmish import clock, ids
from skirmish.domain import AdminAction, Broadcast, Profile, Referral, Spotlight
from skirmish.push import game_pushes
from skirmish.social import referrals
from skirmish.web import Status

ALL = "all"
LAPSED = "lapsed"
NEW = "new"
INVITED = "invited"
# What a broadcast or the banner may open in the app.
SCREENS = ["", "shop", "forge", "friends", "deck", "battle"]
MAX_BROADCASTS_PER_DAY = 5
MAX_AUDIENCE = 20000
HOME = "home"
PAGE = 500
TOP_INVITERS = 5
RECENT = 10
_FOREVER = (1 << 63) - 1


def overview(s):
    now = clock.now()
    by = {}
    for r in referrals.newest(s, 0, PAGE):
        n = by.setdefault(r.inviter, [0, 0])
        n[0] += 1
        if r.state == referrals.PLAYED:
            n[1] += 1
    top = []
    names = list(by.keys())
    while len(top) < TOP_INVITERS and names:
        best = names[0]
        for n in names:
            a = by[n]
            b = by[best]
            if a[0] > b[0] or a[0] == b[0] and n < best:
                best = n
        names.remove(best)
        p = s.get(Profile, best)
        # InviterDto(displayName, joined, played)
        top.append({"displayName": best if p is None else p.display_name, "joined": by[best][0],
                    "played": by[best][1]})
    sent = [_dto(b) for b in s.scalars(select(Broadcast).order_by(Broadcast.sent_at.desc(), Broadcast.id.asc())
                                       .limit(RECENT)).all()]
    # PromoteDto(players, joinedThisWeek, invited, invitedPlayed, inviters, broadcasts, spotlight)
    return {"players": s.scalar(select(func.count()).select_from(Profile)),
            "joinedThisWeek": _audience_size(s, _FOREVER, now - 7 * clock.DAY),
            "invited": s.scalar(select(func.count()).select_from(Referral)),
            "invitedPlayed": referrals.in_state(s, referrals.PLAYED),
            "inviters": top, "broadcasts": sent, "spotlight": _spotlight_of(s)}


def audience(s, b):
    """The broadcast as it would go: checked, and with the number of players
    it would reach in ``targets``."""
    _check(b, False)
    return _with(b, len(_audience_of(s, b)), "", 0)


def broadcast(s, admin, b):
    _check(b, True)
    now = clock.now()
    sent_today = s.scalar(select(func.count()).select_from(Broadcast).where(Broadcast.sent_at > now - clock.DAY))
    if sent_today >= MAX_BROADCASTS_PER_DAY:
        raise Status(429, "At most %d broadcasts a day: players who are pushed too often switch notifications off"
                     % MAX_BROADCASTS_PER_DAY)
    id = ids.next_id()
    given = b.get("campaign")
    campaign = "broadcast-" + id[:8] if given is None or len(given.strip()) == 0 else given.strip()
    title = b["title"].strip()
    body = b["body"].strip()
    reached = game_pushes.broadcast(s, _audience_of(s, b), id, title, body, _screen(b.get("screen")), campaign)
    row = Broadcast(id=id, segment=b["segment"], days=_days(b), title=title, body=body,
                    screen=_screen(b.get("screen")), campaign=campaign[:40], targets=reached, sent_by=admin,
                    sent_at=now)
    s.add(row)
    s.flush()
    _record(s, admin, "BROADCAST", b["segment"] + ": " + title)
    return _dto(row)


def spotlight(s):
    return _spotlight_of(s)


def set_spotlight(s, admin, d):
    text = "" if d is None or d.get("text") is None else d["text"].strip()
    if len(text) > 140:
        raise Status(400, "The banner is at most 140 characters")
    row = s.get(Spotlight, HOME)
    if row is None:
        row = Spotlight(id=HOME)
        s.add(row)
    pack_id = d.get("packId")
    row.message = text
    row.pack_id = "" if pack_id is None else pack_id.strip()
    row.screen = _screen(d.get("screen"))
    row.updated_by = admin
    row.updated_at = clock.wall()
    s.flush()
    _record(s, admin, "SPOTLIGHT", "(cleared)" if len(text) == 0 else text)
    return _spotlight_of(s)


def _spotlight_of(s):
    row = s.get(Spotlight, HOME)
    # SpotlightDto(text, packId, screen, updatedAt)
    if row is None:
        return {"text": "", "packId": "", "screen": "", "updatedAt": 0}
    return {"text": row.message, "packId": row.pack_id, "screen": row.screen, "updatedAt": row.updated_at}


def _audience_size(s, seen_before, joined_after):
    return s.scalar(select(func.count()).select_from(Profile)
                    .where(Profile.banned == 0, Profile.last_seen < seen_before, Profile.created_at > joined_after))


def _audience_of(s, b):
    """The usernames a broadcast reaches."""
    out = []
    if b["segment"] == INVITED:
        page = 0
        while len(out) < MAX_AUDIENCE:
            rows = referrals.newest(s, page, PAGE)
            out.extend(r.invitee for r in rows)
            if len(rows) < PAGE:
                break
            page += 1
        return out
    now = clock.now()
    seen = now - _days(b) * clock.DAY if b["segment"] == LAPSED else _FOREVER
    joined = now - _days(b) * clock.DAY if b["segment"] == NEW else -(1 << 63)
    page = 0
    while len(out) < MAX_AUDIENCE:
        rows = s.scalars(select(Profile).where(Profile.banned == 0, Profile.last_seen < seen,
                                               Profile.created_at > joined).order_by(Profile.username.asc())
                         .limit(PAGE).offset(page * PAGE)).all()
        out.extend(p.username for p in rows)
        if len(rows) < PAGE:
            break
        page += 1
    return out


def _days(b):
    v = b.get("days")
    if v is None:
        return 0
    if isinstance(v, bool) or not isinstance(v, (int, float)):
        raise Status(400, "days is not a number")
    return int(v)


def _check(b, sending):
    if b is None or b.get("segment") is None:
        raise Status(400, "Choose who to send to")
    s = b["segment"]
    if s not in (ALL, LAPSED, NEW, INVITED):
        raise Status(400, "Unknown segment " + s)
    if s in (LAPSED, NEW) and (_days(b) < 1 or _days(b) > 365):
        raise Status(400, "Days must be between 1 and 365")
    if sending:
        title = 0 if b.get("title") is None else len(b["title"].strip())
        body = 0 if b.get("body") is None else len(b["body"].strip())
        if title == 0 or title > 60 or body == 0 or body > 200:
            raise Status(400, "A title of up to 60 characters and a message of up to 200")
    _screen(b.get("screen"))


def _screen(value):
    v = "" if value is None else value
    if v not in SCREENS:
        raise Status(400, "Unknown screen " + v)
    return v


def _with(b, targets, by, at):
    # BroadcastDto(id, segment, days, title, body, screen, campaign, targets, sentBy, sentAt)
    return {"id": b.get("id"), "segment": b.get("segment"), "days": _days(b), "title": b.get("title"),
            "body": b.get("body"), "screen": b.get("screen"), "campaign": b.get("campaign"),
            "targets": targets, "sentBy": by, "sentAt": at}


def _dto(b):
    return {"id": b.id, "segment": b.segment, "days": b.days, "title": b.title, "body": b.body,
            "screen": b.screen, "campaign": b.campaign, "targets": b.targets, "sentBy": b.sent_by,
            "sentAt": b.sent_at}


def _record(s, admin, action, reason):
    s.add(AdminAction(id=ids.next_id(), admin=admin, username="promote", action=action, reason=reason[:255],
                      created_at=clock.wall()))
    s.flush()
