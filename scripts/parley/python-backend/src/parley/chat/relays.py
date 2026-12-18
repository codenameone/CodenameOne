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

"""``Relays``: what a message posted on a bridged or bot conversation is
handed to once it is committed (the bridges, the demo bot)."""
import sys
import threading

from parley import web

_lock = threading.Lock()
_relays = []


def register(relay):
    """``relay(s, conversation_id, sender, sender_name, text)``."""
    with _lock:
        _relays.append(relay)


def reset_for_tests():
    with _lock:
        del _relays[:]


def posted(s, conversation_id, sender, sender_name, text):
    web.after_commit(s, lambda s2: _dispatch(s2, conversation_id, sender, sender_name, text))


def _dispatch(s, conversation_id, sender, sender_name, text):
    with _lock:
        now = list(_relays)
    for relay in now:
        try:
            relay(s, conversation_id, sender, sender_name, text)
        except Exception as failed:
            sys.stderr.write("[relay] a relay failed: %s\n" % failed)
