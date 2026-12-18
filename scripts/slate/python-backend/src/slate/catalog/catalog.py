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

"""``Catalog``: the business, its locations, services, providers and
resources, and the checks every rule on them shares."""
from sqlalchemy import select

from slate import clock, db, ids, text, web, zones
from slate.booking import slot_engine
from slate.catalog import verticals
from slate.domain import Business, Location, Provider, ProviderService, Resource, Service
from slate.web import Status, boolean, number

MAIN = "main"
ANY = "ANY"
TIGHT = "TIGHT"


def main(s):
    row = s.get(Business, MAIN)
    if row is None:
        raise Status(503, "The business has not been set up yet")
    return row


def business_dto(row):
    w = verticals.words(row.vertical)
    return {"name": row.name, "vertical": row.vertical, "about": row.about, "timeZone": row.time_zone,
            "currency": row.currency, "providerNoun": w[1], "providersNoun": w[2], "clientNoun": w[3],
            "serviceNoun": w[4], "resourceNoun": w[5], "accent": w[6]}


def business(s):
    return business_dto(main(s))


def policy_dto(b):
    return {"stepMinutes": b.step_minutes, "minNoticeMinutes": b.min_notice_minutes,
            "horizonDays": b.horizon_days, "holdMinutes": b.hold_minutes, "cancelHours": b.cancel_hours,
            "rescheduleHours": b.reschedule_hours, "depositPercent": b.deposit_percent,
            "noShowFeePercent": b.no_show_fee_percent, "clientGapMinutes": b.client_gap_minutes,
            "clientPerDay": b.client_per_day, "minUsableGapMinutes": b.min_usable_gap_minutes,
            "packing": b.packing, "reminderHours": b.reminder_hours}


def policy(s):
    return policy_dto(main(s))


def save_business(s, dto):
    if dto is None:
        raise Status(400, "Nothing to save")
    db.hold(s, Business, MAIN)
    row = main(s)
    row.name = text.required(web.string(dto, "name"), 120, "the business's name")
    row.about = text.optional(web.string(dto, "about"), 1000, "the description")
    vertical = web.string(dto, "vertical")
    if not verticals.known(vertical):
        raise Status(400, "That is not a kind of business Slate knows")
    row.vertical = vertical
    row.time_zone = zone(web.string(dto, "timeZone")).id
    row.currency = _currency(web.string(dto, "currency"))
    row.updated_at = clock.wall()
    return business_dto(row)


def apply(p, row):
    """Checks a policy and writes it onto the business row."""
    if p is None:
        raise Status(400, "No rules to apply")
    row.step_minutes = grid(number(p, "stepMinutes"), 5, 240, "the time between starts")
    row.min_notice_minutes = range_(number(p, "minNoticeMinutes"), 0, 60 * 24 * 30, "the notice needed")
    row.horizon_days = range_(number(p, "horizonDays"), 1, 366, "how far ahead people can book")
    row.hold_minutes = range_(number(p, "holdMinutes"), 1, 60, "how long a slot is held")
    row.cancel_hours = range_(number(p, "cancelHours"), 0, 24 * 14, "the cancellation window")
    row.reschedule_hours = range_(number(p, "rescheduleHours"), 0, 24 * 14, "the rescheduling window")
    row.deposit_percent = range_(number(p, "depositPercent"), 0, 100, "the deposit")
    row.no_show_fee_percent = range_(number(p, "noShowFeePercent"), 0, 100, "the no-show fee")
    row.client_gap_minutes = grid(number(p, "clientGapMinutes"), 0, 60 * 24,
                                  "the gap between a client's bookings")
    row.client_per_day = range_(number(p, "clientPerDay"), 0, 20, "the bookings a client may make a day")
    row.min_usable_gap_minutes = grid(number(p, "minUsableGapMinutes"), 0, 240, "the smallest useful gap")
    packing = web.string(p, "packing")
    if packing is None:
        packing = ANY
    if packing != ANY and packing != TIGHT:
        raise Status(400, "Packing is either ANY or TIGHT")
    row.packing = packing
    row.reminder_hours = range_(number(p, "reminderHours"), 0, 24 * 7, "when reminders go out")


def save_policy(s, dto):
    db.hold(s, Business, MAIN)
    row = main(s)
    apply(dto, row)
    row.updated_at = clock.wall()
    return policy_dto(row)


def zone_of_business(s):
    return zones.zone_of(main(s).time_zone)


# -- locations

def location_dto(row):
    return {"id": row.id, "name": row.name, "address": row.address, "timeZone": row.time_zone,
            "active": bool(row.active)}


def locations(s, active_only):
    q = select(Location).order_by(Location.name)
    if active_only:
        q = q.where(Location.active == 1)
    return [location_dto(r) for r in list(s.scalars(q))]


def open_location(s, id_):
    row = None if not id_ else s.get(Location, id_)
    if row is None or not row.active:
        raise Status(404, "No such location")
    return row


def save_location(s, dto):
    if dto is None:
        raise Status(400, "Nothing to save")
    given = web.string(dto, "id")
    row = None if not given else s.get(Location, given)
    fresh = row is None
    if fresh:
        row = Location(id=ids.next_id())
    row.name = text.required(web.string(dto, "name"), 120, "the location's name")
    row.address = text.optional(web.string(dto, "address"), 255, "the address")
    tz = web.string(dto, "timeZone")
    if not tz:
        tz = main(s).time_zone
    row.time_zone = zone(tz).id
    row.active = 1 if boolean(dto, "active") else 0
    if fresh:
        s.add(row)
        s.flush()
    return location_dto(row)


# -- services

def _offers_by_service(s):
    out = {}
    for row in s.scalars(select(ProviderService).order_by(ProviderService.id)):
        out.setdefault(row.service_id, []).append(row.username)
    return out


def service_dto(sv, currency, who):
    return {"id": sv.id, "name": sv.name, "description": sv.description, "category": sv.category,
            "minutes": sv.minutes, "priceCents": sv.price_cents, "currency": currency,
            "bufferBefore": sv.buffer_before, "bufferAfter": sv.buffer_after, "capacity": sv.capacity,
            "providersNeeded": sv.providers_needed, "resourceKind": sv.resource_kind,
            "online": bool(sv.online), "minNoticeMinutes": sv.min_notice_minutes,
            "depositPercent": sv.deposit_percent, "color": sv.color, "intakePrompt": sv.intake_prompt,
            "active": bool(sv.active), "providers": [] if who is None else who}


def services(s, active_only):
    q = select(Service).order_by(Service.sort_order)
    if active_only:
        q = q.where(Service.active == 1)
    rows = list(s.scalars(q))
    who = _offers_by_service(s)
    currency = main(s).currency
    return [service_dto(r, currency, who.get(r.id)) for r in rows]


def offered(s, id_):
    row = None if not id_ else s.get(Service, id_)
    if row is None or not row.active:
        raise Status(404, "No such service")
    return row


def providers_of(s, service_id):
    out = []
    for link in list(s.scalars(select(ProviderService).where(ProviderService.service_id == service_id))):
        p = s.get(Provider, link.username)
        if p is not None and p.active:
            out.append(p)
    # String.compareTo orders by UTF-16 code unit, as Python orders by code point
    out.sort(key=lambda p: p.username)
    return out


def save_service(s, dto):
    if dto is None:
        raise Status(400, "Nothing to save")
    given = web.string(dto, "id")
    row = None if not given else s.get(Service, given)
    fresh = row is None
    if fresh:
        row = Service(id=ids.next_id())
        row.sort_order = len(list(s.scalars(select(Service.id))))
    row.name = text.required(web.string(dto, "name"), 80, "the service's name")
    row.description = text.optional(web.string(dto, "description"), 1000, "the description")
    row.category = text.optional(web.string(dto, "category"), 40, "the category")
    row.minutes = grid(number(dto, "minutes"), 5, 12 * 60, "how long it takes")
    price = number(dto, "priceCents")
    if price < 0 or price > 100000000:
        raise Status(400, "That price cannot be right")
    row.price_cents = price
    row.buffer_before = grid(number(dto, "bufferBefore"), 0, 240, "the time before")
    row.buffer_after = grid(number(dto, "bufferAfter"), 0, 240, "the time after")
    row.capacity = range_(number(dto, "capacity"), 1, 200, "how many can book one slot")
    row.providers_needed = range_(number(dto, "providersNeeded"), 1, 5, "how many it takes")
    if row.capacity > 1 and row.providers_needed > 1:
        # A group slot is keyed by its one provider, and joining it checks
        # nobody else's time; see slot_engine.group_key.
        raise Status(400, "A group is run by one provider")
    row.resource_kind = text.optional(web.string(dto, "resourceKind"), 40, "what it needs")
    row.online = 1 if boolean(dto, "online") else 0
    notice = number(dto, "minNoticeMinutes")
    row.min_notice_minutes = -1 if notice < 0 else range_(notice, 0, 60 * 24 * 30, "the notice needed")
    deposit = number(dto, "depositPercent")
    row.deposit_percent = -1 if deposit < 0 else range_(deposit, 0, 100, "the deposit")
    row.color = color(web.string(dto, "color"))
    row.intake_prompt = text.optional(web.string(dto, "intakePrompt"), 255, "the question asked")
    row.active = 1 if boolean(dto, "active") else 0
    if fresh:
        s.add(row)
        s.flush()
    names = web.strings(dto, "providers")
    if names is not None:
        for old in list(s.scalars(select(ProviderService).where(ProviderService.service_id == row.id))):
            s.delete(old)
        s.flush()
        for who in names:
            if s.get(Provider, who) is None:
                raise Status(400, "%s is not a provider" % who)
            offer(s, who, row.id)
        s.flush()
    return service_dto(row, main(s).currency, _offers_by_service(s).get(row.id))


def offer(s, username, service_id):
    s.add(ProviderService(id=username + "|" + service_id, username=username, service_id=service_id))


# -- providers

def provider_dto(s, row):
    mine = list(s.scalars(select(ProviderService).where(ProviderService.username == row.username)
                          .order_by(ProviderService.id)))
    return {"username": row.username, "displayName": row.display_name, "title": row.title, "bio": row.bio,
            "color": row.color, "defaultLocation": row.default_location, "maxPerDay": row.max_per_day,
            "maxContinuousMinutes": row.max_continuous_minutes, "breakMinutes": row.break_minutes,
            "active": bool(row.active), "services": [m.service_id for m in mine]}


def providers(s, active_only):
    q = select(Provider).order_by(Provider.display_name)
    if active_only:
        q = q.where(Provider.active == 1)
    return [provider_dto(s, r) for r in list(s.scalars(q))]


def provider(s, username):
    row = s.get(Provider, username)
    if row is None:
        raise Status(404, "No such provider")
    return provider_dto(s, row)


def save_provider(s, dto, by_owner):
    if dto is None:
        raise Status(400, "Nothing to save")
    row = s.get(Provider, web.string(dto, "username") or "")
    if row is None:
        raise Status(404, "Give the account the provider role first, from Accounts")
    db.hold(s, Provider, row.username)
    row.display_name = text.required(web.string(dto, "displayName"), 120, "the name clients see")
    row.title = text.optional(web.string(dto, "title"), 80, "the title")
    row.bio = text.optional(web.string(dto, "bio"), 1000, "the description")
    row.color = color(web.string(dto, "color"))
    where = web.string(dto, "defaultLocation")
    if where:
        open_location(s, where)
        row.default_location = where
    row.max_per_day = range_(number(dto, "maxPerDay"), 0, 50, "the most appointments a day")
    row.max_continuous_minutes = grid(number(dto, "maxContinuousMinutes"), 0, 12 * 60,
                                      "the longest run without a break")
    row.break_minutes = grid(number(dto, "breakMinutes"), 0, 240, "the break")
    if row.max_continuous_minutes > 0 and row.break_minutes == 0:
        raise Status(400, "Say how long the break is")
    if by_owner:
        row.active = 1 if boolean(dto, "active") else 0
        names = web.strings(dto, "services")
        if names is not None:
            for old in list(s.scalars(select(ProviderService).where(ProviderService.username == row.username))):
                s.delete(old)
            s.flush()
            for sid in names:
                if s.get(Service, sid) is None:
                    raise Status(400, "No such service")
                offer(s, row.username, sid)
            s.flush()
    return provider_dto(s, row)


def as_self(username, dto):
    if dto is None:
        return None
    out = dict(dto)
    out["username"] = username
    return out


def provider_row(s, username, display_name, active):
    row = s.get(Provider, username)
    if row is None:
        if not active:
            return
        s.add(Provider(username=username, display_name=display_name,
                       title=verticals.words(main(s).vertical)[1], color="#5c6bc0", feed_token=ids.next_id(),
                       active=1, created_at=clock.wall()))
        s.flush()
        return
    row.active = 1 if active else 0


# -- resources

def resource_dto(r):
    return {"id": r.id, "locationId": r.location_id, "kind": r.kind, "name": r.name, "active": bool(r.active)}


def resources(s):
    return [resource_dto(r) for r in list(s.scalars(select(Resource).order_by(Resource.location_id, Resource.name)))]


def save_resource(s, dto):
    if dto is None:
        raise Status(400, "Nothing to save")
    given = web.string(dto, "id")
    row = None if not given else s.get(Resource, given)
    fresh = row is None
    if fresh:
        row = Resource(id=ids.next_id())
    where = web.string(dto, "locationId")
    open_location(s, where)
    row.location_id = where
    row.kind = text.required(web.string(dto, "kind"), 40, "what kind of thing it is")
    row.name = text.required(web.string(dto, "name"), 80, "its name")
    row.active = 1 if boolean(dto, "active") else 0
    if fresh:
        s.add(row)
        s.flush()
    return resource_dto(row)


# -- the checks

def grid(value, low, high, what):
    checked = range_(value, low, high, what)
    if checked % slot_engine.CELL_MINUTES != 0:
        raise Status(400, "Make %s a multiple of %d minutes" % (what, slot_engine.CELL_MINUTES))
    return checked


def range_(value, low, high, what):
    if value < low or value > high:
        raise Status(400, "Keep %s between %d and %d" % (what, low, high))
    return value


def zone(id_):
    try:
        return zones.zone_of("" if id_ is None else id_.strip())
    except zones.DateTimeError:
        raise Status(400, "That is not a time zone")


def _currency(code):
    t = "" if code is None else code.strip()
    if len(t) != 3:
        raise Status(400, "A currency is three letters, such as USD")
    for c in t:
        if c < "A" or c > "Z":
            raise Status(400, "A currency is three capital letters")
    return t


def color(value):
    t = "" if value is None else value.strip()
    if len(t) == 0:
        return "#5c6bc0"
    if len(t) != 7 or t[0] != "#":
        raise Status(400, "A colour is written #rrggbb")
    for c in t[1:]:
        if c not in "0123456789abcdefABCDEF":
            raise Status(400, "A colour is written #rrggbb")
    return t
