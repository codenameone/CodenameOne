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
"""``Flags``: runs held up for an admin to keep or strike."""
from sqlalchemy import func, select

from ledge import ids
from ledge.domain import Flag, Profile, ScoreRun
from ledge.text import one_of
from ledge.web import Status

KEEP = "KEEP"
REMOVE = "REMOVE"


def file(s, p, run, reason):
    f = Flag(id=ids.next_id(), username=p.username, run_id=run.id, level=run.level, score=run.score,
             ticks=run.ticks, reason=reason, created_at=run.created_at, pending=1, resolved_by="")
    s.add(f)
    return f


def report(s, username, reason):
    """Flags a player's newest run, as a report by other players does."""
    p = s.get(Profile, username)
    theirs = s.scalars(select(ScoreRun).where(ScoreRun.username == username, ScoreRun.struck == 0)
                       .order_by(ScoreRun.created_at.desc(), ScoreRun.id.desc()).limit(1)).first()
    if p is None or theirs is None:
        raise Status(404, "Nothing to report")
    p.flagged = 1
    file(s, p, theirs, reason)


def list_flags(s, open_ones):
    rows = s.scalars(select(Flag).where(Flag.pending == (1 if open_ones else 0))
                     .order_by(Flag.created_at.desc(), Flag.id.asc()).limit(200)).all()
    return [to_dto(s, f) for f in rows]


def resolve(s, admin, flag_id, verdict):
    v = one_of(verdict, (KEEP, REMOVE), "", "the verdict")
    f = s.get(Flag, flag_id)
    if f is None:
        raise Status(404, "No such flag")
    if not f.pending:
        raise Status(409, "That flag is already closed")
    f.pending = 0
    f.resolved_by = admin
    if v.upper() == REMOVE:
        r = s.get(ScoreRun, f.run_id)
        if r is not None and not r.struck:
            r.struck = 1
    s.flush()
    p = s.get(Profile, f.username)
    if p is not None and s.scalar(select(func.count()).select_from(Flag).where(
            Flag.username == p.username, Flag.pending == 1)) == 0:
        p.flagged = 0
    return f


def open_count(s):
    return s.scalar(select(func.count()).select_from(Flag).where(Flag.pending == 1))


def to_dto(s, f):
    p = s.get(Profile, f.username)
    # FlagDto(id, username, displayName, level, score, ticks, reason, createdAt, open)
    return {"id": f.id, "username": f.username, "displayName": f.username if p is None else p.display_name,
            "level": f.level, "score": f.score, "ticks": f.ticks, "reason": f.reason,
            "createdAt": f.created_at, "open": bool(f.pending)}
