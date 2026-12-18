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

"""``LiveHub``: the connections open right now, and the frames pushed to
them when a post, a notification or the report queue changes."""
import json
import threading

_lock = threading.Lock()
_by_user = {}
_staff = []


def reset_for_tests():
    with _lock:
        _by_user.clear()
        del _staff[:]


def add(username, staff, session):
    with _lock:
        _by_user.setdefault(username, []).append(session)
        if staff:
            _staff.append(session)


def remove(username, session):
    with _lock:
        open_ = _by_user.get(username)
        if open_ is not None:
            if session in open_:
                open_.remove(session)
            if len(open_) == 0:
                del _by_user[username]
        if session in _staff:
            _staff.remove(session)


def online():
    with _lock:
        return list(_by_user.keys())


def connections():
    with _lock:
        return sum(len(v) for v in _by_user.values())


def drop(username):
    """Closes every connection of an account that was blocked or lost a
    role."""
    with _lock:
        open_ = _by_user.pop(username, None)
        if open_ is not None:
            for each in open_:
                if each in _staff:
                    _staff.remove(each)
    for each in open_ or []:
        each.close(4403, "suspended")


def to_user(username, frame):
    with _lock:
        to = []
        _collect(to, username)
    _send(to, _write(frame))


def to_staff(frame):
    with _lock:
        if not _staff:
            return
        to = list(_staff)
    _send(to, _write(frame))


def to_everyone(frame):
    with _lock:
        to = [c for v in _by_user.values() for c in v]
    _send(to, _write(frame))


def _write(frame):
    return json.dumps(frame, separators=(",", ":"))


def _collect(to, username):
    for each in _by_user.get(username, []) if username is not None else []:
        if each not in to:
            to.append(each)


def _send(to, message):
    for session in to:
        try:
            if session.is_open():
                session.send_text(message)
        except Exception:
            # Closing; its close callback removes it.
            pass
