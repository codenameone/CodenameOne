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
"""``GameSocket``: ``/ws/game?ticket=...``, opened with a one-shot ticket from
``POST /api/game/ticket``, then carrying ``GameProtocol`` messages.

Slice (c) answers what the admin console needs of it: the ticket, ``ready``,
``ping`` and the admin's registration with ``AdminChannel`` (the live flags).
The race messages are slice (d), see SLICES.md. Frames are JSON text.
Close codes are the protocol's: 4401 for a bad ticket, 1003 for a binary
frame.
"""
import asyncio
import json

from dash import db
from dash.account import accounts
from dash.admin import admin_channel
from dash.game import game_tickets
from dash.sockets import Connection

MAX_MESSAGE = 16 * 1024


def ticket(query):
    """The ``ticket`` parameter of a raw query string, as sent."""
    if query is None:
        return None
    for part in query.split("&"):
        if part.startswith("ticket="):
            return part[7:]
    return None


def _open(query):
    """The account of a ticket, and whether it is an admin; None when the
    ticket is not good or the account is closed."""
    s = db.session()
    try:
        username = game_tickets.redeem(s, ticket(query))
        s.commit()
        if username is None or not accounts.is_enabled(s, username):
            return None
        return username, accounts.is_admin(s, username)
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


async def game_socket(websocket):
    who = _open(websocket.url.query)
    await websocket.accept()
    if who is None:
        await websocket.close(code=4401, reason="ticket")
        return
    username, admin = who
    connection = Connection(asyncio.get_running_loop())
    connection.attachment = username
    writer = asyncio.create_task(_writer(websocket, connection))
    connection.send_text('{"type":"ready"}')
    if admin:
        admin_channel.add(username, connection)
    try:
        while True:
            m = await websocket.receive()
            if m["type"] == "websocket.disconnect":
                break
            text = m.get("text")
            if text is None:
                connection.close(1003, "text only")
                break
            _on_text(connection, text)
    finally:
        admin_channel.remove(username, connection)
        # Whatever is queued before this still goes out (a close among it).
        connection.finish()
    try:
        await writer
    except Exception:
        pass


def _on_text(connection, message):
    if len(message) > MAX_MESSAGE:
        return
    try:
        m = json.loads(message)
    except ValueError:
        connection.send_text('{"type":"error","message":"Not a message"}')
        return
    if not isinstance(m, dict):
        connection.send_text('{"type":"error","message":"Not a message"}')
        return
    if m.get("type") == "ping":
        connection.send_text('{"type":"pong"}')
