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
them when a booking, a day's slots or a provider's schedule change."""
import json
import threading

_lock = threading.Lock()
_by_user = {}
_owners = []


def reset_for_tests():
    with _lock:
        _by_user.clear()
        del _owners[:]


def add(username, is_owner, session):
    with _lock:
        _by_user.setdefault(username, []).append(session)
        if is_owner:
            _owners.append(session)


def remove(username, session):
    with _lock:
        open_ = _by_user.get(username)
        if open_ is not None:
            if session in open_:
                open_.remove(session)
            if len(open_) == 0:
                del _by_user[username]
        if session in _owners:
            _owners.remove(session)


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
                if each in _owners:
                    _owners.remove(each)
    for each in open_ or []:
        each.close(4403, "suspended")


def _frame(**fields):
    return json.dumps(fields, separators=(",", ":"))


def slots_changed(service_id, day):
    with _lock:
        to = [c for v in _by_user.values() for c in v]
    _send(to, _frame(type="slots", service=service_id, day=day))


def appointment_changed(accounts, id_, state):
    with _lock:
        to = []
        for name in accounts:
            _collect(to, name)
    _send(to, _frame(type="appointment", id=id_, state=state))


def schedule_changed(username):
    with _lock:
        to = []
        _collect(to, username)
        for each in _owners:
            if each not in to:
                to.append(each)
    _send(to, _frame(type="schedule", username=username))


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
