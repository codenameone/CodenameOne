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
"""``Moderation``: what an admin can do to a player, and the audit log that
records it.

Every action is written to ``admin_action`` in the same transaction as the
change itself, so the log cannot miss one.
"""
from sqlalchemy import select

from skirmish import clock, ids
from skirmish.account import accounts
from skirmish.domain import AdminAction, Profile
from skirmish.game import rooms
from skirmish.shop import catalog
from skirmish.text import one_of, required
from skirmish.web import Status

WARN = "WARN"
MUTE = "MUTE"
UNMUTE = "UNMUTE"
SUSPEND = "SUSPEND"
BAN = "BAN"
UNBAN = "UNBAN"
RESET_TROPHIES = "RESET_TROPHIES"
REVOKE_ITEMS = "REVOKE_ITEMS"
ACTIONS = (WARN, MUTE, UNMUTE, SUSPEND, BAN, UNBAN, RESET_TROPHIES, REVOKE_ITEMS)


def act(s, admin, username, request):
    if request is None:
        raise Status(400, "Choose an action")
    action = one_of(request.get("action"), ACTIONS, "", "the action")
    if len(action) == 0:
        raise Status(400, "Choose an action")
    if admin == username and action != WARN:
        raise Status(400, "Not on your own account")
    reason = required(request.get("reason"), 255, "the reason")
    days = request.get("days")
    closes = apply(s, admin, username, action, reason, 0 if days is None else int(days))
    if closes:
        rooms.kick(username)
    return accounts.describe(s, username)


def apply(s, admin, username, action, reason, days):
    accounts.hold(s, username)
    p = s.get(Profile, username)
    closes = False
    if action == MUTE or action == UNMUTE:
        p.muted = 1 if action == MUTE else 0
    elif action == SUSPEND:
        if days < 1 or days > 365:
            raise Status(400, "Suspend for 1 to 365 days")
        p.suspended_until = clock.wall() + days * clock.DAY
        accounts.set_enabled(s, username, False)
        closes = True
    elif action == BAN:
        p.banned = 1
        accounts.set_enabled(s, username, False)
        closes = True
    elif action == UNBAN:
        p.banned = 0
        p.suspended_until = 0
        accounts.set_enabled(s, username, True)
    elif action == RESET_TROPHIES:
        p.trophies = 0
    elif action == REVOKE_ITEMS:
        p.owned = catalog.DEFAULT_ARENA + "," + catalog.DEFAULT_EMOTES
        p.arena = catalog.DEFAULT_ARENA
    s.add(AdminAction(id=ids.next_id(), admin=admin, username=username,
                      action=SUSPEND + " " + str(days) + "d" if action == SUSPEND else action, reason=reason,
                      created_at=clock.wall()))
    s.flush()
    return closes


def lift_expired(s):
    """Lifts suspensions that have run their course (every minute)."""
    lift(s, clock.now())


def lift(s, now):
    lifted = 0
    # Only the suspensions that have run out, not every account, every minute.
    for p in s.scalars(select(Profile).where(Profile.banned == 0, Profile.suspended_until > 0,
                                             Profile.suspended_until <= now)).all():
        p.suspended_until = 0
        accounts.set_enabled(s, p.username, True)
        lifted += 1
    s.flush()
    return lifted


def newest(s):
    return _dtos(s.scalars(select(AdminAction).order_by(AdminAction.created_at.desc(), AdminAction.id.asc())
                           .limit(200)).all())


def of(s, username):
    return _dtos(s.scalars(select(AdminAction).where(AdminAction.username == username)
                           .order_by(AdminAction.created_at.desc(), AdminAction.id.asc()).limit(50)).all())


def _dtos(rows):
    return [{"id": a.id, "admin": a.admin, "username": a.username, "action": a.action, "reason": a.reason,
             "createdAt": a.created_at} for a in rows]
