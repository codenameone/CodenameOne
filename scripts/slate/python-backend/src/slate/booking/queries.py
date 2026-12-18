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

"""The queries ``AppointmentRepository``, ``GroupSlotRepository`` and
``WaitlistRepository`` declare, which are more than a lookup by key."""
from sqlalchemy import func, select, update

from slate.domain import Appointment, AppointmentParty, GroupSlot, Waitlist

LIVE = ("HELD", "CONFIRMED")
TAKES_TIME = ("HELD", "CONFIRMED", "COMPLETED", "NO_SHOW")


def upcoming(s, client, now):
    return list(s.scalars(select(Appointment).where(
        Appointment.client == client, Appointment.ends_at > now, Appointment.state.in_(LIVE))
        .order_by(Appointment.starts_at.asc(), Appointment.id.asc())))


def history(s, client, now, limit):
    return list(s.scalars(select(Appointment).where(
        Appointment.client == client,
        (Appointment.ends_at <= now) | Appointment.state.in_(("CANCELLED", "COMPLETED", "NO_SHOW")))
        .order_by(Appointment.starts_at.desc(), Appointment.id.desc()).limit(limit)))


def between_for(s, start, end, refs):
    mine = select(AppointmentParty.appointment_id).where(AppointmentParty.ref.in_(refs))
    return list(s.scalars(select(Appointment).where(
        Appointment.state.in_(TAKES_TIME), Appointment.block_start < end, Appointment.block_end > start,
        Appointment.id.in_(mine)).order_by(Appointment.id)))


def client_between(s, client, start, end):
    return list(s.scalars(select(Appointment).where(
        Appointment.client == client, Appointment.state.in_(("HELD", "CONFIRMED", "COMPLETED")),
        Appointment.starts_at < end, Appointment.ends_at > start).order_by(Appointment.id)))


def for_provider(s, provider, start, end):
    mine = select(AppointmentParty.appointment_id).where(
        AppointmentParty.ref == provider, AppointmentParty.kind == "PROVIDER")
    return list(s.scalars(select(Appointment).where(
        Appointment.id.in_(mine), Appointment.block_start < end, Appointment.block_end > start)
        .order_by(Appointment.starts_at.asc(), Appointment.id.asc())))


def lapsed_holds(s, now):
    return list(s.scalars(select(Appointment).where(
        Appointment.state == "HELD", Appointment.hold_expires_at < now).order_by(Appointment.id)))


def to_remind(s, now, until, never):
    return list(s.scalars(select(Appointment).where(
        Appointment.state == "CONFIRMED", Appointment.reminded_at == never, Appointment.starts_at > now,
        Appointment.starts_at <= until).order_by(Appointment.id)))


def to_authorize(s, until):
    return list(s.scalars(select(Appointment).where(
        Appointment.state == "CONFIRMED", Appointment.payment_state == "PENDING",
        Appointment.starts_at <= until).order_by(Appointment.id)))


def spent(s, client):
    total = s.scalar(select(func.sum(Appointment.deposit_cents)).where(
        Appointment.client == client, Appointment.payment_state == "CAPTURED"))
    return 0 if total is None else int(total)


def started(s, start, end):
    return list(s.scalars(select(Appointment).where(
        Appointment.starts_at >= start, Appointment.starts_at < end).order_by(Appointment.id)))


def move(s, id_, from_state, to_state, now):
    """The conditional state change: answers how many rows it moved."""
    s.flush()
    out = s.execute(update(Appointment).where(Appointment.id == id_, Appointment.state == from_state)
                    .values(state=to_state, updated_at=now)).rowcount
    return out


def take(s, key):
    s.flush()
    out = s.execute(update(GroupSlot).where(GroupSlot.id == key, GroupSlot.seats < GroupSlot.capacity)
                    .values(seats=GroupSlot.seats + 1)).rowcount
    return out


def give(s, key):
    s.flush()
    out = s.execute(update(GroupSlot).where(GroupSlot.id == key, GroupSlot.seats > 0)
                    .values(seats=GroupSlot.seats - 1)).rowcount
    return out


def move_wait(s, id_, from_state, to_state, now):
    s.flush()
    out = s.execute(update(Waitlist).where(Waitlist.id == id_, Waitlist.state == from_state)
                    .values(state=to_state, updated_at=now)).rowcount
    return out
