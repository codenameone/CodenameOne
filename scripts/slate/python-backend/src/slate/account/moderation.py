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

"""``Moderation``: the record of what an owner did to an account."""
from sqlalchemy import delete, func, select

from slate import clock, ids
from slate.domain import ModerationEvent

FLAG = "flag"
UNFLAG = "unflag"
BLOCK = "block"
UNBLOCK = "unblock"
APPROVE = "approve"
REJECT = "reject"
ROLES = "roles"
LISTED = "listed"
CANCEL_ORDER = "cancel_order"


def record(s, username, by, action, reason, at=None):
    if at is None:
        # Two changes made in the same millisecond -- a block and the flag
        # that came with it -- would otherwise be listed in either order. The
        # later one is stamped after the one before it.
        newest = s.scalar(select(func.max(ModerationEvent.created_at)).where(ModerationEvent.username == username))
        now = clock.wall()
        after = 0 if newest is None else newest + 1
        at = after if after > now else now
    why = "" if reason is None else reason.strip()
    s.add(ModerationEvent(id=ids.next_id(), username=username, created_at=at, actor=by, action=action,
                          reason=why[:255]))
    s.flush()


def events(s, username):
    rows = s.scalars(select(ModerationEvent).where(ModerationEvent.username == username)
                     .order_by(ModerationEvent.created_at.desc(), ModerationEvent.id.asc()).limit(100))
    return [{"at": r.created_at, "by": r.actor, "action": r.action, "reason": r.reason} for r in rows]


def forget(s, username):
    s.execute(delete(ModerationEvent).where(ModerationEvent.username == username))
