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

"""``LiveEndpoint``: ``/ws/live?ticket=...``, opened with a one-shot ticket
from ``POST /api/live/ticket``. Frames are JSON text. Close codes: 4401 for
a bad ticket, 4403 for an account that was blocked or changed, 1003 for a
binary frame.
"""
import asyncio

from plaza import db
from plaza.account import accounts
from plaza.live import live_hub, live_tickets
from plaza.sockets import Connection


def ticket(query):
    """The ``ticket`` parameter of a raw query string, as sent."""
    if query is None:
        return None
    for part in query.split("&"):
        if part.startswith("ticket="):
            return part[7:]
    return None


def _redeem(query):
    s = db.session()
    try:
        username = live_tickets.redeem(s, ticket(query))
        s.commit()
        return username
    finally:
        s.close()


def _describe(username):
    s = db.session()
    try:
        return accounts.describe(s, username)
    finally:
        s.close()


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
    username = _redeem(websocket.url.query)
    user = None if username is None else _describe(username)
    await websocket.accept()
    if user is None or user["suspended"]:
        await websocket.close(code=4401, reason="ticket")
        return
    connection = Connection(asyncio.get_running_loop())
    connection.attachment = username
    writer = asyncio.create_task(_writer(websocket, connection))
    live_hub.add(username, user["admin"] or user["moderator"], connection)
    # Read again now that the connection is in the hub. A block or a
    # withdrawn owner role commits and then drops the account's connections;
    # one that committed after the read above and dropped before the add
    # found nothing to drop, and this connection would carry what was read
    # before -- for staff, the report queue. Either the change is seen
    # here, or its drop comes after the add and closes this connection.
    now = _describe(username)
    if now is None or now["suspended"] or now["admin"] != user["admin"] or now["moderator"] != user["moderator"]:
        live_hub.remove(username, connection)
        connection.close(4403, "changed")
        connection.finish()
        await writer
        return
    connection.send_text('{"type":"ready"}')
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
        live_hub.remove(username, connection)
        # Whatever is queued before this still goes out (a close among it).
        connection.finish()
    try:
        await writer
    except Exception:
        pass
