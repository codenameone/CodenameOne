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

"""``Waitlists``: clients waiting for a time that is not free. When a time
frees up, the first client whose wish it fits is offered it and told."""
from sqlalchemy import select

from slate import clock, ids, web, zones
from slate.booking import availability, queries, states
from slate.catalog import catalog
from slate.domain import Service, Waitlist
from slate.push import notifier
from slate.web import Status

MAX_OPEN = 5


def _open():
    return (states.WAITING, states.OFFERED)


def _mine(s, client):
    return list(s.scalars(select(Waitlist).where(Waitlist.client == client, Waitlist.state.in_(_open()))
                          .order_by(Waitlist.created_at.asc(), Waitlist.id.asc())))


def mine(s, client):
    return [_dto(s, w) for w in _mine(s, client)]


def join(s, client, ask):
    if ask is None:
        raise Status(400, "Nothing to wait for")
    service = catalog.offered(s, web.string(ask, "serviceId"))
    from_ = availability.parse_day(web.string(ask, "fromDay"))
    to = availability.parse_day(web.string(ask, "toDay"))
    if to < from_ or to - from_ > 60:
        raise Status(400, "Wait for up to two months at a time")
    from_minute = catalog.range_(web.number(ask, "fromMinute"), 0, 1440, "The window")
    to_minute = catalog.range_(web.number(ask, "toMinute"), 0, 1440, "The window")
    if to_minute <= from_minute:
        raise Status(400, "The window has to end after it starts")
    if len(_mine(s, client)) >= MAX_OPEN:
        raise Status(409, "You are already waiting for %d times" % MAX_OPEN)
    given = web.string(ask, "provider")
    provider = "" if given is None or given == catalog.ANY else given.strip()
    now = clock.wall()
    w = Waitlist(id=ids.next_id(), service_id=service.id, provider=provider, client=client, from_day=from_,
                 to_day=to, from_minute=from_minute, to_minute=to_minute, state=states.WAITING, offered="",
                 created_at=now, updated_at=now)
    s.add(w)
    s.flush()
    return _dto(s, w)


def leave(s, client, id_):
    w = None
    if id_:
        w = s.scalar(select(Waitlist).where(Waitlist.id == id_, Waitlist.client == client))
    if w is None:
        raise Status(404, "No such wait")
    queries.move_wait(s, id_, w.state, states.CANCELLED, clock.wall())
    w.state = states.CANCELLED
    return _dto(s, w)


def freed(s, service_id, providers, start):
    """A time came free: offers it to the first waiting client it fits, and
    tells them."""
    offered = _offer(s, service_id, providers, start)
    if offered is not None:
        s.commit()
        notifier.tell(s, offered.client, notifier.OFFER, "", "A time you wanted is free",
                      "Book it before someone else does")


def _offer(s, service_id, providers, start):
    if start <= clock.wall():
        return None
    day, minute = zones.local(catalog.zone_of_business(s), start)
    waiting = list(s.scalars(select(Waitlist).where(Waitlist.service_id == service_id,
                                                   Waitlist.state == states.WAITING)
                             .order_by(Waitlist.created_at.asc(), Waitlist.id.asc())))
    for w in waiting:
        fits = (w.from_day <= day <= w.to_day and w.from_minute <= minute < w.to_minute
                and (len(w.provider) == 0 or w.provider in providers))
        if fits and queries.move_wait(s, w.id, states.WAITING, states.OFFERED, clock.wall()) == 1:
            w.state = states.OFFERED
            w.offered = str(start)
            s.flush()
            return w
    return None


def _dto(s, w):
    svc = s.get(Service, w.service_id)
    return {"id": w.id, "serviceId": w.service_id, "serviceName": "" if svc is None else svc.name,
            "provider": w.provider, "fromDay": zones.day_text(w.from_day), "toDay": zones.day_text(w.to_day),
            "fromMinute": w.from_minute, "toMinute": w.to_minute, "state": w.state, "offered": w.offered,
            "createdAt": w.created_at}
