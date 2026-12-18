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

"""``LiveHub``: the connections open right now, by account and by device,
and the frames pushed to them.

A connection is a ``sockets.Connection``; its ``attachment`` is the
``Peer`` it was opened for.
"""
import json
import threading

_lock = threading.Lock()
_by_user = {}
_by_device = {}
_admins = []


class Peer:
    """``LiveHub.Peer``: whose connection it is, and from which device."""

    def __init__(self, username, device, admin):
        self.username = username
        self.device = device
        self.admin = admin


def reset_for_tests():
    with _lock:
        _by_user.clear()
        _by_device.clear()
        del _admins[:]


def add(peer, session):
    with _lock:
        _by_user.setdefault(peer.username, []).append(session)
        _by_device.setdefault(peer.device, []).append(session)
        if peer.admin:
            _admins.append(session)


def remove(peer, session):
    with _lock:
        _take(_by_user, peer.username, session)
        _take(_by_device, peer.device, session)
        if session in _admins:
            _admins.remove(session)


def _take(table, key, session):
    open_ = table.get(key)
    if open_ is not None:
        if session in open_:
            open_.remove(session)
        if len(open_) == 0:
            del table[key]


def connections():
    with _lock:
        return sum(len(v) for v in _by_user.values())


def online(username, device=None):
    with _lock:
        if device is None:
            return username in _by_user
        for each in _by_device.get(device, []):
            who = each.attachment
            if isinstance(who, Peer) and who.username == username:
                return True
        return False


def drop(username):
    """Closes every connection of an account that was blocked or lost a
    role."""
    with _lock:
        open_ = _by_user.pop(username, None)
        if open_ is not None:
            for each in open_:
                if each in _admins:
                    _admins.remove(each)
            for sessions in _by_device.values():
                for each in open_:
                    if each in sessions:
                        sessions.remove(each)
    for each in open_ or []:
        each.close(4403, "suspended")


def drop_device(device):
    """Closes the connections of a device that was unlinked."""
    with _lock:
        open_ = _by_device.pop(device, None)
        if open_ is not None:
            for each in open_:
                if each in _admins:
                    _admins.remove(each)
            for sessions in _by_user.values():
                for each in open_:
                    if each in sessions:
                        sessions.remove(each)
    for each in open_ or []:
        each.close(4403, "unlinked")


def to_device(device, frame):
    """Answers whether the device had a connection to send to."""
    with _lock:
        open_ = _by_device.get(device)
        if not open_:
            return False
        to = list(open_)
    _send(to, frame)
    return True


def to_users(usernames, frame):
    to = []
    with _lock:
        for name in usernames:
            for each in _by_user.get(name, []):
                if each not in to:
                    to.append(each)
    _send(to, frame)


def to_admins(frame):
    with _lock:
        if not _admins:
            return
        to = list(_admins)
    _send(to, frame)


def _send(to, frame):
    text = json.dumps(frame, separators=(",", ":"))
    for each in to:
        each.send_text(text)
