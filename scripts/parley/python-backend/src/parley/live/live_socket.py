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

"""``LiveEndpoint``: ``/ws/live?ticket=...&device=...``, opened with a
one-shot ticket from ``POST /api/live/ticket``. Frames are JSON text. Close
codes: 4401 for a bad ticket or a device that is not the account's, 4403 for
an account that was blocked or changed, or a device that was unlinked, 1003
for a binary frame.
"""
import asyncio

from parley import db
from parley.account import accounts
from parley.call import calls
from parley.device import devices
from parley.live import live_hub, live_tickets
from parley.live.live_hub import Peer
from parley.sockets import Connection


def param(query, name):
    """A parameter of a raw query string, as sent; None when absent."""
    if query is None:
        return None
    key = name + "="
    for part in query.split("&"):
        if part.startswith(key):
            return part[len(key):]
    return None


def _work(fn):
    """Runs ``fn(session)`` in a transaction of its own, committed."""
    taken = db.begin_exclusive()
    s = db.session()
    try:
        value = fn(s)
        s.commit()
        return value
    except Exception:
        s.rollback()
        raise
    finally:
        s.close()
        db.end_exclusive(taken)


def _open(query):
    def run(s):
        username = live_tickets.redeem(s, param(query, "ticket"))
        device = param(query, "device")
        if username is None:
            return None, device, None, False
        user = accounts.describe(s, username)
        return username, device, user, device is not None and devices.owns(s, username, device)
    return _work(run)


def _again(username, device):
    def run(s):
        try:
            user = accounts.describe(s, username)
        except Exception:
            return None
        return user, devices.owns(s, username, device)
    return _work(run)


def _seen(username, device):
    def run(s):
        devices.seen(s, username, device)
    try:
        _work(run)
    except Exception:
        # The account or the device went with the connection.
        pass


def _ring(username, device):
    _work(lambda s: calls.ring_device(s, username, device))


async def _writer(websocket, connection):
    while True:
        item = await connection.queue.get()
        if item is None:
            return
        if isinstance(item, tuple):
            await websocket.close(code=item[0], reason=item[1])
            return
        await websocket.send_text(item)


async def live_socket(websocket):
    username, device, user, owned = _open(websocket.url.query)
    await websocket.accept()
    if user is None or user["suspended"] or not owned:
        await websocket.close(code=4401, reason="ticket")
        return
    connection = Connection(asyncio.get_running_loop())
    peer = Peer(username, device, user["admin"])
    connection.attachment = peer
    writer = asyncio.create_task(_writer(websocket, connection))
    live_hub.add(peer, connection)
    # Read again once registered: a block or an unlink that landed between
    # the first read and the registration would otherwise leave this
    # connection open, since its drop() ran before there was anything to drop.
    again = _again(username, device)
    if again is None or again[0]["suspended"] or again[0]["admin"] != user["admin"] or not again[1]:
        live_hub.remove(peer, connection)
        connection.close(4403, "changed")
        connection.finish()
        await writer
        return
    _seen(username, device)
    connection.send_text('{"type":"ready"}')
    _ring(username, device)
    try:
        while True:
            m = await websocket.receive()
            if m["type"] == "websocket.disconnect":
                break
            if m.get("text") is None:
                connection.close(1003, "text only")
                break
            # The app says one thing, to learn the connection is still alive
            # on a network that drops idle ones without telling either end.
            if '"ping"' in m["text"]:
                connection.send_text('{"type":"pong"}')
    finally:
        live_hub.remove(peer, connection)
        _seen(username, device)
        # Whatever is queued before this still goes out (a close among it).
        connection.finish()
    try:
        await writer
    except Exception:
        pass
