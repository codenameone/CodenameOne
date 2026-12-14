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
``POST /api/game/ticket``, then carrying ``GameProtocol`` messages. Frames
are JSON text. Close codes are the protocol's: 4401 for a bad ticket, 1003
for a binary frame.
"""
import asyncio
import json

from dash import db
from dash.account import accounts
from dash.domain import Profile
from dash.game import game_tickets, messages, protocol, rooms
from dash.sockets import Connection

MAX_MESSAGE = protocol.MAX_MESSAGE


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
    connection.send_text(messages.simple(protocol.READY))
    rooms.connected(username, admin, connection)
    try:
        while True:
            m = await websocket.receive()
            if m["type"] == "websocket.disconnect":
                break
            text = m.get("text")
            if text is None:
                connection.close(1003, "text only")
                break
            _on_text(connection, username, text)
    finally:
        rooms.disconnected(username, connection)
        # Whatever is queued before this still goes out (a close among it).
        connection.finish()
    try:
        await writer
    except Exception:
        pass


def _string(m, key):
    v = m.get(key)
    return v if isinstance(v, str) else None


def _number(m, key):
    v = m.get(key)
    return int(v) if isinstance(v, (int, float)) and not isinstance(v, bool) else -1


def _profile(username):
    """The stored profile, read in a session of its own and detached."""
    s = db.session()
    try:
        p = accounts.profile(s, username)
        s.expunge(p)
        return p
    finally:
        s.close()


def _is_admin(username):
    s = db.session()
    try:
        return accounts.is_admin(s, username)
    finally:
        s.close()


def _on_text(connection, username, message):
    if len(message) > MAX_MESSAGE:
        return
    try:
        m = json.loads(message)
    except ValueError:
        connection.send_text(messages.error("Not a message"))
        return
    if not isinstance(m, dict):
        connection.send_text(messages.error("Not a message"))
        return
    type = _string(m, "type")
    if type == protocol.PING:
        connection.send_text(messages.simple(protocol.PONG))
    elif type == protocol.INPUT:
        rooms.input(username, _number(m, "b"))
    elif type == protocol.SYNC:
        rooms.sync(username, _number(m, "t"), _string(m, "h"))
    elif type == protocol.VOICE:
        rooms.voice(username, _string(m, "to"), _string(m, "data"))
    elif type == protocol.MUTE:
        rooms.mute(username, m.get("on") is True)
    elif type == protocol.EMOTE or type == protocol.CHAT:
        p = _profile(username)
        if p.muted != 0:
            return
        if type == protocol.EMOTE:
            rooms.emote(username, p.display_name, _string(m, "id"))
        else:
            rooms.chat(username, p.display_name, _string(m, "text"))
    elif type == protocol.QUICK:
        rooms.quick(_profile(username), connection, _string(m, "level"))
    elif type == protocol.HOST:
        rooms.host(_profile(username), connection, _string(m, "level"), _string(m, "crew"))
    elif type == protocol.JOIN:
        rooms.join(_profile(username), connection, _string(m, "code"))
    elif type == protocol.GO:
        rooms.go(username, _string(m, "level"))
    elif type == protocol.CANCEL:
        rooms.cancel(username)
    elif type == protocol.LEAVE:
        rooms.leave(username)
    elif type == protocol.RESUME:
        rooms.connected(username, False, connection)
    elif type == protocol.SPECTATE:
        if not _is_admin(username) or not rooms.spectate(_string(m, "race"), connection):
            connection.send_text(messages.error("No such race"))
