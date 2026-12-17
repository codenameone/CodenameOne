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

"""``Bookings``: holding a time, confirming it, moving and cancelling it,
finishing it, and the deposit on it.

The Java methods are separate transactions around the payment processor and
the push service; the same boundaries are ``s.commit()`` here, so a
processor is never asked while a row is held. Times are epoch milliseconds
and a ``LocalDate`` is an epoch-day number.
"""
import sys

from sqlalchemy import delete, select

from slate import clock, db, ids, web, zones
from slate.booking import availability, queries, slot_engine, states, waitlists
from slate.catalog import catalog
from slate.domain import Appointment, AppointmentParty, GroupSlot, Location, Provider, Service, SlotClaim
from slate.live import live_hub
from slate.pay import payments
from slate.pay.payment_provider import PaymentDeclinedError
from slate.push import notifier
from slate.web import Status

AUTHORIZE_AHEAD = 6 * 86400000
HOUR = 3600000


class _Plan:
    def __init__(self):
        self.method_id = ""
        self.amount = 0
        self.currency = ""
        self.description = ""
        self.pending = False
        self.authorize_now = False


class _Settle:
    def __init__(self):
        self.id = ""
        self.was = ""
        self.reference = ""
        self.take = 0


# ---------------------------------------------------------------- reading

def upcoming(s, client):
    return dtos(s, queries.upcoming(s, client, clock.wall()))


def history(s, client):
    # Intentional cap: the history screen shows the most recent 100 visits
    # (startsAt desc, id desc).
    return dtos(s, queries.history(s, client, clock.wall(), 100))


def mine(s, client, id_):
    return dto(s, _own(s, client, id_))


def any_(s, id_):
    return dto(s, _found(s, id_))


def dtos(s, rows):
    business = catalog.main(s)
    return [dto(s, a, business) for a in rows]


# ---------------------------------------------------------------- holding

def hold(s, client, client_name, ask):
    if ask is None:
        raise Status(400, "Nothing to hold")
    try:
        held = _place_hold(s, client, client_name, ask)
        s.commit()
    except Status:
        s.rollback()
        raise
    except Exception:
        s.rollback()
        _taken(s, client, web.string(ask, "serviceId"), web.string(ask, "locationId"), web.number(ask, "start"))
        raise
    _changed(s, held, None)
    return held


def _place_hold(s, client, client_name, ask):
    business = catalog.main(s)
    service = catalog.offered(s, web.string(ask, "serviceId"))
    location = catalog.open_location(s, web.string(ask, "locationId"))
    now = clock.wall()
    a = Appointment(id=ids.next_id(), service_id=service.id, location_id=location.id, client=client,
                    client_name=ids.clip(client_name, 120), state=states.HELD,
                    hold_expires_at=now + business.hold_minutes * 60000, price_cents=service.price_cents,
                    deposit_cents=service.price_cents * deposit(business, service) // 100,
                    currency=business.currency, payment_state=states.PAY_NONE, online=1 if service.online else 0,
                    share_token=ids.next_id(), reminded_at=0, created_at=now, updated_at=now, note="",
                    method_id="", payment_ref="", meeting_url="", group_key="", cancel_reason="",
                    rescheduled_from="", starts_at=0, ends_at=0, block_start=0, block_end=0)
    if service.online:
        a.meeting_url = "https://meet.example.com/slate-" + a.id
    _place(s, a, business, service, location, web.number(ask, "start"), _required(web.strings(ask, "providers")),
           now)
    s.add(a)
    s.flush()
    return dto(s, a, business)


# -------------------------------------------------------------- confirming

def confirm(s, client, id_, how):
    plan = _plan_confirm(s, client, id_, None if how is None else web.string(how, "methodId"))
    s.commit()
    reference = ""
    if plan.authorize_now:
        try:
            reference = payments.authorize(s, "slate-" + id_, client, plan.method_id, plan.amount, plan.currency,
                                           plan.description)
        except PaymentDeclinedError as declined:
            s.rollback()
            raise Status(402, str(declined))
        s.commit()
    try:
        done = _finish_confirm(s, client, id_, plan, reference, how)
        s.commit()
    except Status:
        s.rollback()
        _let_go(reference)
        raise
    _changed(s, done, notifier.BOOKED)
    return done


def _plan_confirm(s, client, id_, wanted):
    a = _own(s, client, id_)
    if a.state != states.HELD:
        raise Status(409, "That booking is already " + a.state.replace("_", " "))
    if a.hold_expires_at < clock.wall():
        raise Status(409, "The hold ran out. Pick the time again")
    business = catalog.main(s)
    plan = _Plan()
    plan.currency = a.currency
    plan.amount = hold_amount(a, business)
    plan.description = "Deposit for " + _service_name(s, a.service_id)
    if plan.amount > 0:
        plan.method_id = payments.choose(s, client, wanted)[0]
        if plan.method_id == payments.CASH:
            # Paid in person: there is nothing to hold.
            plan.amount = 0
    plan.pending = plan.amount > 0 and a.starts_at - clock.wall() > AUTHORIZE_AHEAD
    plan.authorize_now = plan.amount > 0 and not plan.pending
    return plan


def _finish_confirm(s, client, id_, plan, reference, how):
    now = clock.wall()
    if queries.move(s, id_, states.HELD, states.CONFIRMED, now) == 0:
        raise Status(409, "The hold ran out. Pick the time again")
    a = _own(s, client, id_)
    s.refresh(a)
    a.state = states.CONFIRMED
    a.updated_at = now
    if plan.amount > 0:
        a.method_id = plan.method_id
        a.payment_ref = reference
        a.payment_state = states.PAY_PENDING if plan.pending else states.PAY_AUTHORIZED
    else:
        a.deposit_cents = 0
    note = None if how is None else web.string(how, "note")
    if note is not None:
        a.note = ids.clip(note.strip(), 500)
    guests = None if how is None else web.strings(how, "guests")
    if guests is not None:
        for i in range(min(len(guests), 8)):
            guest = "" if guests[i] is None else guests[i].strip()
            if len(guest) > 0:
                _party(s, a.id, states.GUEST, ids.clip(guest, 190), ids.clip(guest, 120))
    s.flush()
    return dto(s, a, catalog.main(s))


# ------------------------------------------------------------------ moving

def reschedule(s, client, id_, to):
    if to is None:
        raise Status(400, "Say when to move it to")
    before = _own(s, client, id_)
    service_id, location_id = before.service_id, before.location_id
    old_day = _day(s, before)
    stale = [None]
    try:
        moved = _move(s, client, id_, to, stale)
        s.commit()
    except Status:
        s.rollback()
        raise
    except Exception:
        s.rollback()
        _taken(s, client, service_id, location_id, web.number(to, "start"))
        raise
    _let_go(stale[0])
    live_hub.slots_changed(service_id, old_day)
    _changed(s, moved, notifier.CHANGED)
    return moved


def _move(s, client, id_, to, stale):
    a = _own(s, client, id_)
    business = catalog.main(s)
    if a.state != states.CONFIRMED and a.state != states.HELD:
        raise Status(409, "Only an upcoming booking can be moved")
    now = clock.wall()
    if now > a.starts_at - business.reschedule_hours * HOUR:
        raise Status(409, "It is too close to the start to move it. Call to change it")
    who = _required(web.strings(to, "providers"))
    if not who:
        who = _provider_refs(s, a.id)
    _free(s, a)
    s.execute(delete(AppointmentParty).where(AppointmentParty.appointment_id == a.id))
    service = catalog.offered(s, a.service_id)
    location = catalog.open_location(s, a.location_id)
    _place(s, a, business, service, location, web.number(to, "start"), who, now)
    # A card hold lapses after about a week, so one placed for the old start
    # cannot last to a start moved further out than that. Go back to
    # pending; authorize_due places a fresh hold when the new start is
    # close, and reschedule releases the old one once this commits.
    if a.payment_state == states.PAY_AUTHORIZED and a.starts_at - now > AUTHORIZE_AHEAD:
        stale[0] = a.payment_ref
        a.payment_ref = ""
        a.payment_state = states.PAY_PENDING
    a.reminded_at = 0
    a.updated_at = now
    s.flush()
    return dto(s, a, business)


# --------------------------------------------------------------- cancelling

def cancel_by_client(s, client, id_, why):
    _own(s, client, id_)
    return _cancel(s, id_, True, "" if why is None else web.string(why, "reason"))


def cancel_by_business(s, provider, owner, id_, why):
    _check_works(s, provider, owner, id_)
    return _cancel(s, id_, False, "" if why is None else web.string(why, "reason"))


def _cancel(s, id_, by_client, reason):
    try:
        settle = _cancel_tx(s, id_, by_client, reason)
        s.commit()
    except Exception:
        s.rollback()
        raise
    _settle(s, settle)
    done = any_(s, id_)
    _changed(s, done, notifier.CANCELLED)
    waitlists.freed(s, done["serviceId"], _provider_names(done), done["start"])
    return done


def _cancel_tx(s, id_, by_client, reason):
    a = _found(s, id_)
    was = a.state
    if was != states.CONFIRMED and was != states.HELD:
        raise Status(409, "That booking is already " + was.replace("_", " "))
    now = clock.wall()
    if queries.move(s, id_, was, states.CANCELLED, now) == 0:
        raise Status(409, "That booking just changed. Look again")
    business = catalog.main(s)
    late = by_client and now > a.starts_at - business.cancel_hours * HOUR
    a.state = states.CANCELLED
    a.cancel_reason = ids.clip(("" if reason is None else reason).strip(), 200)
    a.updated_at = now
    _free(s, a)
    settle = _settlement(a, a.deposit_cents if late else 0)
    s.flush()
    return settle


# ------------------------------------------------------------------ finishing

def complete(s, provider, owner, id_):
    return _finish(s, provider, owner, id_, states.COMPLETED)


def no_show(s, provider, owner, id_):
    return _finish(s, provider, owner, id_, states.NO_SHOW)


def _finish(s, provider, owner, id_, state):
    _check_works(s, provider, owner, id_)
    try:
        settle = _finish_tx(s, id_, state)
        s.commit()
    except Exception:
        s.rollback()
        raise
    _settle(s, settle)
    done = any_(s, id_)
    _changed(s, done, None)
    return done


def _finish_tx(s, id_, state):
    a = _found(s, id_)
    if a.starts_at > clock.wall():
        raise Status(409, "It has not started yet")
    now = clock.wall()
    if queries.move(s, id_, states.CONFIRMED, state, now) == 0:
        raise Status(409, "Only a confirmed booking can be finished")
    a.state = state
    a.updated_at = now
    take = (max(a.deposit_cents, no_show_fee(a, catalog.main(s))) if state == states.NO_SHOW
            else a.deposit_cents)
    settle = _settlement(a, take)
    s.flush()
    return settle


# --------------------------------------------------------------------- jobs

def sweep_holds(s):
    """Hands back the holds that ran out, and says their times are free."""
    now = clock.wall()
    freed = []
    for a in queries.lapsed_holds(s, now):
        if queries.move(s, a.id, states.HELD, states.CANCELLED, now) == 0:
            continue
        a.state = states.CANCELLED
        a.cancel_reason = "The hold ran out"
        a.updated_at = now
        _free(s, a)
        s.flush()
        freed.append((a.service_id, _day(s, a)))
    s.commit()
    for service_id, day in freed:
        live_hub.slots_changed(service_id, day)


def authorize_due(s):
    """Places the deposit hold of a booking whose start came close."""
    due = queries.to_authorize(s, clock.wall() + AUTHORIZE_AHEAD)
    business = catalog.main(s)
    work = [(a.id, a.client, a.method_id, hold_amount(a, business), a.currency, a.service_id, a.updated_at,
             a.starts_at) for a in due]
    s.commit()
    for id_, client, method_id, amount, currency, service_id, updated_at, starts_at in work:
        reference = ""
        state = states.PAY_AUTHORIZED
        try:
            # Keyed by the last change, not the start: a booking moved out and
            # back to the same start must not get its released hold back from
            # an idempotent processor.
            reference = payments.authorize(s, "slate-" + id_ + "-" + str(updated_at), client, method_id, amount,
                                           currency, "Deposit for " + _service_name(s, service_id))
        except IOError as failed:
            sys.stderr.write("deposit hold for %s failed: %s\n" % (id_, failed))
            state = states.PAY_FAILED
        s.commit()
        if not _record_payment(s, id_, states.PAY_PENDING, state, reference, starts_at):
            _let_go(reference)
        elif state == states.PAY_FAILED:
            notifier.tell(s, client, notifier.PAYMENT, id_, "Your card was refused",
                          "Add another card to keep your booking for " + _service_name(s, service_id))


def remind(s):
    """Tells each client whose booking is coming up, once."""
    business = catalog.main(s)
    now = clock.wall()
    due = queries.to_remind(s, now, now + business.reminder_hours * HOUR, 0)
    work = []
    for a in due:
        a.reminded_at = now
        work.append((a.id, a.client, a.service_id, a.location_id))
    s.commit()
    for id_, client, service_id, location_id in work:
        notifier.tell(s, client, notifier.REMINDER, id_, _service_name(s, service_id) + " is coming up",
                      "See you at " + _location_name(s, location_id))


# ---------------------------------------------------------------- internals

def _place(s, a, business, service, location, start, required, now):
    candidates = availability.candidates_of(s, service, required)
    for p in candidates:
        db.hold(s, Provider, p.username)
    zone = zones.zone_of(location.time_zone)
    day = zones.local(zone, start)[0]
    request = availability.build_request(s, business, service, location, day, candidates, required, a.client, now,
                                         a.id)
    if start not in request.starts:
        raise Status(400, "That is not a start this day offers")
    request.starts = [start]
    request.explain = True
    result = slot_engine.evaluate(request)
    slot = result.at(start)
    if slot is None:
        raise Status(409, say(result.reason(start)))
    a.starts_at = start
    a.ends_at = slot.end
    a.block_start = start - service.buffer_before * 60000
    a.block_end = slot.end + service.buffer_after * 60000
    refs = []
    for username in slot.providers:
        refs.append(username)
        _party(s, a.id, states.PROVIDER, username, _display_name(candidates, username))
    if len(slot.resource_id) > 0:
        refs.append(slot.resource_id)
        _party(s, a.id, states.RESOURCE, slot.resource_id, slot.resource_id)
    if service.capacity > 1:
        key = slot_engine.group_key(service.id, slot.providers[0], start)
        a.group_key = key
        if key in request.group_seats:
            if queries.take(s, key) == 0:
                raise Status(409, say(slot_engine.GROUP_FULL))
            return
        s.flush()
        group = s.get(GroupSlot, key)
        if group is not None:
            # Every seat of an earlier slot was given back; it is opened again.
            if queries.take(s, key) == 0:
                raise Status(409, say(slot_engine.GROUP_FULL))
        else:
            s.add(GroupSlot(id=key, appointment_id=a.id, seats=1, capacity=service.capacity))
            s.flush()
        _claim(s, key, refs, a.block_start, a.block_end)
        return
    a.group_key = ""
    _claim(s, a.id, refs, a.block_start, a.block_end)


def _claim(s, owner, refs, from_, to):
    for ref in refs:
        # Cell numbers, not millis: the last cell is the one `to - 1` is in.
        last = slot_engine.cell(to - 1)
        for cell in range(slot_engine.cell(from_), last + 1):
            s.add(SlotClaim(id=ref + "|" + str(cell), appointment_id=owner, ref=ref, cell=cell))
    s.flush()


def _free(s, a):
    if len(a.group_key) == 0:
        s.execute(delete(SlotClaim).where(SlotClaim.appointment_id == a.id))
        return
    queries.give(s, a.group_key)
    seats = s.scalar(select(GroupSlot.seats).where(GroupSlot.id == a.group_key))
    if seats is None or seats == 0:
        s.execute(delete(SlotClaim).where(SlotClaim.appointment_id == a.group_key))


def _taken(s, client, service_id, location_id, start):
    """Someone else got there first, or the failure is real: the first is
    the client's to be told, the second is raised on."""
    if not _still_free(s, client, service_id, location_id, start):
        raise Status(409, "Someone just took that time. Pick another")


def _still_free(s, client, service_id, location_id, start):
    try:
        business = catalog.main(s)
        service = catalog.offered(s, service_id)
        location = catalog.open_location(s, location_id)
        day = zones.local(zones.zone_of(location.time_zone), start)[0]
        request = availability.build_request(s, business, service, location, day,
                                             availability.candidates_of(s, service, []), [], client,
                                             clock.wall(), None)
        request.starts = [start]
        return slot_engine.evaluate(request).at(start) is not None
    except Status:
        return False
    finally:
        s.rollback()


def _settlement(a, take):
    settle = _Settle()
    settle.id = a.id
    settle.was = a.payment_state
    if a.payment_state == states.PAY_AUTHORIZED:
        settle.reference = a.payment_ref
        settle.take = take
    elif a.payment_state == states.PAY_PENDING:
        # Never placed: there is nothing to take or let go.
        a.payment_state = states.PAY_NONE
        settle.was = ""
    else:
        settle.was = ""
    return settle


def _settle(s, settle):
    if len(settle.was) == 0:
        return
    try:
        if settle.take > 0:
            payments.capture(settle.reference, settle.take)
            state = states.PAY_CAPTURED
        else:
            payments.release(settle.reference)
            state = states.PAY_RELEASED
    except IOError as failed:
        # Left for the owner to settle by hand: the hold lapses by itself
        # when it was a release, and a capture can be asked for again.
        sys.stderr.write("deposit of %s not settled: %s\n" % (settle.id, failed))
        state = states.PAY_FAILED
    _record_payment(s, settle.id, settle.was, state, None, None)


def _record_payment(s, id_, from_, to, reference, placed_for):
    a = s.get(Appointment, id_)
    if a is not None:
        s.refresh(a)
    if a is None or from_ != a.payment_state:
        s.rollback()
        return False
    if placed_for is not None and placed_for != a.starts_at:
        # Moved while the hold was being placed: a hold for the old start may
        # lapse before the new one. The caller releases it, and the booking
        # stays pending for the next round.
        s.rollback()
        return False
    if from_ == states.PAY_PENDING and a.state != states.CONFIRMED:
        # Cancelled while the hold was being placed.
        s.rollback()
        return False
    a.payment_state = to
    if reference is not None:
        a.payment_ref = reference
    a.updated_at = clock.wall()
    s.flush()
    s.commit()
    return True


def _let_go(reference):
    if reference is None or len(reference) == 0:
        return
    try:
        payments.release(reference)
    except IOError as failed:
        # An unused hold lapses at the processor by itself.
        sys.stderr.write("unused deposit hold not released: %s\n" % failed)


def _changed(s, a, kind):
    who = _provider_names(a)
    live_hub.appointment_changed([a["client"]] + who, a["id"], a["state"])
    live_hub.slots_changed(a["serviceId"], _local_day(s, a["start"], a["locationId"]))
    for provider in who:
        live_hub.schedule_changed(provider)
        if kind is not None:
            notifier.tell(s, provider, notifier.CALENDAR, a["id"], _title(kind, a["serviceName"]), a["clientName"])
    if kind == notifier.CHANGED or kind == notifier.BOOKED:
        notifier.tell(s, a["client"], kind, a["id"], _title(kind, a["serviceName"]), a["locationName"])


def _title(kind, service):
    if kind == notifier.BOOKED:
        return service + " booked"
    if kind == notifier.CHANGED:
        return service + " moved"
    return service + " cancelled"


def _provider_names(a):
    return [p["ref"] for p in a["parties"] if p["kind"] == states.PROVIDER]


def _check_works(s, provider, owner, id_):
    _found(s, id_)
    if owner:
        return
    if provider not in _provider_refs(s, id_):
        raise Status(404, "No such appointment")


def _own(s, client, id_):
    a = None
    if id_:
        a = s.scalar(select(Appointment).where(Appointment.id == id_, Appointment.client == client))
    if a is None:
        raise Status(404, "No such appointment")
    return a


def _found(s, id_):
    a = None if not id_ else s.get(Appointment, id_)
    if a is None:
        raise Status(404, "No such appointment")
    return a


def _provider_refs(s, id_):
    return [p.ref for p in s.scalars(select(AppointmentParty).where(AppointmentParty.appointment_id == id_))
            if p.kind == states.PROVIDER]


def _party(s, appointment_id, kind, ref, name):
    s.add(AppointmentParty(id=ids.next_id(), appointment_id=appointment_id, kind=kind, ref=ref, name=name))
    s.flush()


def dto(s, a, business=None):
    if business is None:
        business = catalog.main(s)
    service = s.get(Service, a.service_id)
    who = [{"kind": p.kind, "ref": p.ref, "name": p.name}
           for p in s.scalars(select(AppointmentParty).where(AppointmentParty.appointment_id == a.id))]
    start = a.starts_at
    return {"id": a.id, "serviceId": a.service_id, "serviceName": "" if service is None else service.name,
            "locationId": a.location_id, "locationName": _location_name(s, a.location_id), "client": a.client,
            "clientName": a.client_name, "start": start, "end": a.ends_at, "blockStart": a.block_start,
            "blockEnd": a.block_end, "state": a.state, "holdExpiresAt": a.hold_expires_at,
            "priceCents": a.price_cents, "depositCents": a.deposit_cents, "currency": a.currency,
            "paymentState": a.payment_state, "note": a.note, "online": bool(a.online),
            "meetingUrl": a.meeting_url, "parties": who,
            "freeCancelUntil": start - business.cancel_hours * HOUR,
            "rescheduleUntil": start - business.reschedule_hours * HOUR,
            "icsUrl": "/ics/a/" + a.share_token + ".ics", "color": "" if service is None else service.color}


def _service_name(s, id_):
    svc = s.get(Service, id_)
    return "Your appointment" if svc is None else svc.name


def _location_name(s, id_):
    loc = s.get(Location, id_)
    return "" if loc is None else loc.name


def _day(s, a):
    return _local_day(s, a.starts_at, a.location_id)


def _local_day(s, start, location_id):
    loc = s.get(Location, location_id)
    zone = catalog.zone_of_business(s) if loc is None else zones.zone_of(loc.time_zone)
    return zones.day_text(zones.local(zone, start)[0])


def deposit(business, service):
    return service.deposit_percent if service.deposit_percent >= 0 else business.deposit_percent


def no_show_fee(a, business):
    return a.price_cents * business.no_show_fee_percent // 100


def hold_amount(a, business):
    if a.deposit_cents <= 0:
        return 0
    return max(a.deposit_cents, no_show_fee(a, business))


def _required(named):
    out = []
    if named is None:
        return out
    for n in named:
        one = "" if n is None else n.strip()
        if len(one) > 0 and one != catalog.ANY and one not in out:
            out.append(one)
    return out


def _display_name(candidates, username):
    for c in candidates:
        if c.username == username:
            return c.display_name
    return username


def say(reason):
    if reason == slot_engine.TOO_SOON:
        return "That is too soon to book"
    if reason == slot_engine.TOO_FAR:
        return "That is further ahead than bookings open"
    if reason == slot_engine.OUTSIDE_HOURS:
        return "Nobody is working then"
    if reason in (slot_engine.BOOKED, slot_engine.TIME_OFF, slot_engine.CALENDAR):
        return "That time is taken"
    if reason == slot_engine.TRAVEL:
        return "There is not enough time to travel between locations"
    if reason == slot_engine.DAY_FULL:
        return "That day is fully booked"
    if reason == slot_engine.NEEDS_BREAK:
        return "That time is kept for a break"
    if reason in (slot_engine.LEAVES_GAP, slot_engine.NOT_ADJACENT):
        return "That time would leave a gap too short to book. Try a time next to another booking"
    if reason == slot_engine.NO_RESOURCE:
        return "Every room is in use then"
    if reason == slot_engine.CLIENT_BUSY:
        return "You already have a booking then"
    if reason == slot_engine.CLIENT_GAP:
        return "That is too close to another of your bookings"
    if reason == slot_engine.CLIENT_DAY_FULL:
        return "You already have as many bookings that day as you can"
    if reason == slot_engine.GROUP_FULL:
        return "Every place is taken"
    return "Nobody who offers that is free then"
