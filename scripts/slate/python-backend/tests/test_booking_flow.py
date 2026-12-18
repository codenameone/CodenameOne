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

"""``BookingFlowTest``: holding, confirming, moving and cancelling, against
the real database."""
import threading

import pytest

import api
from api import DAY, LOCATION, account, day_ahead, days_ahead, new_provider, new_service, within
from slate import clock, db
from slate.booking import availability, bookings, states
from slate.domain import Service
from slate.pay import payments
from slate.web import Status

CONFIRM = {"methodId": "", "note": "", "meetingUrl": None}


class Flow:
    def __init__(self, deposit_percent):
        self.service = new_service(60)
        if deposit_percent > 0:
            def save(s):
                s.get(Service, self.service.id).deposit_percent = deposit_percent
            within(save)
        self.provider = new_provider(self.service)

    def ask(self, start):
        return {"serviceId": self.service.id, "locationId": LOCATION, "start": start, "providers": [self.provider]}

    def hold(self, client, name, start):
        return within(lambda s: bookings.hold(s, client, name, self.ask(start)))

    def confirm(self, client, id_, how=CONFIRM):
        return within(lambda s: bookings.confirm(s, client, id_, how))

    def cancel(self, client, id_):
        return within(lambda s: bookings.cancel_by_client(s, client, id_, {"reason": ""}))

    def reschedule(self, client, id_, start):
        return within(lambda s: bookings.reschedule(s, client, id_, {"start": start, "providers": [self.provider]}))

    def offered(self, client, start, days):
        day = within(lambda s: availability.day_slots(s, client, self.service.id, LOCATION, day_ahead(days),
                                                      self.provider))
        return any(slot["start"] == start for slot in day["slots"])


def client():
    return account("Client")


def card(who):
    def add(s):
        setup = payments.start_setup(s, who, "Client")
        s.commit()
        payments.complete_setup(s, who, setup["id"], {"number": "4242424242424242", "expMonth": 12,
                                                      "expYear": 2040, "cvc": "123", "holder": "Client"})
    within(add)


def status_of(call):
    with pytest.raises(Status) as e:
        call()
    return e.value.code


def test_a_held_slot_is_not_offered_or_held_again_until_it_is_let_go():
    f = Flow(0)
    first = client()
    second = client()
    start = days_ahead(3)
    assert f.offered(second, start, 3)
    held = f.hold(first, "First", start)
    assert held["state"] == states.HELD
    assert not f.offered(second, start, 3)
    assert status_of(lambda: f.hold(second, "Second", start)) == 409
    # Half an hour later overlaps it too.
    assert status_of(lambda: f.hold(second, "Second", start + 30 * 60000)) == 409
    booked = f.confirm(first, held["id"])
    assert booked["state"] == states.CONFIRMED
    assert booked["paymentState"] == states.PAY_NONE
    cancelled = f.cancel(first, held["id"])
    assert cancelled["state"] == states.CANCELLED
    assert f.offered(second, start, 3)
    assert f.hold(second, "Second", start)["state"] == states.HELD


def test_of_many_clients_holding_one_slot_at_once_exactly_one_gets_it():
    f = Flow(0)
    start = days_ahead(4)
    count = 8
    clients = [client() for _ in range(count)]
    won = []
    refused = []
    other = []
    lock = threading.Lock()

    def racer(who):
        # Each request takes the SQLite writer's turn, as the web layer does
        # for a route; on PostgreSQL and MySQL the database decides the race.
        taken = db.begin_exclusive()
        try:
            f.hold(who, "Racer", start)
            with lock:
                won.append(who)
        except Status as e:
            with lock:
                (refused if e.code == 409 else other).append(e)
        except Exception as e:
            with lock:
                other.append(e)
        finally:
            db.end_exclusive(taken)

    threads = [threading.Thread(target=racer, args=(who,)) for who in clients]
    for t in threads:
        t.start()
    for t in threads:
        t.join(30)
    assert not other, "Unexpected: %s" % other
    assert len(won) == 1
    assert len(refused) == count - 1


def test_a_deposit_is_held_when_the_booking_is_near_and_released_on_a_free_cancel():
    f = Flow(50)
    who = client()
    card(who)
    held = f.hold(who, "Client", days_ahead(3))
    assert held["depositCents"] == 2000
    booked = f.confirm(who, held["id"])
    assert booked["paymentState"] == states.PAY_AUTHORIZED
    # Three days out is well before the cancellation window closes.
    assert booked["freeCancelUntil"] > clock.wall()
    cancelled = f.cancel(who, held["id"])
    assert cancelled["paymentState"] == states.PAY_RELEASED


def test_a_deposit_far_ahead_waits_and_cash_holds_nothing():
    f = Flow(50)
    who = client()
    card(who)
    later = f.hold(who, "Client", days_ahead(10))
    assert f.confirm(who, later["id"])["paymentState"] == states.PAY_PENDING
    other = client()
    cash = f.hold(other, "Other", days_ahead(5))
    paid = f.confirm(other, cash["id"], {"methodId": payments.CASH, "note": "", "meetingUrl": None})
    assert paid["paymentState"] == states.PAY_NONE
    assert paid["depositCents"] == 0


def test_a_deposit_hold_is_placed_again_when_the_booking_moves_far_out():
    f = Flow(50)
    who = client()
    card(who)
    held = f.hold(who, "Client", days_ahead(3))
    assert f.confirm(who, held["id"])["paymentState"] == states.PAY_AUTHORIZED
    # A hold placed for three days out would lapse before a start three
    # weeks out, so the move puts the deposit back to pending.
    moved = f.reschedule(who, held["id"], days_ahead(21))
    assert moved["paymentState"] == states.PAY_PENDING


def test_a_reschedule_frees_the_old_time_and_takes_the_new():
    f = Flow(0)
    who = client()
    other = client()
    start = days_ahead(6)
    to = start + 2 * 3600000
    held = f.hold(who, "Client", start)
    f.confirm(who, held["id"])
    moved = f.reschedule(who, held["id"], to)
    assert moved["start"] == to
    assert moved["state"] == states.CONFIRMED
    assert f.offered(other, start, 6)
    assert not f.offered(other, to, 6)


def test_a_client_cannot_touch_someone_elses_booking():
    f = Flow(0)
    owner = client()
    held = f.hold(owner, "Owner", days_ahead(7))
    assert status_of(lambda: f.cancel(client(), held["id"])) == 404
