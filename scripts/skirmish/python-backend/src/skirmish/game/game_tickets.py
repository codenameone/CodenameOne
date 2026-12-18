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
"""``GameTickets``: tickets for the live channel.

A WebSocket handshake is one request the app cannot attach its bearer token
to on every platform, and a token in the address would end up in every
access log on the way. So the app asks for a ticket over the authenticated
API and presents that instead: it is random, it names nothing, it is good
for one connection, and it is stale in half a minute.
"""
import secrets

from sqlalchemy import delete

from skirmish import clock, ids
from skirmish.domain import GameTicket

TICKET_SECONDS = 30


def issue(s, username):
    ticket = secrets.token_hex(24)
    s.add(GameTicket(ticket_hash=ids.sha256(ticket), username=username,
                     expires_at=clock.wall() + TICKET_SECONDS * 1000))
    s.flush()
    return {"ticket": ticket, "expiresInSeconds": TICKET_SECONDS}


def redeem(s, ticket):
    """The account a ticket was issued to, or None when it is unknown, used
    or stale. Redeeming it uses it up: only the connection whose delete
    removed the row is let in."""
    if ticket is None or len(ticket) == 0 or len(ticket) > 128:
        return None
    key = ids.sha256(ticket)
    row = s.get(GameTicket, key)
    if row is None:
        return None
    username = row.username
    expires_at = row.expires_at
    removed = s.execute(delete(GameTicket).where(GameTicket.ticket_hash == key)).rowcount
    if removed != 1 or expires_at < clock.wall():
        return None
    return username


def sweep(s):
    """Clears the tickets nobody came back for."""
    s.execute(delete(GameTicket).where(GameTicket.expires_at < clock.wall()))


def forget(s, username):
    """Forgets the tickets of an account that is being closed."""
    s.execute(delete(GameTicket).where(GameTicket.username == username))
