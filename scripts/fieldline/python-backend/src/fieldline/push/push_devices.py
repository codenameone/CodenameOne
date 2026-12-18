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
at most ``MAX_PER_ACCOUNT``; registering another drops the oldest."""
from sqlalchemy import delete, select

from fieldline import clock, ids
from fieldline.domain import Profile, PushDevice
from fieldline.text import optional, required
from fieldline.web import Status

MAX_PER_ACCOUNT = 8

_PROVIDERS = {"fcm": "fcm", "gcm": "fcm", "apns": "apns", "ios": "apns", "huawei": "huawei", "hms": "huawei",
              "wns": "wns", "web": "web"}


def _target(device):
    """``PushTarget.of``: the canonical provider and the token."""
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
    if s.get(Profile, username) is None:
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
    # PushDeviceDto(provider, token, platform)
    return {"provider": provider, "token": token, "platform": row.platform}


def _make_room(s, username):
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
    provider, token = _target(device)
    s.execute(delete(PushDevice).where(PushDevice.id == _key(provider, token), PushDevice.username == username))
    return {"provider": provider, "token": token, "platform": ""}


def targets_of(s, username):
    if not username:
        return []
    return [(d.provider, d.token) for d in s.scalars(select(PushDevice).where(PushDevice.username == username))
            .all()]
