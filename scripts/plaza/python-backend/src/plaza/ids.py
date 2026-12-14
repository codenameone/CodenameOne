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
"""``Ids`` and ``Roles``: sortable row ids, the digests rows are keyed by,
and the three roles. Every account is a MEMBER; MODERATOR and ADMIN are
granted on top."""
import hashlib
import secrets
import threading
import time

MEMBER = "MEMBER"
MODERATOR = "MODERATOR"
ADMIN = "ADMIN"

_lock = threading.Lock()
_last = [0, 0]


def next_id():
    """A new identifier, 32 hex digits that sort in the order they were
    made: 12 of milliseconds since the epoch, 4 of a sequence within that
    millisecond, and 16 random. Sorting by id is sorting by time, which is
    what lets a feed page by ``before=<id>``."""
    now = int(time.time() * 1000)
    with _lock:
        if now <= _last[0]:
            now = _last[0]
            _last[1] += 1
            if _last[1] > 0xFFFF:
                now += 1
                _last[1] = 0
        else:
            _last[1] = 0
        _last[0] = now
        seq = _last[1]
    return "%012x%04x%s" % (now, seq, secrets.token_hex(8))


def sha256(text):
    """The SHA-256 of ``text``, in hex: what is stored in place of a secret
    that only ever needs to be compared."""
    return hashlib.sha256(text.encode("utf-8")).hexdigest()


def clip(value, limit):
    """``Clip.cut``: the value cut to ``limit`` characters, empty for None."""
    if value is None:
        return ""
    return value[:limit] if len(value) > limit else value
