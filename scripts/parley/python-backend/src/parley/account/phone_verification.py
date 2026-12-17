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

"""``PhoneVerification``: a code sent by text message, to prove a number."""
import hmac
import secrets
import sys

from sqlalchemy import update

from parley import clock, config, ids, services
from parley.account import accounts
from parley.domain import PhoneCode
from parley.web import Status

CODE_SECONDS = 300
MAX_ATTEMPTS = 5
RESEND_SECONDS = 30


def start(s, username):
    user = accounts.describe(s, username)
    code = _new_code()
    code_hash = _hash(username, code)
    try:
        _store(s, username, code_hash, clock.wall())
        s.commit()
    except Exception:
        s.rollback()
        raise
    try:
        services.sms().send(user["phone"], "Your Parley code is " + code)
    except IOError as failed:
        sys.stderr.write("could not send a verification code: %s\n" % failed)
        _discard(s, username, code_hash)
        s.commit()
        raise Status(503, "We could not send the code. Try again shortly")
    # Only a server that cannot send a text message, and only on a development
    # profile, tells the app what the code was. Both halves matter: a
    # production server whose SMS settings were forgotten must fail to verify
    # anyone, not verify everyone.
    demo = code if (not services.sms().delivers() and config.is_development()) else None
    return {"expiresInSeconds": CODE_SECONDS, "demoCode": demo}


def _store(s, username, code_hash, now):
    # Before the code is read: two requests for one account take turns, so the
    # second finds the code the first just stored and is told to wait.
    accounts.hold(s, username)
    pending = s.get(PhoneCode, username)
    if pending is not None:
        s.refresh(pending)
    if pending is not None and now - pending.sent_at < RESEND_SECONDS * 1000:
        raise Status(429, "Wait a moment before asking for another code")
    first = pending is None
    if first:
        pending = PhoneCode(username=username, previous_hash="", previous_expires_at=0, previous_attempts=0)
    elif pending.expires_at >= now and pending.attempts < MAX_ATTEMPTS:
        # With the guesses it has used: asking for another code must not buy
        # the old one a fresh set.
        pending.previous_hash = pending.code_hash
        pending.previous_expires_at = pending.expires_at
        pending.previous_attempts = pending.attempts
    else:
        pending.previous_hash = ""
        pending.previous_expires_at = 0
        pending.previous_attempts = 0
    pending.code_hash = code_hash
    pending.expires_at = now + CODE_SECONDS * 1000
    pending.attempts = 0
    pending.sent_at = now
    if first:
        s.add(pending)
    s.flush()


def _discard(s, username, code_hash):
    # The hold _store takes, before the row is read: a resend storing its code
    # meanwhile commits first, and this then finds that code and leaves it.
    accounts.hold(s, username)
    pending = s.get(PhoneCode, username)
    if pending is not None:
        s.refresh(pending)
    if pending is None or code_hash != pending.code_hash:
        return
    if len(pending.previous_hash) == 0 or pending.previous_expires_at < clock.wall():
        s.delete(pending)
        s.flush()
        return
    pending.code_hash = pending.previous_hash
    pending.expires_at = pending.previous_expires_at
    pending.attempts = pending.previous_attempts
    pending.previous_hash = ""
    pending.previous_expires_at = 0
    pending.previous_attempts = 0
    pending.sent_at = 0
    s.flush()


def verify(s, username, code):
    try:
        ok = _guess(s, username, code)
        s.commit()
    except Exception:
        s.rollback()
        raise
    if not ok:
        raise Status(400, "That is not the code we sent")
    return accounts.describe(s, username)


def _guess(s, username, code):
    # The hold _store and _discard take, and in the same order as a closure,
    # which holds the profile and then deletes the code.
    accounts.hold(s, username)
    pending = s.get(PhoneCode, username)
    if pending is not None:
        s.refresh(pending)
    if pending is None or pending.expires_at < clock.wall():
        raise Status(400, "That code has expired. Ask for a new one")
    if pending.attempts >= MAX_ATTEMPTS:
        raise Status(429, "Too many wrong codes. Ask for a new one")
    expected = pending.code_hash
    previous_hash = pending.previous_hash
    previous_expires = pending.previous_expires_at
    # Taken before the comparison, and by the database, which also holds the
    # limit. And only of the code read above: one sent meanwhile is not this one.
    taken = s.execute(update(PhoneCode).where(PhoneCode.username == username, PhoneCode.code_hash == expected,
                                              PhoneCode.attempts < MAX_ATTEMPTS)
                      .values(attempts=PhoneCode.attempts + 1,
                              previous_attempts=PhoneCode.previous_attempts + 1)).rowcount
    if taken != 1:
        raise Status(429, "Too many wrong codes. Ask for a new one")
    s.expire_all()
    counted = s.get(PhoneCode, username)
    typed = "" if code is None else code.strip()
    given = _hash(username, typed).encode("utf-8")
    # Both compared every time, so the answer takes as long either way.
    # previous_attempts already includes every guess made since the resend,
    # so the code before keeps a budget of five.
    current = hmac.compare_digest(given, expected.encode("utf-8"))
    previous = (hmac.compare_digest(given, previous_hash.encode("utf-8")) and len(previous_hash) > 0
                and not previous_expires < clock.wall() and counted is not None
                and counted.previous_attempts <= MAX_ATTEMPTS)
    if not current and not previous:
        return False
    row = s.get(PhoneCode, username)
    if row is not None:
        s.delete(row)
        s.flush()
    accounts.mark_phone_verified(s, username)
    s.flush()
    return True


def _new_code():
    while True:
        value = secrets.randbits(31)
        if value < 2147000000:
            return str(1000000 + value % 1000000)[1:]


def _hash(username, code):
    return ids.sha256(username + ":" + code)
