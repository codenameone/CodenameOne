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
"""``TableHub``: who has a table socket open, and sending to them.

A connection here is anything with ``send(text)`` and ``close(code,
reason)`` that may be called from any thread -- ``table_endpoint``'s
``Connection``, which queues onto its socket's event loop. A player may
have several open (a phone and a tablet); each gets every frame.
"""
import threading

_lock = threading.Lock()
_by_user = {}


def add(username, connection):
    with _lock:
        _by_user.setdefault(username, []).append(connection)


def remove(username, connection):
    """Forgets one connection; True when it was the player's last."""
    with _lock:
        open_ = _by_user.get(username)
        if open_ is None:
            return True
        if connection in open_:
            open_.remove(connection)
        if not open_:
            del _by_user[username]
            return True
        return False


def is_online(username):
    with _lock:
        return username in _by_user


def drop(username):
    """Closes every socket of a player who was just suspended."""
    with _lock:
        open_ = _by_user.pop(username, None)
    for c in open_ or []:
        c.close(4403, "suspended")


def send(username, text):
    with _lock:
        to = list(_by_user.get(username) or [])
    for c in to:
        try:
            c.send(text)
        except Exception:
            # The close callback cleans up; nothing to do here.
            pass
