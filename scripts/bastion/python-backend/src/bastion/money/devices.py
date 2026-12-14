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
"""``Devices`` and ``RequestSigning``: the keys a customer's devices sign
money-moving requests with, and the check of a ``Bastion-Signature``.

A device is registered only from a fresh sign-in made with a second
factor; whether it is trusted (attested and not rooted) is the
``IntegrityVerifier``'s verdict. A signature covers the method, the
target, the SHA-256 of the body, the Idempotency-Key, a nonce and a time
within two minutes; a nonce is remembered per device until it could no
longer be accepted, so a captured request cannot be replayed.
"""
import base64

from flask import request
from sqlalchemy import delete, select, text

from java.com.codename1.backend import Crypto
from java.com.codename1.backend.security.crypto import Der
from java.com.codenameone.examples.bastion.api import SignedRequest

from bastion import clock, config, ids, security
from bastion.audit import audit
from bastion.domain import Device, UsedNonce

MAX_DEVICES = 10
HEADER = "Bastion-Signature"
SKEW_MILLIS = 120000


def decode(value):
    if value is None:
        return None
    try:
        for c in value:
            if not (c.isascii() and (c.isalnum() or c in "-_=")):
                return None
        return base64.urlsafe_b64decode(value + "=" * (-len(value) % 4))
    except (ValueError, TypeError):
        return None


def simulated_for_profile(development):
    """``SimulatedIntegrityVerifier.forProfile``: the verifier that trusts the
    device's own claims, on a development profile only."""
    if not development:
        raise RuntimeError("SimulatedIntegrityVerifier trusts the device's own claims and runs only on a "
                           "development profile. Declare an IntegrityVerifier that verifies Play Integrity / "
                           "App Attest server side.")
    return _simulated


def _simulated(platform, token, rooted, attested):
    has_token = token is not None and len(token) > 0
    return bool(attested) and has_token and not rooted, bool(rooted)


def check_configuration():
    """``MoneyConfig.integrityVerifier`` at start-up: the simulated verifier
    stands behind App Attest too (for Android), so production refuses to
    start without a real one, as the Java server does."""
    simulated_for_profile(config.is_development())


def _verdict(platform, token, nonce, rooted, attested):
    """``IntegrityVerifier.verify``: the simulated verifier on the dev and
    test profiles; App Attest, anchored at Apple's root, for iOS when
    ``bastion.appattest.app-id`` is set. The nonce is the device's public
    key, so an attestation binds the key it was made for."""
    simulated = simulated_for_profile(config.is_development())
    app_id = (config.get("bastion.appattest.app-id") or "").strip()
    if not app_id:
        return simulated(platform, token, rooted, attested)
    from bastion.money import app_attest
    production = str(config.get("bastion.appattest.production") or "false").strip().lower() == "true"
    return app_attest.verifier(app_id, production, simulated).verify(platform, token, nonce, rooted, attested)


def trusted(device):
    return device is not None and bool(device.attested) and not device.rooted and not device.revoked


def dto(d):
    """``DeviceDto``."""
    return {"id": d.id, "platform": d.platform, "rooted": bool(d.rooted), "attested": bool(d.attested),
            "trusted": trusted(d), "createdAt": d.created_at}


def _amr_text(how):
    return "[" + ", ".join(how) + "]"


def register(s, owner, req):
    if req is None or req.get("publicKey") is None:
        raise ids.refused(400, "send-device-public-key", "Send the device's public key")
    fresh = int(str(config.get("bastion.device.fresh-minutes")).strip()) * 60
    at = security.auth_time()
    age = clock.wall() // 1000 - at
    if at < 0 or age > fresh or age < -60:
        audit.append_now(s, owner, "DEVICE_REFUSED", owner, "sign-in not fresh")
        raise ids.refused(403, "sign-again-add-device-sign",
                          "Sign in again to add a device: the sign-in must be a few minutes old")
    how = security.auth_methods()
    if not ("mfa" in how or "otp" in how or "hwk" in how):
        audit.append_now(s, owner, "DEVICE_REFUSED", owner, "no second factor, amr " + _amr_text(how))
        raise ids.refused(403, "second-factor-add-device",
                          "Set up an authenticator app or a passkey, then sign in with it to add a device")
    if not ("mfa" in how or "otp" in how or ("hwk" in how and "user" in how)):
        security.recheck(s, owner, req.get("password"), "DEVICE_REFUSED", "enter-password-add-device-turn",
                         "Enter your password to add a device, or turn on an authenticator app")
    key = decode(req.get("publicKey"))
    try:
        ok = key is not None and str(Der.publicKeyType(key)) == "EC" and str(Der.ecCurve(key)) == "P-256"
    except Exception:
        ok = False
    if not ok:
        raise ids.refused(400, "key-ec-p-256-public", "The key must be an EC P-256 public key")
    s.execute(text("UPDATE profile SET created_at = created_at WHERE username = :u"), {"u": owner})
    live = sum(1 for d in _of(s, owner) if not d.revoked)
    if live >= MAX_DEVICES:
        raise ids.refused(409, "remove-device-before-adding-another", "Remove a device before adding another")
    platform = (req.get("platform") or "")[:20]
    attested, rooted = _verdict(platform, req.get("integrityToken"), req.get("publicKey"), bool(req.get("rooted")),
                                bool(req.get("attested")))
    d = Device(id=ids.next_id(), owner=owner, public_key=req.get("publicKey"), platform=platform,
               rooted=1 if rooted else 0, attested=1 if attested else 0, revoked=0, created_at=clock.wall())
    s.add(d)
    s.flush()
    audit.append(s, owner, "DEVICE_REGISTERED", d.id,
                 platform + (" trusted" if trusted(d) else " untrusted") + (" rooted" if d.rooted else "")
                 + (" attested" if d.attested else "") + " amr " + _amr_text(how))
    return dto(d)


def _of(s, owner):
    return list(s.scalars(select(Device).where(Device.owner == owner).order_by(Device.created_at, Device.id)))


def list_of(s, owner):
    return [dto(d) for d in _of(s, owner) if not d.revoked]


def recheck(s, owner, password):
    security.recheck(s, owner, password, "DEVICE_REVOKE_REFUSED", "sign-or-enter-password-revoke",
                     "Approve this on another device, or enter your password")


def revoke(s, owner, device_id):
    d = None if device_id is None else s.get(Device, device_id)
    if d is None or d.owner != owner or s.execute(
            text("UPDATE device SET revoked = 1 WHERE id = :i AND owner = :o"),
            {"i": device_id, "o": owner}).rowcount != 1:
        raise ids.refused(404, "no-such-device", "No such device")
    s.expire_all()
    d = s.get(Device, device_id)
    audit.append(s, owner, "DEVICE_REVOKED", device_id, d.platform)
    return dto(d)


def live(s, owner, device_id):
    d = None if device_id is None else s.get(Device, device_id)
    if d is None or d.revoked or d.owner != owner:
        return None
    return d


def customer():
    from flask import g
    if not security.has_role(ids.CUSTOMER):
        raise ids.refused(403, "customers-hold-accounts", "Only customers hold accounts")
    return g.username


# -- RequestSigning

def present():
    return bool(request.headers.get(HEADER))


def _field(header, name):
    v = SignedRequest.field(header, name)
    return None if v is None else str(v)


def _target():
    t = request.full_path if request.query_string else request.path
    return t


def require(s, owner):
    """The device that signed this request, or a 403 (audited) naming why
    there is none."""
    why = _check(s, owner)
    if why is not None:
        audit.append_now(s, owner, "SIGNATURE_REFUSED", request.method + " " + _target(), why)
        raise ids.refused(403, "needs-device-signature", "This needs a signature from your device: {0}", why)
    return live(s, owner, _field(request.headers.get(HEADER), "device"))


def _check(s, owner):
    header = request.headers.get(HEADER)
    if not header:
        return "missing"
    if not header.startswith("v1;"):
        return "unknown scheme"
    device_id = _field(header, "device")
    ts = _field(header, "ts")
    nonce = _field(header, "nonce")
    sig = _field(header, "sig")
    if device_id is None or ts is None or nonce is None or sig is None:
        return "malformed"
    device = live(s, owner, device_id)
    if device is None:
        return "unknown device"
    try:
        at = int(ts)
        if at > ids.LONG_MAX or at < ids.LONG_MIN or not ts.lstrip("-").isdigit():
            return "malformed"
    except ValueError:
        return "malformed"
    now = clock.wall()
    if at < now - SKEW_MILLIS or at > now + SKEW_MILLIS:
        return "clock skew"
    if not SignedRequest.nonceShaped(nonce):
        return "malformed"
    signature = decode(sig)
    key = decode(device.public_key)
    if signature is None or len(signature) != 64 or key is None:
        return "bad signature"
    body = request.get_data(cache=True) or b""
    signed = str(SignedRequest.canonical(request.method, _target(), Crypto.sha256(body),
                                         request.headers.get("Idempotency-Key"), nonce, at))
    try:
        valid = bool(Crypto.verify("ES256", key, signed.encode("utf-8"), Der.ecdsaJoseToDer(signature)))
    except Exception:
        valid = False
    if not valid:
        return "bad signature"
    nonce_id = ids.sha256(device_id + "|" + nonce)
    if s.get(UsedNonce, nonce_id) is not None:
        return "replayed"
    s.execute(delete(UsedNonce).where(UsedNonce.expires_at < now))
    s.add(UsedNonce(id=nonce_id, expires_at=at + SKEW_MILLIS + 1000))
    # Remembered in a transaction of its own, as the Java server does: a
    # request refused after this point still spent its nonce.
    s.commit()
    return None


def purge_expired(s):
    s.execute(delete(UsedNonce).where(UsedNonce.expires_at < clock.wall()))
