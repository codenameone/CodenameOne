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
"""``TotpService`` and ``RecoveryCodeService`` of the Codename One backend,
over this server's own tables.

The codes themselves are the backend's: ``com.codename1.security.Otp`` and
``Base32`` (shared by the client and the backend), imported under ``java.``.
What is kept the same as the backend: a code is exactly six digits (spaces
ignored), accepted one step either side of now, and a step whose code was
accepted once is spent -- the update that records it changes a row only
when the step is newer, and that count is the decision. Recovery codes are
ten of ``xxxxx-xxxxx`` from a 31-letter alphabet, stored hashed and spent by
a delete whose count is the decision.
"""
import secrets

from sqlalchemy import delete, func, select, text

from java.com.codename1.security import Base32, Otp

from bastion import clock, ids
from bastion.domain import RecoveryCode, TotpRow

ISSUER = "Bastion"
DIGITS = 6
PERIOD = 30
TOLERANCE = 1
ALPHABET = "abcdefghjkmnpqrstuvwxyz23456789"
COUNT = 10


def _bytes(data):
    return bytes([b & 0xff for b in data])


class Totp:
    @staticmethod
    def begin(s, username):
        """``beginEnrollment``: a fresh secret, not yet confirmed; answers
        ``(secret in Base32, otpauth URI)``."""
        secret = secrets.token_bytes(20)
        s.execute(delete(TotpRow).where(TotpRow.username == username))
        s.add(TotpRow(username=username, secret=str(Base32.encode(secret)), confirmed=0, last_used_step=-1,
                      created_at=clock.wall()))
        s.flush()
        return str(Base32.encode(secret)), str(Otp.otpauthUri(ISSUER, username, secret, DIGITS, PERIOD, "SHA1"))

    @staticmethod
    def _row(s, username):
        return s.get(TotpRow, username)

    @staticmethod
    def enabled(s, username):
        row = Totp._row(s, username)
        return row is not None and bool(row.confirmed)

    @staticmethod
    def secret(s, username):
        row = Totp._row(s, username)
        return None if row is None else _bytes(Base32.decode(row.secret))

    @staticmethod
    def code_at(secret, millis):
        return str(Otp.totp(secret, millis, PERIOD, DIGITS, "SHA1"))

    @staticmethod
    def current(s, username):
        secret = Totp.secret(s, username)
        return None if secret is None else Totp.code_at(secret, clock.wall())

    @staticmethod
    def _matching_step(secret, code):
        digits = _normalize(code)
        if digits is None:
            return -1
        current = (clock.wall() // 1000) // PERIOD
        matched = -1
        for step in range(current - TOLERANCE, current + TOLERANCE + 1):
            if step < 0:
                continue
            expected = Totp.code_at(secret, step * PERIOD * 1000)
            if secrets.compare_digest(digits, expected) and matched < 0:
                matched = step
        return matched

    @staticmethod
    def confirm(s, username, code):
        row = Totp._row(s, username)
        if row is None or row.confirmed:
            return False
        step = Totp._matching_step(_bytes(Base32.decode(row.secret)), code)
        if step < 0:
            return False
        done = s.execute(text("UPDATE mfa_totp SET confirmed = 1, last_used_step = :st WHERE username = :u "
                              "AND confirmed = 0 AND secret = :sec"),
                         {"st": step, "u": username, "sec": row.secret}).rowcount == 1
        s.expire_all()
        return done

    @staticmethod
    def verify(s, username, code):
        row = Totp._row(s, username)
        if row is None or not row.confirmed:
            return False
        step = Totp._matching_step(_bytes(Base32.decode(row.secret)), code)
        if step < 0:
            return False
        done = s.execute(text("UPDATE mfa_totp SET last_used_step = :st WHERE username = :u "
                              "AND last_used_step < :st2 AND secret = :sec"),
                         {"st": step, "st2": step, "u": username, "sec": row.secret}).rowcount == 1
        s.expire_all()
        return done

    @staticmethod
    def confirm_directly(s, username, secret_base32):
        """Stores a confirmed secret: the demo staff accounts'."""
        s.execute(delete(TotpRow).where(TotpRow.username == username))
        s.add(TotpRow(username=username, secret=secret_base32, confirmed=1, last_used_step=-1,
                      created_at=clock.wall()))
        s.flush()


def _normalize(code):
    if code is None:
        return None
    out = []
    for c in code:
        if c == " ":
            continue
        if c < "0" or c > "9" or len(out) == DIGITS:
            return None
        out.append(c)
    return "".join(out) if len(out) == DIGITS else None


def _normalize_recovery(code):
    if code is None:
        return None
    out = []
    for c in code:
        if c in "- ":
            continue
        if "A" <= c <= "Z":
            c = chr(ord(c) + 32)
        if len(out) == 10 or not ("a" <= c <= "z" or "2" <= c <= "9"):
            return None
        out.append(c)
    return "".join(out) if len(out) == 10 else None


class RecoveryCodes:
    @staticmethod
    def is_code_shaped(code):
        return _normalize_recovery(code) is not None

    @staticmethod
    def generate(s, username):
        from bastion import security
        codes = []
        limit = 256 - 256 % len(ALPHABET)
        for _ in range(COUNT):
            chars = []
            while len(chars) < 11:
                if len(chars) == 5:
                    chars.append("-")
                    continue
                value = secrets.randbelow(256)
                if value < limit:
                    chars.append(ALPHABET[value % len(ALPHABET)])
            codes.append("".join(chars))
        s.execute(delete(RecoveryCode).where(RecoveryCode.username == username))
        for c in codes:
            s.add(RecoveryCode(id=ids.next_id(), username=username,
                               code_hash=security.encode_password(_normalize_recovery(c))))
        s.flush()
        return codes

    @staticmethod
    def consume(s, username, code):
        from bastion import security
        plain = _normalize_recovery(code)
        if username is None or plain is None:
            return False
        for row in list(s.scalars(select(RecoveryCode).where(RecoveryCode.username == username))):
            if security.password_matches(plain, row.code_hash):
                done = s.execute(delete(RecoveryCode).where(RecoveryCode.id == row.id)).rowcount == 1
                s.expire_all()
                return done
        return False

    @staticmethod
    def remaining(s, username):
        return int(s.execute(select(func.count()).select_from(RecoveryCode)
                             .where(RecoveryCode.username == username)).scalar() or 0)
