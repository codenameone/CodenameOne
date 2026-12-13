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
"""``Broadcasts`` and ``Services.pushSender``: a push message to every
player, or to those not seen for some days.

``ledge.push.provider`` picks the sender as in the Java server:
``recording`` (test; ``SENT`` holds what was sent), ``console`` (dev;
printed) or ``cloud``. ``cloud`` -- Codename One's push service -- is not
ported yet: it is recorded as unavailable and nothing is sent, as the Java
server does when the provider is misconfigured.
"""
import sys

from sqlalchemy import select

from ledge import clock, config, ids
from ledge.domain import Broadcast, Profile
from ledge.push import push_devices
from ledge.text import required
from ledge.web import Status

PAGE = 500
NEVER = (1 << 63) - 1

SENT = []


def _send(targets, notification):
    chosen = config.get("ledge.push.provider", "").strip()
    kind = chosen if chosen else ("recording" if config.profile() == "test"
                                  else "console" if config.is_development() else "cloud")
    if kind.lower() in ("console", "recording") and config.is_development():
        if kind.lower() == "console":
            print("[push] %s to %d device(s)" % (notification, len(targets)))
        else:
            SENT.append((list(targets), dict(notification)))
        return
    sys.stderr.write("[config] ledge.push.provider=%s cannot send from the Python server\n" % kind)


def send(s, request):
    if request is None:
        raise Status(400, "Nothing to send")
    title = required(request.get("title"), 80, "the title")
    body_text = required(request.get("body"), 255, "the message")
    days = max(0, int(request.get("days") or 0))
    seen_before = NEVER if days == 0 else clock.now() - days * clock.DAY
    bid = ids.next_id()
    targets = []
    reached = 0
    page = 0
    while True:
        batch = s.scalars(select(Profile).where(Profile.banned == 0, Profile.last_seen < seen_before)
                          .order_by(Profile.username.asc()).limit(PAGE).offset(page * PAGE)).all()
        for p in batch:
            mine = push_devices.targets_of(s, p.username)
            if mine:
                reached += 1
                targets.extend(mine)
        if len(batch) < PAGE:
            break
        page += 1
    created = clock.wall()
    s.add(Broadcast(id=bid, title=title, body=body_text, days=days, targets=reached, created_at=created))
    if targets:
        _send(targets, {"id": bid, "title": title, "body": body_text, "collapseKey": "broadcast",
                        "ttlSeconds": 86400, "broadcast": bid, "screen": "daily"})
    # BroadcastDto(id, title, body, days, targets, createdAt)
    return {"id": bid, "title": title, "body": body_text, "days": days, "targets": reached, "createdAt": created}
