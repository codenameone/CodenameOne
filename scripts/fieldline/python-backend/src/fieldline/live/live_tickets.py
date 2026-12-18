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
"""``LiveTickets``: a socket cannot carry a bearer header from a browser, so
the app trades its token for a ticket over HTTP (``POST /api/live/ticket``)
and opens ``/ws/live?ticket=...`` with it. A ticket is good once, for
``TICKET_SECONDS``; only its digest is stored."""
from sqlalchemy import delete

from fieldline import clock, db, ids
from fieldline.domain import LiveTicket

TICKET_SECONDS = 30


def issue(s, username):
    ticket = ids.hex_random(24)
    s.add(LiveTicket(ticket_hash=ids.sha256(ticket), username=username,
                     expires_at=clock.wall() + TICKET_SECONDS * 1000))
    # TicketDto(ticket, expiresInSeconds)
    return {"ticket": ticket, "expiresInSeconds": TICKET_SECONDS}


def redeem(ticket):
    """The account a ticket was issued to, in a transaction of its own;
    None for an unknown, used or expired ticket."""
    if ticket is None or len(ticket) == 0 or len(ticket) > 128:
        return None
    h = ids.sha256(ticket)
    s = db.session()
    try:
        row = s.get(LiveTicket, h)
        if row is None:
            return None
        username = row.username
        expires_at = row.expires_at
        removed = s.execute(delete(LiveTicket).where(LiveTicket.ticket_hash == h)).rowcount
        s.commit()
        if removed != 1 or expires_at < clock.wall():
            return None
        return username
    finally:
        s.close()


def sweep(s):
    s.execute(delete(LiveTicket).where(LiveTicket.expires_at < clock.wall()))


def forget(s, username):
    s.execute(delete(LiveTicket).where(LiveTicket.username == username))
