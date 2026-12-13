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
"""``LiveHub``: who has the live socket open, and sending to them.

A connection is anything with ``send(text)`` and ``close(code, reason)``
callable from any thread -- ``live_endpoint``'s ``Connection``, which queues
onto its socket's event loop. An account may have several open; creators'
and admins' are also kept apart, as the Java hub keeps them.
"""
import json
import threading

_lock = threading.Lock()
_by_user = {}
_admins = []


def add(username, creator, connection):
    with _lock:
        _by_user.setdefault(username, []).append(connection)
        if creator:
            _admins.append(connection)


def remove(username, connection):
    with _lock:
        open_ = _by_user.get(username)
        if open_ is not None:
            if connection in open_:
                open_.remove(connection)
            if not open_:
                del _by_user[username]
        if connection in _admins:
            _admins.remove(connection)


def connections():
    with _lock:
        total = 0
        for open_ in _by_user.values():
            total += len(open_)
        return total


def drop(username):
    """Closes every socket of an account that was suspended or closed."""
    with _lock:
        open_ = _by_user.pop(username, None)
        for c in open_ or []:
            if c in _admins:
                _admins.remove(c)
    for c in open_ or []:
        c.close(4403, "suspended")


def session_changed(session_id, state, members):
    send_to(members, json.dumps({"type": "session", "id": session_id, "state": state}, separators=(",", ":")))


def send_to(usernames, text):
    to = []
    with _lock:
        for name in usernames:
            for c in _by_user.get(name) or []:
                if c not in to:
                    to.append(c)
    for c in to:
        try:
            c.send(text)
        except Exception:
            # A connection that is gone is forgotten when it closes.
            pass


def reset_for_tests():
    with _lock:
        _by_user.clear()
        del _admins[:]
