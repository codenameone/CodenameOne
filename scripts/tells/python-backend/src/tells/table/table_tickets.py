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
"""``TableTickets``: single-use tickets for the table socket.

A WebSocket handshake cannot carry the app's bearer token in a header from
every client, so the app first asks ``/api/play/ticket`` for a short-lived
ticket and opens the socket with it in the query. Only its SHA-256 is
stored, a ticket is spent by the first connection that presents it, and one
unused for ``TICKET_SECONDS`` is worthless.
"""
import secrets

from sqlalchemy import delete

from tells import clock, db, ids
from tells.domain import TableTicket

TICKET_SECONDS = 30


def issue(s, username):
    """A TicketDto(ticket, expiresInSeconds)."""
    ticket = secrets.token_hex(24)
    s.add(TableTicket(ticket_hash=ids.sha256(ticket), username=username,
                      expires_at=clock.wall() + TICKET_SECONDS * 1000))
    s.flush()
    return {"ticket": ticket, "expiresInSeconds": TICKET_SECONDS}


def redeem(ticket):
    """The player a ticket was issued to, spending it; None when it is
    unknown, spent or expired. In a transaction of its own, as the socket
    has no request to share one with."""
    if ticket is None or len(ticket) == 0 or len(ticket) > 128:
        return None
    h = ids.sha256(ticket)
    s = db.session()
    try:
        row = s.get(TableTicket, h)
        if row is None:
            return None
        username = row.username
        expires_at = row.expires_at
        # One delete statement: the count it answers is what says this
        # connection, and not another presenting the same ticket, used it.
        removed = s.execute(delete(TableTicket).where(TableTicket.ticket_hash == h)).rowcount
        s.commit()
        if removed != 1 or expires_at < clock.wall():
            return None
        return username
    finally:
        s.close()


def sweep(s):
    s.execute(delete(TableTicket).where(TableTicket.expires_at < clock.wall()))


def forget(s, username):
    s.execute(delete(TableTicket).where(TableTicket.username == username))
