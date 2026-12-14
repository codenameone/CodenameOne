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
"""``AdminChannel``: the admins connected to the game socket right now, so
a new flag reaches the console the moment it is raised."""
import json
import threading

_lock = threading.Lock()
_admins = {}


def add(username, session):
    with _lock:
        _admins[username] = session


def remove(username, session):
    with _lock:
        if _admins.get(username) is session:
            del _admins[username]


def flagged(username, reason):
    with _lock:
        to = list(_admins.values())
    msg = '{"type":"flag","username":' + _write(username) + ',"reason":' + _write(reason) + "}"
    for s in to:
        try:
            if s.is_open():
                s.send_text(msg)
        except Exception:
            # Closing; its close callback removes it.
            pass


def _write(text):
    return json.dumps(text, ensure_ascii=False)
