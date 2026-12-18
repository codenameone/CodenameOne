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
"""``Ids`` and ``Roles``: random row ids, the digests rows are keyed by, and
the three roles an account can hold."""
import hashlib
import secrets

CUSTOMER = "CUSTOMER"
ADMIN = "ADMIN"
AUDITOR = "AUDITOR"

LONG_MAX = (1 << 63) - 1
LONG_MIN = -(1 << 63)


def next_id():
    """32 hex characters of fresh randomness."""
    return secrets.token_hex(16)


def hex_random(nbytes):
    return secrets.token_hex(nbytes)


def sha256(text):
    return hashlib.sha256(text.encode("utf-8")).hexdigest()


def hexs(data):
    return data.hex()


def refused(status, code, english, *values):
    """``Refused.with``: a ``Status`` whose body is the shared ``Refusal``
    format, ``(code|value...) English``, which the app translates."""
    from bastion.web import Status
    texts = [java_str(v) for v in values]
    out = "(" + code + "".join("|" + v for v in texts) + ") "
    text = english
    for i, v in enumerate(texts):
        text = text.replace("{%d}" % i, v)
    return Status(status, out + text)


def java_str(v):
    """``String.valueOf``: true/false/null as Java spells them."""
    if v is None:
        return "null"
    if v is True:
        return "true"
    if v is False:
        return "false"
    return str(v)


def checked(value):
    """``Math.*Exact``: ``value`` when it fits a Java long, else
    ArithmeticException (here OverflowError)."""
    if value > LONG_MAX or value < LONG_MIN:
        raise OverflowError("long overflow")
    return value


def instant(millis):
    """``Instant.ofEpochMilli(millis).toString()``: ISO-8601 in UTC, the
    fraction only when there is one, in threes."""
    import datetime
    seconds, ms = divmod(millis, 1000)
    t = datetime.datetime(1970, 1, 1) + datetime.timedelta(seconds=seconds)
    out = t.strftime("%Y-%m-%dT%H:%M:%S")
    if ms:
        out += ".%03d" % ms
    return out + "Z"


def parse_long(value):
    """``Long.parseLong``: an optional sign and ASCII digits in range, or
    None (where Java throws NumberFormatException)."""
    if value is None:
        return None
    body = value[1:] if value[:1] in ("+", "-") else value
    if not body or any(c < "0" or c > "9" for c in body):
        return None
    v = int(value)
    return v if LONG_MIN <= v <= LONG_MAX else None
