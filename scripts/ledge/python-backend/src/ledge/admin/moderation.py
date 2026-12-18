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
"""``Moderation``: what an admin does to an account, and the audit log of
every admin action."""
from sqlalchemy import select

from ledge import clock, ids, security
from ledge.account import accounts
from ledge.domain import AdminAction, Profile, ScoreRun
from ledge.progress import progress
from ledge.text import one_of, optional
from ledge.web import Status


def act(s, admin, username, action):
    if action is None:
        raise Status(400, "No action")
    kind = one_of(action.get("action"), ("WARN", "SUSPEND", "BAN", "UNBAN", "RESET_SCORES"), "", "the action")
    reason = optional(action.get("reason"), 255, "the reason")
    p = accounts.profile(s, username)
    if admin == username and kind != "WARN":
        raise Status(400, "Not on your own account")
    if kind == "SUSPEND":
        asked = int(action.get("days") or 0)
        days = 1 if asked <= 0 else min(asked, 365)
        p.suspended_until = clock.now() + days * clock.DAY
        security.set_enabled(s, username, False)
        kind = "SUSPEND %dd" % days
    elif kind == "BAN":
        p.banned = 1
        security.set_enabled(s, username, False)
    elif kind == "UNBAN":
        p.banned = 0
        p.suspended_until = 0
        security.set_enabled(s, username, True)
    elif kind == "RESET_SCORES":
        for r in s.scalars(select(ScoreRun).where(ScoreRun.username == username, ScoreRun.struck == 0)).all():
            r.struck = 1
        p.progress = progress.EMPTY
        p.best_daily = 0
    record(s, admin, username, kind, reason)
    s.flush()
    return accounts.to_dto(s, p)


def record(s, admin, username, action, reason):
    reason = reason or ""
    s.add(AdminAction(id=ids.next_id(), admin=admin, username=username, action=action,
                      reason=reason[:255], created_at=clock.wall()))


def audit(s):
    out = []
    for a in s.scalars(select(AdminAction).order_by(AdminAction.created_at.desc(), AdminAction.id.asc())
                       .limit(200)).all():
        # AuditDto(id, admin, username, action, reason, createdAt)
        out.append({"id": a.id, "admin": a.admin, "username": a.username, "action": a.action,
                    "reason": a.reason, "createdAt": a.created_at})
    return out


def lift_expired(s):
    """Re-enables accounts whose suspension has run out (not bans)."""
    now = clock.now()
    for p in s.scalars(select(Profile).where(Profile.banned == 0, Profile.suspended_until > 0,
                                             Profile.suspended_until <= now)).all():
        p.suspended_until = 0
        security.set_enabled(s, p.username, True)
