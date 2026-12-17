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

"""``SlotEngineTest``: the rules that decide whether a start is offered,
without a database."""
from datetime import date

from slate import zones
from slate.booking import availability, slot_engine as se
from slate.booking.slot_engine import Busy, Party, Request, Res, Shift

MIN = se.MINUTE
EPOCH = date(1970, 1, 1)


def epoch_day(y, m, d):
    return (date(y, m, d) - EPOCH).days


DAY = epoch_day(2030, 1, 7) * 86400000
HERE = "loc-main"
THERE = "loc-north"


def at(hour, minute):
    return DAY + (hour * 60 + minute) * MIN


def party(id_):
    p = Party()
    p.id = id_
    p.shifts.append(Shift(at(9, 0), at(17, 0), HERE))
    return p


def booked(start, end):
    return Busy(start, end, se.KIND_APPOINTMENT, HERE, "")


def request(*parties):
    r = Request()
    r.rules.now = DAY - 86400000
    r.rules.horizon_days = 60
    r.need.service_id = "svc"
    r.need.location_id = HERE
    r.need.minutes = 60
    for p in parties:
        r.providers.append(p)
    return r


def reason(r, start):
    r.starts = [start]
    return se.evaluate(r).reason(start)


def test_a_start_inside_the_shift_is_offered():
    r = request(party("a"))
    assert reason(r, at(9, 0)) == se.OK
    assert reason(r, at(16, 0)) == se.OK
    # Ending a minute past the shift is outside it.
    assert reason(r, at(16, 5)) == se.OUTSIDE_HOURS
    assert reason(r, at(8, 30)) == se.OUTSIDE_HOURS


def test_notice_and_horizon_bound_the_start():
    r = request(party("a"))
    r.rules.now = at(9, 0)
    r.rules.min_notice_minutes = 120
    assert reason(r, at(10, 55)) == se.TOO_SOON
    assert reason(r, at(11, 0)) == se.OK
    r.rules.now = DAY - 3 * 86400000
    r.rules.min_notice_minutes = 0
    r.rules.horizon_days = 2
    assert reason(r, at(10, 0)) == se.TOO_FAR


def test_busy_time_says_what_kind_it_is():
    a = party("a")
    a.busy.append(booked(at(10, 0), at(11, 0)))
    a.busy.append(Busy(at(12, 0), at(13, 0), se.KIND_TIME_OFF, "", ""))
    a.busy.append(Busy(at(14, 0), at(15, 0), se.KIND_CALENDAR, "", ""))
    r = request(a)
    assert reason(r, at(10, 30)) == se.BOOKED
    assert reason(r, at(11, 30)) == se.TIME_OFF
    assert reason(r, at(14, 59)) == se.CALENDAR
    # Touching is not overlapping.
    assert reason(r, at(11, 0)) == se.OK
    assert reason(r, at(13, 0)) == se.OK


def test_buffers_are_time_the_provider_is_not_free():
    a = party("a")
    a.busy.append(booked(at(11, 0), at(12, 0)))
    r = request(a)
    r.need.buffer_after = 15
    # 10:00 to 11:00 plus 15 minutes of clean-up runs into the 11:00.
    assert reason(r, at(10, 0)) == se.BOOKED
    assert reason(r, at(9, 45)) == se.OK
    # And a buffer cannot run past the end of the shift.
    assert reason(r, at(16, 0)) == se.OUTSIDE_HOURS


def test_a_gap_too_short_to_sell_is_not_left():
    a = party("a")
    a.busy.append(booked(at(11, 0), at(12, 0)))
    r = request(a)
    r.rules.min_usable_gap_minutes = 30
    # 09:45 to 10:45 leaves 09:00-09:45 (fine) and 10:45-11:00 (15 minutes).
    assert reason(r, at(9, 45)) == se.LEAVES_GAP
    assert reason(r, at(10, 0)) == se.OK
    assert reason(r, at(12, 15)) == se.LEAVES_GAP
    assert reason(r, at(12, 30)) == se.OK


def test_tight_packing_offers_only_starts_that_touch_something():
    a = party("a")
    a.busy.append(booked(at(12, 0), at(13, 0)))
    r = request(a)
    r.rules.tight = True
    assert reason(r, at(9, 0)) == se.OK
    assert reason(r, at(11, 0)) == se.OK
    assert reason(r, at(13, 0)) == se.OK
    assert reason(r, at(16, 0)) == se.OK
    assert reason(r, at(10, 0)) == se.NOT_ADJACENT


def test_a_daily_cap_and_a_maximum_run_are_kept():
    a = party("a")
    a.max_per_day = 3
    a.appointments_today = 3
    assert reason(request(a), at(10, 0)) == se.DAY_FULL
    b = party("b")
    b.max_continuous_minutes = 120
    b.break_minutes = 15
    b.busy.append(booked(at(9, 0), at(10, 0)))
    b.busy.append(booked(at(10, 0), at(11, 0)))
    r = request(b)
    # A third hour back to back is three hours without a break.
    assert reason(r, at(11, 0)) == se.NEEDS_BREAK
    assert reason(r, at(11, 10)) == se.NEEDS_BREAK
    assert reason(r, at(11, 15)) == se.OK


def test_travel_between_locations_is_time_the_provider_is_not_free():
    a = party("a")
    a.shifts.clear()
    a.shifts.append(Shift(at(9, 0), at(12, 0), THERE))
    a.shifts.append(Shift(at(12, 0), at(17, 0), HERE))
    a.busy.append(Busy(at(11, 0), at(12, 0), se.KIND_APPOINTMENT, THERE, ""))
    r = request(a)
    r.travel(HERE, THERE, 20)
    assert reason(r, at(12, 0)) == se.TRAVEL
    assert reason(r, at(12, 15)) == se.TRAVEL
    assert reason(r, at(12, 20)) == se.OK


def test_the_clients_own_day_counts():
    r = request(party("a"))
    r.rules.client_gap_minutes = 30
    r.client.append(Busy(at(12, 0), at(13, 0), se.KIND_APPOINTMENT, "", ""))
    assert reason(r, at(12, 30)) == se.CLIENT_BUSY
    assert reason(r, at(13, 15)) == se.CLIENT_GAP
    assert reason(r, at(13, 30)) == se.OK
    r.rules.client_per_day = 1
    r.client_appointments_today = 1
    assert reason(r, at(15, 0)) == se.CLIENT_DAY_FULL


def test_a_slot_goes_to_the_least_booked_provider_and_a_named_one_is_kept():
    a = party("a")
    a.appointments_today = 4
    b = party("b")
    b.appointments_today = 1
    r = request(a, b)
    r.starts = [at(10, 0)]
    assert se.evaluate(r).at(at(10, 0)).providers[0] == "b"
    r.required.append("a")
    assert se.evaluate(r).at(at(10, 0)).providers[0] == "a"
    a.busy.append(booked(at(10, 0), at(11, 0)))
    # Someone else free is no answer when the client asked for "a".
    assert se.evaluate(r).at(at(10, 0)) is None


def test_two_providers_are_needed_at_once_for_a_joint_service():
    a = party("a")
    b = party("b")
    b.busy.append(booked(at(10, 0), at(11, 0)))
    r = request(a, b)
    r.need.providers_needed = 2
    assert reason(r, at(9, 0)) == se.OK
    assert reason(r, at(10, 0)) == se.NOT_ENOUGH_PROVIDERS
    r.starts = [at(9, 0)]
    assert len(se.evaluate(r).at(at(9, 0)).providers) == 2


def test_a_resource_is_needed_and_taken_once():
    r = request(party("a"))
    r.need.resource_kind = "Chair"
    chair = Res()
    chair.id = "res-1"
    chair.busy.append(booked(at(10, 0), at(11, 0)))
    r.resources.append(chair)
    assert reason(r, at(10, 0)) == se.NO_RESOURCE
    r.starts = [at(11, 0)]
    assert se.evaluate(r).at(at(11, 0)).resource_id == "res-1"


def test_a_group_slot_is_joined_until_it_is_full():
    a = party("a")
    key = se.group_key("svc", "a", at(10, 0))
    # The first seat's own claim is not busy time for the next seat.
    a.busy.append(Busy(at(10, 0), at(11, 0), se.KIND_APPOINTMENT, HERE, key))
    r = request(a)
    r.need.capacity = 4
    r.group_seats[key] = 3
    r.starts = [at(10, 0)]
    result = se.evaluate(r)
    assert result.at(at(10, 0)) is not None
    assert result.at(at(10, 0)).seats_left == 1
    # Another start in the middle of the class is still booked time.
    assert reason(r, at(10, 30)) == se.BOOKED
    r.group_seats[key] = 4
    assert reason(r, at(10, 0)) == se.GROUP_FULL


def test_explain_gives_a_verdict_per_provider():
    a = party("a")
    b = party("b")
    b.busy.append(booked(at(10, 0), at(11, 0)))
    r = request(a, b)
    r.explain = True
    r.starts = [at(10, 0)]
    result = se.evaluate(r)
    assert len(result.verdicts) == 2
    assert result.verdicts[0].reason == se.OK
    assert result.verdicts[1].reason == se.BOOKED


def test_starts_follow_the_local_clock_across_a_daylight_saving_change():
    london = zones.zone_of("Europe/London")
    # The clocks go forward at 01:00 on 2030-03-31: 01:00 to 01:59 never happen.
    spring = availability.starts(epoch_day(2030, 3, 31), london, 60)
    assert len(spring) == 23
    # They go back at 02:00 on 2030-10-27, and 01:00 is one start, not two.
    autumn = availability.starts(epoch_day(2030, 10, 27), london, 60)
    assert len(autumn) == 24
    for i in range(1, len(autumn)):
        assert autumn[i] > autumn[i - 1]
    # 09:00 local in summer is 08:00 UTC.
    assert zones.at(epoch_day(2030, 7, 1), 9 * 60, london) == epoch_day(2030, 7, 1) * 86400000 + 8 * 60 * MIN
