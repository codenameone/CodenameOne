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

"""``CalendarLinks``: the calendars a provider connected, and the busy time
they hold. A calendar the server reads (Google, Microsoft, an iCalendar
address) is synced every ``SYNC_MILLIS``; a phone's own calendar uploads its
busy time. The Java methods are separate transactions around the network
calls; the same boundaries are ``s.commit()`` here."""
from sqlalchemy import delete, select

from slate import clock, config, ids, services, web
from slate.domain import BusyBlock, CalendarLink, Provider
from slate.live import live_hub
from slate.sync.calendar_sources import DEVICE, GOOGLE, ICS, MICROSOFT
from slate.web import Status

SYNC_MILLIS = 900000
DAY = 86400000
AHEAD = 120 * DAY
MAX_LINKS = 6
MAX_INTERVALS = 3000


def public_url():
    url = config.get("slate.public.url", "").strip()
    while url.endswith("/"):
        url = url[:-1]
    return url


def _dto(link):
    return {"id": link.id, "kind": link.kind, "label": link.label, "calendars": link.calendars,
            "writeCalendar": link.write_calendar, "serverSync": link.kind != DEVICE,
            "lastSyncedAt": link.last_synced_at, "lastError": link.last_error}


def _links(s, username):
    return list(s.scalars(select(CalendarLink).where(CalendarLink.username == username)
                          .order_by(CalendarLink.created_at.asc(), CalendarLink.id.asc())))


def list_(s, username):
    return [_dto(r) for r in _links(s, username)]


def config_of(s, username):
    p = s.get(Provider, username)
    if p is None:
        raise Status(404, "No such provider")
    sources = services.calendar_sources()
    return {"googleClientId": sources.google_client_id(), "microsoftClientId": sources.microsoft_client_id(),
            "feedUrl": public_url() + "/ics/p/" + p.feed_token + ".ics"}


def _label(ask, kind):
    label = ids.clip((web.string(ask, "label") or "").strip(), 120)
    return label if len(label) > 0 else kind


def connect(s, username, ask):
    if ask is None:
        raise Status(400, "Nothing to connect")
    kind = (web.string(ask, "kind") or "").strip()
    credential = ""
    if kind != DEVICE:
        source = services.calendar_sources().of(kind)
        if source is None:
            raise Status(400, "Say which calendar" if len(kind) == 0 else "This server is not set up for " + kind)
        s.commit()
        try:
            credential = source.connect(web.string(ask, "credential"), web.string(ask, "redirectUri"))
        except IOError as refused:
            raise Status(400, str(refused))
    link = _add(s, username, kind, ask, credential)
    s.commit()
    if kind != DEVICE:
        return sync(s, username, link.id)
    return _dto(link)


def _add(s, username, kind, ask, credential):
    if s.get(Provider, username) is None:
        raise Status(404, "No such provider")
    mine = _links(s, username)
    if len(mine) >= MAX_LINKS:
        raise Status(409, "Disconnect a calendar first")
    if kind == DEVICE:
        # One phone, one link: connecting again on the same phone replaces
        # which calendars it reads rather than adding a second.
        for old in mine:
            if old.kind == DEVICE and old.label == _label(ask, kind):
                old.calendars = ids.clip(web.string(ask, "calendars"), 1000)
                old.write_calendar = ids.clip(web.string(ask, "writeCalendar"), 190)
                s.flush()
                return old
    link = CalendarLink(id=ids.next_id(), username=username, kind=kind, label=_label(ask, kind),
                        calendars=ids.clip(web.string(ask, "calendars"), 1000),
                        write_calendar=ids.clip(web.string(ask, "writeCalendar"), 190), credential=credential,
                        last_synced_at=0, last_error="", created_at=clock.wall())
    s.add(link)
    s.flush()
    return link


def disconnect(s, username, id_):
    link = _owned(s, username, id_)
    dto = _dto(link)
    s.execute(delete(BusyBlock).where(BusyBlock.link_id == id_))
    s.delete(link)
    s.flush()
    s.commit()
    _changed(username)
    return dto


def sync(s, username, id_):
    link = _owned(s, username, id_)
    if link.kind == DEVICE:
        raise Status(409, "The phone sends this calendar itself")
    done = _pull(s, link)
    _changed(username)
    return done


def upload(s, username, busy):
    if busy is None or not isinstance(busy.get("busy"), list) or web.number(busy, "to") <= web.number(busy, "from"):
        raise Status(400, "Nothing to upload")
    from_ = web.number(busy, "from")
    to = web.number(busy, "to")
    if to - from_ > AHEAD + DAY or len(busy["busy"]) > MAX_INTERVALS:
        raise Status(400, "Upload up to four months at a time")
    spans = []
    for i in busy["busy"]:
        if isinstance(i, dict) and web.number(i, "end") > web.number(i, "start"):
            spans.append([max(web.number(i, "start"), from_), min(web.number(i, "end"), to + DAY)])
    done = _store(s, username, web.string(busy, "linkId"), True, from_, to, spans, "")
    _changed(username)
    return done


def sync_all(s):
    """The scheduled round: every calendar the server reads."""
    touched = []
    for link in list(s.scalars(select(CalendarLink).where(CalendarLink.kind.in_([GOOGLE, MICROSOFT, ICS])))):
        _pull(s, link)
        if link.username not in touched:
            touched.append(link.username)
    for username in touched:
        _changed(username)


def _pull(s, link):
    from_ = clock.wall() - DAY
    to = from_ + AHEAD
    source = services.calendar_sources().of(link.kind)
    username, id_, kind, credential, calendars = link.username, link.id, link.kind, link.credential, link.calendars
    s.commit()
    if source is None:
        return _store(s, username, id_, False, from_, to, None, "This server is no longer set up for " + kind)
    try:
        spans = source.busy(credential, calendars, from_, to)
    except IOError as failed:
        return _store(s, username, id_, False, from_, to, None, ids.clip(str(failed), 250))
    return _store(s, username, id_, False, from_, to, spans, "")


def _store(s, username, id_, device, from_, to, spans, error):
    link = _owned(s, username, id_)
    if device != (link.kind == DEVICE):
        raise Status(409, "Only a phone's calendar is uploaded" if device else "The phone sends this calendar")
    now = clock.wall()
    if spans is not None:
        s.execute(delete(BusyBlock).where(BusyBlock.link_id == id_, BusyBlock.starts_at >= from_,
                                          BusyBlock.starts_at < to))
        for span in merge(spans):
            s.add(BusyBlock(id=ids.next_id(), username=username, link_id=id_, starts_at=span[0], ends_at=span[1],
                            updated_at=now))
        link.last_synced_at = now
    link.last_error = error
    s.flush()
    out = _dto(link)
    s.commit()
    return out


def merge(spans):
    out = []
    for s in sorted(spans, key=lambda x: x[0]):
        if out and s[0] <= out[-1][1]:
            out[-1][1] = max(out[-1][1], s[1])
        else:
            out.append([s[0], s[1]])
    return out


def _changed(username):
    live_hub.schedule_changed(username)
    live_hub.slots_changed("", "")


def _owned(s, username, id_):
    link = None
    if id_:
        link = s.scalar(select(CalendarLink).where(CalendarLink.id == id_, CalendarLink.username == username))
    if link is None:
        raise Status(404, "No such calendar")
    return link
