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
"""``Ids`` and ``Roles``: random row ids, the digests rows are keyed by,
and the three roles. Every account is a CLIENT; PROVIDER and OWNER are
granted on top."""
import hashlib
import secrets

CLIENT = "CLIENT"
PROVIDER = "PROVIDER"
OWNER = "OWNER"


def next_id():
    """32 hex digits from 16 random bytes: random and not a counter, so no
    table needs a generated key."""
    return secrets.token_hex(16)


def sha256(text):
    """The SHA-256 of ``text``, in hex: what is stored in place of a secret
    that only ever needs to be compared."""
    return hashlib.sha256(text.encode("utf-8")).hexdigest()


def clip(value, limit):
    """``Clip.cut``: the value cut to ``limit`` characters, empty for None."""
    if value is None:
        return ""
    return value[:limit] if len(value) > limit else value
