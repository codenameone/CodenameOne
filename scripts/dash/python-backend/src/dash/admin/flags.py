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
"""``Flags``: the queue the admin console works through.

Two sources fill it. Players report another runner after a race (one report
per player per race), and the server raises its own AUTO flags when it sees
what an honest client never does: plays it had to refuse, a flood of plays,
a state that diverged from the server's, or leaving race after race.
"""
import sys

from sqlalchemy import func, select

from dash import clock, config, ids, text
from dash.account import lists
from dash.admin import admin_channel
from dash.domain import Flag, Profile, RaceRecord
from dash.push import game_pushes
from dash.web import Status

REPORT = "REPORT"
AUTO = "AUTO"


def _admin_names():
    return lists.split(config.get("dash.admin.notify", ""))


def report(s, reporter, race_id, accused, reason):
    """A player reporting another runner of a race they ran in. ``accused``
    is the seat number, as the race's lists number them."""
    m = None if race_id is None else s.get(RaceRecord, race_id)
    players = [] if m is None else lists.fields(m.players)
    if reporter not in players:
        raise Status(404, "No such race")
    seat = -1 if accused is None else (players.index(accused) if accused in players else -1)
    if seat < 0:
        n = ord(accused[0]) - ord("0") if accused is not None and len(accused) == 1 else -1
        seat = n if 0 <= n < len(players) else -1
    who = "" if seat < 0 else players[seat]
    if len(who) == 0 or who == reporter:
        raise Status(400, "Pick a runner from that race to report; bots cannot be")
    if s.scalar(select(func.count()).select_from(Flag).where(Flag.reporter == reporter, Flag.race_id == race_id)) > 0:
        raise Status(409, "You already reported this race")
    why = text.required(reason, 255, "what happened")
    return raise_(s, who, REPORT, why, race_id, reporter)


def auto(s, username, reason, race_id):
    """Something the server noticed itself."""
    try:
        raise_(s, username, AUTO, reason, "" if race_id is None else race_id, "")
    except Exception as failed:
        sys.stderr.write("[flags] could not flag " + username + ": " + str(failed) + "\n")


def raise_(s, username, kind, reason, race_id, reporter):
    f = _store(s, username, kind, reason, race_id, reporter)
    admin_channel.flagged(username, reason)
    game_pushes.flag_raised(s, _admin_names(), username, reason)
    return to_dto(f, s.get(Profile, username))


def _store(s, username, kind, reason, race_id, reporter):
    f = Flag(id=ids.next_id(), username=username, kind=kind, reason=reason, race_id=race_id, reporter=reporter,
             created_at=clock.wall(), pending=1, resolved_by="")
    s.add(f)
    s.flush()
    p = s.get(Profile, username)
    if p is not None and p.flagged == 0:
        p.flagged = 1
        s.flush()
    return f


def resolve(s, admin, id):
    f = s.get(Flag, id)
    if f is None:
        raise Status(404, "No such flag")
    f.pending = 0
    f.resolved_by = admin
    s.flush()
    p = s.get(Profile, f.username)
    if p is not None and _pending_of(s, f.username) == 0:
        p.flagged = 0
        s.flush()
    return to_dto(f, p)


def _pending_of(s, username):
    return s.scalar(select(func.count()).select_from(Flag).where(Flag.username == username, Flag.pending != 0))


def listing(s, pending):
    rows = s.scalars(select(Flag).where(Flag.pending == (1 if pending else 0))
                     .order_by(Flag.created_at.desc(), Flag.id.asc()).limit(200)).all()
    return [to_dto(f, s.get(Profile, f.username)) for f in rows]


def of(s, username):
    p = s.get(Profile, username)
    rows = s.scalars(select(Flag).where(Flag.username == username)
                     .order_by(Flag.created_at.desc(), Flag.id.asc()).limit(50)).all()
    return [to_dto(f, p) for f in rows]


def pending_count(s):
    return s.scalar(select(func.count()).select_from(Flag).where(Flag.pending != 0))


def to_dto(f, p):
    """``FlagDto``, its keys in the record's order."""
    return {"id": f.id, "username": f.username, "displayName": f.username if p is None else p.display_name,
            "kind": f.kind, "reason": f.reason, "raceId": f.race_id, "reporter": f.reporter,
            "createdAt": f.created_at, "open": f.pending != 0}
