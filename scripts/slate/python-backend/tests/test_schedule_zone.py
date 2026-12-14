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

"""``ScheduleZoneTest``: a provider's schedule is read in the location's own
time zone, whatever the caller's clock says."""
from slate import clock, zones
from slate.catalog import catalog
from slate.provider import schedules

import api
from api import LOCATION, account, new_provider, new_service, within

DAY = 86400000


def _zone():
    return within(lambda s: zones.zone_of(catalog.locations(s, False)[0].time_zone
                                          if False else _location_zone(s)))


def _location_zone(s):
    from slate.domain import Location
    return s.get(Location, LOCATION).time_zone


def test_a_phone_ahead_of_the_location_gets_its_own_day():
    provider = new_provider(new_service(60))
    zone = _zone()
    day = zones.today(zone) + 3
    nine_there = zones.at(day, 9 * 60, zone)
    # Midnight on a phone one hour ahead of the location: 23:00 the evening
    # before, there.
    phone_midnight = zones.at(day, 0, zone) - 3600000
    s = within(lambda s: schedules.schedule_of(s, provider, phone_midnight, 1))
    found = any(shift["start"] == nine_there for shift in s["shifts"])
    assert found, "the shift at 09:00 on %s is missing from %s" % (zones.day_text(day), s["shifts"])


def test_the_staffing_plan_covers_the_whole_week_and_no_more():
    provider = new_provider(new_service(60))
    zone = _zone()
    following = zones.today(zone) + 7
    # Back to Monday by arithmetic.
    monday = following - (zones.weekday(following) - 1)
    week = within(lambda s: schedules.days(s, zones.day_text(monday), 7))
    capped = within(lambda s: schedules.days(s, zones.day_text(monday), 400))
    mine = None
    for s in week:
        if s["username"] == provider:
            mine = s
    assert mine is not None, "the provider is missing from the plan"
    assert mine["from"] == zones.at(monday, 0, zone)
    assert mine["to"] == zones.at(monday + 7, 0, zone)
    for shift in mine["shifts"]:
        assert shift["start"] >= mine["from"] and shift["end"] <= mine["to"], "a shift outside the week: %s" % shift
    for s in capped:
        assert s["to"] - s["from"] <= 32 * DAY, "the plan was not capped: %s" % s
