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

"""``Devices``: the devices an account is signed in on, and the public keys
each one publishes so others can start an encrypted conversation with it."""
from sqlalchemy import delete, func, select

from java.com.codename1.backend import Crypto
from java.com.codename1.backend.security.crypto import Der
from java.com.codename1.backend.security.ratelimit import InMemoryRateLimiter

from parley import b64, clock, ids, text, web
from parley.domain import Device, Envelope, OneTimePreKey, Profile
from parley.web import Status

MAX_DEVICES = 6
MAX_PREKEYS = 200
PLATFORMS = ["ios", "android", "web", "desktop", "simulator"]

# A bundle request spends one of an account's device's one-time keys; the
# limiter keeps anyone from draining them.
_limiter = [None]


def _spender():
    if _limiter[0] is None:
        _limiter[0] = InMemoryRateLimiter(30, 3600)
    return _limiter[0]


def reset_for_tests():
    _limiter[0] = None


def register(s, username, req):
    if req is None:
        raise Status(400, "Tell us about the device")
    from parley.account import accounts
    if accounts.hold(s, username) == 0:
        raise Status(404, "No such account")
    held = s.scalar(select(func.count()).select_from(Device).where(Device.username == username))
    if held >= MAX_DEVICES:
        raise Status(409, "That account has %d devices. Unlink one first" % MAX_DEVICES)
    identity = _key(web.string(req, "identityKey"), "the identity key")
    signed_ = _signed(identity, req.get("signedPreKey"))
    now = clock.wall()
    row = Device(id=ids.next_id(), username=username,
                 name=text.required(web.string(req, "name"), 120, "the device's name"),
                 platform=text.one_of(web.string(req, "platform"), PLATFORMS, "simulator", "the platform"),
                 identity_key=identity,
                 signed_pre_key_id=_int(signed_[0]), signed_pre_key=signed_[1],
                 signed_pre_key_signature=signed_[2], created_at=now, last_seen_at=now)
    s.add(row)
    s.flush()
    _store(s, row, req.get("oneTimePreKeys"))
    return to_dto(row)


def list_(s, username):
    rows = s.scalars(select(Device).where(Device.username == username)
                     .order_by(Device.created_at.asc(), Device.id.asc())).all()
    return [to_dto(r) for r in rows]


def unlink(s, username, id_):
    row = owned(s, username, id_)
    out = to_dto(row)
    s.execute(delete(OneTimePreKey).where(OneTimePreKey.device_id == id_))
    s.execute(delete(Envelope).where(Envelope.recipient_device == id_))
    s.delete(row)
    s.flush()
    return out


def upload(s, username, id_, req):
    row = owned(s, username, id_)
    if req is None:
        raise Status(400, "No keys")
    given = req.get("signedPreKey")
    if given is not None:
        signed_ = _signed(row.identity_key, given)
        row.signed_pre_key_id = _int(signed_[0])
        row.signed_pre_key = signed_[1]
        row.signed_pre_key_signature = signed_[2]
    _store(s, row, req.get("oneTimePreKeys"))
    s.flush()
    return {"remaining": remaining(s, id_)}


def count(s, username, id_):
    owned(s, username, id_)
    return {"remaining": remaining(s, id_)}


def remaining(s, device_id):
    return int(s.scalar(select(func.count()).select_from(OneTimePreKey).where(OneTimePreKey.device_id == device_id)))


def bundles(s, username):
    rows = s.scalars(select(Device).where(Device.username == username)
                     .order_by(Device.created_at.asc(), Device.id.asc())).all()
    if not rows and s.get(Profile, username) is None:
        raise Status(404, "No such account")
    return [_bundle(s, r) for r in rows]


def bundle(s, username, device):
    row = None if device is None else s.get(Device, device)
    if row is None or row.username != username:
        raise Status(404, "No such device")
    return _bundle(s, row)


def owns(s, username, device):
    row = None if device is None else s.get(Device, device)
    return row is not None and row.username == username


def seen(s, username, device):
    row = None if device is None else s.get(Device, device)
    if row is None or row.username != username:
        return
    now = clock.wall()
    row.last_seen_at = now
    profile = s.get(Profile, username)
    if profile is not None:
        profile.last_seen_at = now
    s.flush()


def owned(s, username, id_):
    row = None if id_ is None else s.get(Device, id_)
    if row is None or row.username != username:
        raise Status(404, "No such device")
    return row


def of_users(s, usernames):
    """The ids of every device the given accounts have."""
    if not usernames:
        return []
    return [(d.username, d.id) for d in s.scalars(select(Device).where(Device.username.in_(list(usernames)))
                                                  .order_by(Device.id.asc())).all()]


def to_dto(row):
    return {"id": row.id, "name": row.name, "platform": row.platform, "createdAt": row.created_at,
            "lastSeenAt": row.last_seen_at}


# ------------------------------------------------------------ keys

def _bundle(s, device):
    one = None
    if _spender().tryAcquire(device.id):
        for _ in range(8):
            first = s.scalars(select(OneTimePreKey).where(OneTimePreKey.device_id == device.id)
                              .order_by(OneTimePreKey.key_id.asc()).limit(1)).first()
            if first is None:
                break
            if _claim(s, first):
                one = {"id": first.key_id, "publicKey": first.public_key}
                break
    return {"username": device.username, "deviceId": device.id, "identityKey": device.identity_key,
            "signedPreKey": {"id": device.signed_pre_key_id, "publicKey": device.signed_pre_key,
                             "signature": device.signed_pre_key_signature},
            "oneTimePreKey": one}


def _claim(s, key):
    """Spends a one-time key: only the request whose delete removes the row
    gets it."""
    taken = s.execute(delete(OneTimePreKey).where(OneTimePreKey.id == key.id)).rowcount
    s.expire(key)
    return taken == 1


def _store(s, device, keys):
    if keys is None:
        return
    held = remaining(s, device.id)
    if held + len(keys) > MAX_PREKEYS:
        raise Status(400, "A device holds at most %d one-time keys" % MAX_PREKEYS)
    for each in keys:
        if each is None:
            raise Status(400, "An empty key")
        key_id = _int(each.get("id"))
        id_ = "%s:%d" % (device.id, key_id)
        if s.get(OneTimePreKey, id_) is not None:
            raise Status(409, "Key %d was uploaded already" % key_id)
        s.add(OneTimePreKey(id=id_, device_id=device.id, key_id=key_id,
                            public_key=_key(web.string(each, "publicKey"), "a one-time key")))
        s.flush()


def _signed(identity, given):
    """The ``(id, public key, signature)`` of a signed prekey, checked to be
    signed by the identity key."""
    if given is None:
        raise Status(400, "A device needs a signed prekey")
    key = _key(web.string(given, "publicKey"), "the signed prekey")
    signature = b64.decode(web.string(given, "signature") or "")
    ok = False
    if signature is not None and len(signature) <= 80:
        try:
            ok = bool(Crypto.verify("ES256", b64.decode(identity), b64.decode(key), signature))
        except Exception:
            ok = False
    if not ok:
        raise Status(400, "The signed prekey is not signed by the identity key")
    return (_int(given.get("id")), key, b64.encode(signature))


def _key(value, what):
    der = None if value is None else b64.decode(value)
    if der is None or len(der) > 120:
        raise Status(400, "That is not a key: " + what)
    try:
        curve = str(Der.ecCurve(der))
    except Exception:
        raise Status(400, "That is not a key: " + what)
    if curve != "P-256":
        raise Status(400, "Keys are P-256: " + what)
    return b64.encode(der)


def _int(value):
    if isinstance(value, bool) or not isinstance(value, (int, float)):
        return 0
    return int(value)
