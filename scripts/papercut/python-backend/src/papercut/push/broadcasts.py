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

The senders are the Java server's own -- the app kit's ``CloudPushSender``
over the backend's ``CloudPush``, ``ConsolePushSender``,
``RecordingPushSender`` and ``MisconfiguredPushSender`` -- imported under
``java.``, and ``papercut.push.provider`` picks one by the same rules:

- ``cloud``: the Codename One push service. It needs ``papercut.push.app``,
  the app's push id, and ``papercut.push.key``, a server key with the push
  scope; ``papercut.push.url`` replaces the service's address.
- ``console``: prints each notification, on a development profile only.
- ``recording``: keeps each notification for the tests to read
  (``sender().all()``), on a development profile only.

Unset, it is ``recording`` on the ``test`` profile, ``console`` on the other
development profiles and ``cloud`` otherwise. A server whose push settings
are missing still starts: it logs a configuration error at start-up and
again for every notification it could not send.
"""
from java.com.codename1.appkit.server.push import (CloudPushSender, ConsolePushSender, MisconfiguredPushSender,
                                                  RecordingPushSender)
from java.com.codename1.backend.push import CloudPush, PushNotification, PushTarget
from java.java.util import ArrayList
from sqlalchemy import select

from papercut import clock, config, ids
from papercut.domain import Broadcast, Profile
from papercut.push import push_devices
from papercut.text import required
from papercut.web import Status

PAGE = 500
NEVER = (1 << 63) - 1

_sender = []


def _missing(prefix, names_and_values):
    out = []
    for i in range(0, len(names_and_values) - 1, 2):
        if not names_and_values[i + 1].strip():
            out.append(prefix + names_and_values[i])
    return ", ".join(out)


def _choose():
    chosen = config.get("papercut.push.provider", "").strip()
    kind = chosen if chosen else ("recording" if config.profile() == "test"
                                  else "console" if config.is_development() else "cloud")
    if kind.lower() in ("console", "recording"):
        if not config.is_development():
            return MisconfiguredPushSender("papercut.push.provider=" + kind + " sends nothing and is refused on the '"
                                           + config.profile() + "' profile; set it to cloud")
        return ConsolePushSender() if kind.lower() == "console" else RecordingPushSender()
    if kind.lower() != "cloud":
        return MisconfiguredPushSender("papercut.push.provider is '" + kind
                                       + "', which is none of cloud, console or recording")
    app = config.get("papercut.push.app", "")
    key = config.get("papercut.push.key", "")
    url = config.get("papercut.push.url", "")
    missing = _missing("papercut.push.", ["app", app, "key", key])
    if missing:
        return MisconfiguredPushSender("push provider 'cloud' is not configured; set " + missing)
    try:
        push = CloudPush(app.strip(), key.strip())
        return CloudPushSender(push.withEndpoint(url.strip()) if url.strip() else push)
    except Exception as err:
        return MisconfiguredPushSender("push provider 'cloud' is misconfigured: " + str(err))


def sender():
    """The ``PushSender`` the settings pick, made once."""
    if not _sender:
        _sender.append(_choose())
    return _sender[0]


def send(s, request):
    """Sends it and records it. ``targets`` in the answer counts players
    with at least one device, not devices: that is the number an admin
    means."""
    if request is None:
        raise Status(400, "Nothing to send")
    title = required(request.get("title"), 80, "the title")
    body_text = required(request.get("body"), 255, "the message")
    days = max(0, int(request.get("days") or 0))
    seen_before = NEVER if days == 0 else clock.now() - days * clock.DAY
    bid = ids.next_id()
    targets = ArrayList()
    reached = 0
    page = 0
    while True:
        batch = s.scalars(select(Profile).where(Profile.banned == 0, Profile.last_seen < seen_before)
                          .order_by(Profile.username.asc()).limit(PAGE).offset(page * PAGE)).all()
        for p in batch:
            mine = push_devices.targets_of(s, p.username)
            if mine:
                reached += 1
                for provider, token in mine:
                    targets.add(PushTarget.of(provider, token))
        if len(batch) < PAGE:
            break
        page += 1
    created = clock.wall()
    s.add(Broadcast(id=bid, title=title, body=body_text, days=days, targets=reached, created_at=created))
    # The push goes last: it cannot be rolled back, so everything that can
    # fail is written first. The caller audits before calling this.
    s.flush()
    if not targets.isEmpty():
        sender().send(targets, PushNotification.builder().id(bid).title(title).body(body_text)
                      .collapseKey("broadcast").ttlSeconds(24 * 60 * 60).data("broadcast", bid)
                      # The app opens today's sheet from it (Notifications).
                      .data("screen", "daily").build(), None)
    # BroadcastDto(id, title, body, days, targets, createdAt)
    return {"id": bid, "title": title, "body": body_text, "days": days, "targets": reached, "createdAt": created}
