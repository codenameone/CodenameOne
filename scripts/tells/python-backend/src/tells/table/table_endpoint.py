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
"""``TableEndpoint``: the table socket, ``/ws/table?ticket=...``.

Frames are JSON text. In: ``ping``, ``queue``, ``open``, ``join``,
``start``, ``act``, ``chat``, ``emote`` and ``signal`` (a WebRTC offer,
answer or candidate for a tablemate's seat). Out: ``ready``, ``pong``,
``lobby``, ``room``, ``start``, ``state``, ``moved``, ``finished``, ``chat``,
``emote``, ``signal`` and ``error``.

Flask has no websockets, so this is a FastAPI route on the application
``tells.server`` builds, with the Flask application mounted under it. The
director sends from its ticker thread as well as from here, so a
connection's frames go through a queue on its own event loop, which one
writer task drains in order.
"""
import asyncio
import json

from tells import db
from tells.account import accounts
from tells.table import royale_director as director
from tells.table import table_hub, table_tickets
from tells.table.royale_game import write
from tells.web import Status

MAX_FRAME = 32 * 1024
MAX_CHAT = 200


class Connection:
    """One open socket as ``table_hub`` sees it: ``send`` and ``close``
    are safe from any thread."""

    def __init__(self, loop):
        self.loop = loop
        self.queue = asyncio.Queue()

    def send(self, text):
        self.loop.call_soon_threadsafe(self.queue.put_nowait, text)

    def close(self, code, reason):
        self.loop.call_soon_threadsafe(self.queue.put_nowait, (code, reason))


def _describe(username):
    s = db.session()
    try:
        return accounts.describe(s, username)
    except Status:
        return None
    finally:
        s.close()


def _name(username):
    p = _describe(username)
    return username if p is None else p["displayName"]


def ticket(query):
    """The ``ticket`` parameter of a raw query string, as sent."""
    if query is None:
        return None
    for part in query.split("&"):
        if part.startswith("ticket="):
            return part[7:]
    return None


async def _writer(websocket, connection):
    while True:
        item = await connection.queue.get()
        if item is None:
            return
        if isinstance(item, tuple):
            await websocket.close(code=item[0], reason=item[1])
            return
        await websocket.send_text(item)


async def table_socket(websocket):
    username = table_tickets.redeem(ticket(websocket.url.query))
    player = None if username is None else _describe(username)
    await websocket.accept()
    if player is None or player["suspended"]:
        await websocket.close(code=4401, reason="ticket")
        return
    connection = Connection(asyncio.get_running_loop())
    table_hub.add(username, connection)
    connection.send(write({"type": "ready", "name": player["displayName"]}))
    director.back(username)
    writer = asyncio.create_task(_writer(websocket, connection))
    try:
        while True:
            m = await websocket.receive()
            if m["type"] == "websocket.disconnect":
                break
            text = m.get("text")
            if text is None:
                connection.close(1003, "text only")
                break
            _on_text(username, connection, text)
    finally:
        if table_hub.remove(username, connection):
            director.away(username)
        # Whatever is queued before this still goes out (a close among it).
        connection.queue.put_nowait(None)
    try:
        await writer
    except Exception:
        pass


def _text(value):
    return value if isinstance(value, str) else ""


def _number(value):
    if isinstance(value, bool) or not isinstance(value, (int, float)):
        return 0
    return int(value)


def _on_text(username, connection, message):
    if len(message) > MAX_FRAME:
        return
    try:
        frame = json.loads(message)
    except ValueError:
        return
    if not isinstance(frame, dict):
        return
    kind = _text(frame.get("type"))
    if kind == "ping":
        connection.send('{"type":"pong"}')
        return
    if kind == "queue":
        director.queue(username, _name(username))
        return
    if kind == "open":
        director.open_private(username, _name(username))
        return
    if kind == "join":
        error = director.join_private(username, _name(username), _text(frame.get("code")))
    elif kind == "start":
        error = director.start_private(username)
    elif kind == "act":
        error = director.act(username, _text(frame.get("action")), _number(frame.get("amount")))
    elif kind in ("chat", "emote"):
        _relay(username, kind, frame)
        return
    elif kind == "signal":
        _signal(username, frame)
        return
    else:
        return
    if error is not None:
        connection.send(write({"type": "error", "message": error}))


def _relay(sender, kind, frame):
    out = {"type": kind, "seat": director.seat_of(sender), "fromName": _name(sender)}
    if kind == "chat":
        text = _text(frame.get("text")).strip()
        if len(text) == 0:
            return
        out["text"] = text[:MAX_CHAT]
    else:
        # An emote is a name from the app's own list, a throwable aimed at a
        # seat: nothing the server draws, so it only bounds the size.
        eid = _text(frame.get("id"))
        if len(eid) == 0 or len(eid) > 24:
            return
        out["id"] = eid
        out["at"] = _number(frame.get("at"))
    text = write(out)
    table_hub.send(sender, text)
    for to in director.tablemates(sender):
        table_hub.send(to, text)


def _signal(sender, frame):
    to = director.mate_at(sender, _number(frame.get("seat")))
    if to is None:
        return
    kind = _text(frame.get("kind"))
    data = _text(frame.get("data"))
    # An SDP offer is a few kilobytes; anything far larger is not one, and
    # is not passed on to a tablemate.
    if len(kind) > 16 or len(data) > 16384:
        return
    table_hub.send(to, write({"type": "signal", "seat": director.seat_of(sender), "fromName": _name(sender),
                              "kind": kind, "data": data}))
