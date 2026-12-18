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
"""``LiveEndpoint``: the live-class socket, ``/ws/live?ticket=...``.

It carries WebRTC signalling between the members of a live session (the
host and the learners with a seat) and the session's state changes. Frames
are JSON text. In: ``ping`` and ``signal`` (``room``, optional ``to``,
``kind`` and ``data``, relayed only while the session is live, from a
member to a member). Out: ``ready``, ``pong``, ``signal`` and ``session``.

A bad or used ticket closes with 4401, a suspension with 4403, a binary
frame with 1003. Flask has no websockets, so this is a FastAPI route on the
application ``lingo.server`` builds, the Flask application mounted under
it. The hub sends from request threads as well as from here, so a
connection's frames go through a queue on its own event loop, which one
writer task drains in order.
"""
import asyncio
import json

from lingo import db
from lingo.account import accounts
from lingo.community import community
from lingo.live import live_hub, live_tickets
from lingo.web import Status

MAX_SIGNAL = 32 * 1024


class Connection:
    """One open socket as ``live_hub`` sees it: ``send`` and ``close`` are
    safe from any thread."""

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


def _staff(user):
    return user["creator"] or user["admin"]


async def live_socket(websocket):
    username = live_tickets.redeem(ticket(websocket.url.query))
    user = None if username is None else _describe(username)
    await websocket.accept()
    if user is None or user["suspended"]:
        await websocket.close(code=4401, reason="ticket")
        return
    connection = Connection(asyncio.get_running_loop())
    live_hub.add(username, _staff(user), connection)
    # Described again once added: a suspension or a role change made in
    # between is seen here or by the hub's drop, never by neither.
    now = _describe(username)
    if now is None or now["suspended"] or _staff(now) != _staff(user):
        live_hub.remove(username, connection)
        await websocket.close(code=4403, reason="changed")
        return
    connection.send('{"type":"ready"}')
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
            if '"ping"' in text and len(text) < 32:
                connection.send('{"type":"pong"}')
            elif len(text) <= MAX_SIGNAL:
                signal(username, text)
    finally:
        live_hub.remove(username, connection)
        # Whatever is queued before this still goes out (a close among it).
        connection.queue.put_nowait(None)
    try:
        await writer
    except Exception:
        pass


def _text(value):
    return value if isinstance(value, str) else ""


def signal(sender, message):
    try:
        frame = json.loads(message)
    except ValueError:
        return
    if not isinstance(frame, dict) or frame.get("type") != "signal":
        return
    room = _text(frame.get("room"))
    to = _text(frame.get("to"))
    s = db.session()
    try:
        try:
            live = community.session(s, room)
        except Status:
            return
        members = community.members(s, room)
        if live.state != "live" or sender not in members or (len(to) > 0 and to not in members):
            return
        try:
            who = accounts.describe(s, sender)
        except Status:
            who = None
        host = live.host
    finally:
        s.close()
    out = {"type": "signal", "room": room, "from": sender, "fromName": "" if who is None else who["displayName"],
           "host": host == sender, "kind": _text(frame.get("kind")), "data": _text(frame.get("data"))}
    recipients = [to] if len(to) > 0 else [m for m in members if m != sender]
    live_hub.send_to(recipients, json.dumps(out, separators=(",", ":")))
