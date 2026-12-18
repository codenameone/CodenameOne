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
"""``PushDevices``: the devices that get an account's push notifications,
at most ``MAX_PER_ACCOUNT``; registering another drops the oldest.

A token registered by a second account moves to it: the phone belongs to
whoever signed in on it last. The Java class holds the profile row before
it reads anything, to settle two races between a registration and closing
the account; ``db.hold`` is the same no-op update, and a closed account's
registration is refused with the same 404.
"""
from sqlalchemy import delete, select

from parley import clock, db, ids
from parley.domain import Profile, PushDevice
from parley.text import optional, required
from parley.web import Status

MAX_PER_ACCOUNT = 8
# The platform a PushKit token is registered under.
VOIP = "ios-voip"

# ``PushTarget.of``: the provider names the push service knows, spelled one way.
_PROVIDERS = {"fcm": "fcm", "gcm": "fcm", "apns": "apns", "ios": "apns", "huawei": "huawei", "hms": "huawei",
              "wns": "wns", "web": "web"}


def _target(device):
    """The device as a target of the push service: the canonical provider
    and the token."""
    if device is None:
        raise Status(400, "Tell us the device")
    token = required(device.get("token"), 1024, "the device's token")
    provider = required(device.get("provider"), 16, "the push provider")
    canonical = _PROVIDERS.get(provider.lower())
    if canonical is None:
        raise Status(400, 'Unknown push provider "%s"; expected fcm, apns, huawei, wns or web' % provider)
    return canonical, token


def _key(provider, token):
    return ids.sha256(provider + ":" + token)


def register(s, username, device):
    provider, token = _target(device)
    key = _key(provider, token)
    now = clock.wall()
    if db.hold(s, Profile, username) == 0:
        raise Status(404, "No such account")
    platform = optional(device.get("platform"), 32, "the platform")
    row = s.get(PushDevice, key)
    if row is None or row.username != username:
        _make_room(s, username)
    if row is None:
        row = PushDevice(id=key, provider=provider, token=token)
        s.add(row)
    row.username = username
    row.platform = platform
    row.updated_at = now
    return {"provider": provider, "token": token, "platform": row.platform}


def _make_room(s, username):
    """Removes ``username``'s devices heard from longest ago until one more
    fits under ``MAX_PER_ACCOUNT``."""
    held = list(s.scalars(select(PushDevice).where(PushDevice.username == username)).all())
    while len(held) >= MAX_PER_ACCOUNT:
        oldest = held[0]
        for each in held:
            if each.updated_at < oldest.updated_at:
                oldest = each
        s.delete(oldest)
        held.remove(oldest)
    s.flush()


def unregister(s, username, device):
    """Forgets a device, if it is this account's; somebody else's is left
    alone."""
    provider, token = _target(device)
    s.execute(delete(PushDevice).where(PushDevice.id == _key(provider, token), PushDevice.username == username))
    return {"provider": provider, "token": token, "platform": ""}


def targets_of(s, username, voip=False):
    """Where to reach ``username``: ``(provider, token)`` of every device
    they registered, the ordinary ones or, with ``voip``, the iOS PushKit
    tokens (platform ``VOIP``). A VoIP push must ring, and an ordinary one
    must not be sent to a PushKit token, so the two are never mixed."""
    if not username:
        return []
    return [(d.provider, d.token) for d in s.scalars(select(PushDevice).where(PushDevice.username == username))
            .all() if (d.platform == VOIP) == voip]


def voip_targets(s, username):
    return targets_of(s, username, True)
