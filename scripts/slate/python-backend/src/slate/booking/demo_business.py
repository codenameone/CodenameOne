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

"""``DemoBusiness``: the business, hours and history a development server
starts with. A ``LocalDate`` is an epoch-day number."""
from slate import clock, config, ids, zones
from slate.account import demo_accounts
from slate.booking import availability, bookings, states
from slate.catalog import catalog, verticals
from slate.domain import (Appointment, AppointmentParty, Business, Location, Provider, Resource, Service,
                          TravelTime, WorkingHours)
from slate.pay import payments

MAIN_LOCATION = "loc-main"
SECOND_LOCATION = "loc-north"
COLORS = ["#e57373", "#64b5f6", "#81c784", "#ffb74d", "#9575cd"]
MINUTE = 60000
DAY = 86400000


def seed(s):
    vertical = config.get("slate.demo.vertical", "SALON").strip()
    if not verticals.known(vertical):
        vertical = verticals.SALON
    zone_id = catalog.zone(config.get("slate.timezone", "Europe/London")).id
    history = config.get("slate.demo.history", "false").strip() == "true"
    fresh = _business(s, vertical, zone_id)
    s.commit()
    demo_accounts.seed(s)
    if not config.is_development() or not fresh:
        return
    _write(s, vertical, zone_id)
    s.commit()
    # The test profile starts empty so the server tests count exactly what
    # they made; the simulator tests turn the history back on, because their
    # screenshots are the guide's pictures of a business in use.
    if config.profile() != "test" or history:
        _history(s, zone_id)
        s.commit()
        _upcoming(s)


def _business(s, vertical, zone_id):
    if s.get(Business, catalog.MAIN) is not None:
        return False
    s.add(Business(id=catalog.MAIN, name=_name(vertical), vertical=vertical,
                   about="Book in seconds, see every free time, and get a reminder before you come.",
                   time_zone=zone_id, currency="GBP", step_minutes=15, min_notice_minutes=120, horizon_days=60,
                   hold_minutes=10, cancel_hours=24, reschedule_hours=12, deposit_percent=20,
                   no_show_fee_percent=50, client_gap_minutes=0, client_per_day=2, min_usable_gap_minutes=30,
                   packing=catalog.ANY, reminder_hours=24, updated_at=clock.wall()))
    s.flush()
    return True


def _write(s, vertical, zone_id):
    words = verticals.words(vertical)
    name = _name(vertical)
    _location(s, MAIN_LOCATION, name, "12 Market Street", zone_id)
    _location(s, SECOND_LOCATION, name + " North", "48 Hill Road", zone_id)
    _trip(s, MAIN_LOCATION, SECOND_LOCATION, 20)
    _trip(s, SECOND_LOCATION, MAIN_LOCATION, 20)
    for i in range(1, 4):
        _resource(s, "res-%d" % i, MAIN_LOCATION, words[5], "%s %d" % (words[5], i))
    _resource(s, "res-4", SECOND_LOCATION, words[5], words[5] + " 4")
    menu = _menu(vertical, words[5])
    for i, row in enumerate(menu):
        _service(s, i, row)
    s.flush()
    _provider(s, demo_accounts.PROVIDER, "#c2185b", MAIN_LOCATION, 8, 240, 15)
    _provider(s, demo_accounts.SECOND_PROVIDER, "#3949ab", MAIN_LOCATION, 0, 0, 0)
    _provider(s, demo_accounts.THIRD_PROVIDER, "#00897b", SECOND_LOCATION, 6, 0, 0)
    for day in range(1, 6):
        _shift(s, demo_accounts.PROVIDER, MAIN_LOCATION, day, 9 * 60, 17 * 60)
        _shift(s, demo_accounts.SECOND_PROVIDER, MAIN_LOCATION, day, 10 * 60, 18 * 60)
    _shift(s, demo_accounts.SECOND_PROVIDER, MAIN_LOCATION, 6, 9 * 60, 13 * 60)
    # Mornings at the north site and afternoons at the main one on two days:
    # what the travel-time rule is for.
    _shift(s, demo_accounts.THIRD_PROVIDER, SECOND_LOCATION, 2, 9 * 60, 12 * 60)
    _shift(s, demo_accounts.THIRD_PROVIDER, MAIN_LOCATION, 2, 13 * 60, 17 * 60)
    _shift(s, demo_accounts.THIRD_PROVIDER, SECOND_LOCATION, 4, 9 * 60, 12 * 60)
    _shift(s, demo_accounts.THIRD_PROVIDER, MAIN_LOCATION, 4, 13 * 60, 17 * 60)
    _shift(s, demo_accounts.THIRD_PROVIDER, SECOND_LOCATION, 3, 9 * 60, 15 * 60)
    s.flush()
    for i, row in enumerate(menu):
        id_ = "svc-%d" % (i + 1)
        catalog.offer(s, demo_accounts.PROVIDER, id_)
        catalog.offer(s, demo_accounts.SECOND_PROVIDER, id_)
        if i % 2 == 0 or row[6] == "2":
            catalog.offer(s, demo_accounts.THIRD_PROVIDER, id_)
    s.flush()


def _menu(vertical, resource):
    if vertical == verticals.TUTOR:
        return [
            ["Maths lesson", "One to one, at the pace that suits.", "Lessons", "60", "4500", "10", "1", "1", "",
             "false"],
            ["Science lesson", "Physics, chemistry or biology.", "Lessons", "60", "4500", "10", "1", "1", "",
             "false"],
            ["Exam workshop", "A small group working through past papers.", "Groups", "90", "2500", "15", "1",
             "6", resource, "false"],
            ["Essay review", "Your essay, marked and talked through, online.", "Online", "45", "3500", "0", "1",
             "1", "", "true"],
            ["Progress meeting", "With two tutors, for a parent and student.", "Meetings", "30", "0", "0", "2",
             "1", resource, "false"],
        ]
    if vertical == verticals.TRAINER:
        return [
            ["Personal training", "An hour, one to one.", "Training", "60", "6000", "10", "1", "1", resource,
             "false"],
            ["Fitness assessment", "Where you are, and a plan from there.", "Training", "45", "4000", "15", "1",
             "1", resource, "false"],
            ["Small group", "Up to four people, one coach.", "Groups", "45", "2000", "15", "1", "4", resource,
             "false"],
            ["Online check-in", "A video call to adjust your plan.", "Online", "30", "2500", "0", "1", "1", "",
             "true"],
            ["Duo session", "Two coaches, for a pair or a hard lift.", "Training", "60", "9000", "10", "2", "1",
             resource, "false"],
        ]
    if vertical == verticals.CONSULTANT:
        return [
            ["Introductory call", "Half an hour to see if we can help.", "Calls", "30", "0", "0", "1", "1", "",
             "true"],
            ["Strategy session", "Ninety minutes on one problem.", "Sessions", "90", "30000", "15", "1", "1",
             resource, "false"],
            ["Workshop", "A half day for a team, up to eight.", "Workshops", "120", "15000", "30", "1", "8",
             resource, "false"],
            ["Review", "An hour on where things stand.", "Sessions", "60", "18000", "10", "1", "1", resource,
             "false"],
            ["Joint session", "Two consultants, one room.", "Sessions", "60", "40000", "15", "2", "1", resource,
             "false"],
        ]
    if vertical == verticals.CLINIC:
        return [
            ["Consultation", "A first appointment.", "Appointments", "30", "6000", "10", "1", "1", resource,
             "false"],
            ["Follow-up", "Checking in after treatment.", "Appointments", "20", "4000", "5", "1", "1", resource,
             "false"],
            ["Physiotherapy", "Assessment and treatment.", "Treatments", "45", "7000", "15", "1", "1", resource,
             "false"],
            ["Video consultation", "From home.", "Online", "20", "4000", "0", "1", "1", "", "true"],
            ["Rehab class", "A guided class of up to six.", "Classes", "60", "1500", "15", "1", "6", resource,
             "false"],
        ]
    return [
        ["Cut and finish", "Wash, cut and blow-dry.", "Hair", "45", "5500", "10", "1", "1", resource, "false"],
        ["Colour", "Full colour with a gloss.", "Hair", "120", "14000", "15", "1", "1", resource, "false"],
        ["Blow-dry", "Wash and style.", "Hair", "30", "3000", "5", "1", "1", resource, "false"],
        ["Style consultation", "A video call before a big change.", "Online", "20", "0", "0", "1", "1", "",
         "true"],
        ["Bridal trial", "Two stylists, hair and make-up together.", "Occasions", "90", "12000", "15", "2", "1",
         resource, "false"],
    ]


def _history(s, zone_id):
    zone = zones.zone_of(zone_id)
    today = zones.today(zone)
    clients = [demo_accounts.CLIENT, demo_accounts.FLAGGED_CLIENT]
    names = ["Riley Park", "Rae Okafor"]
    who = [demo_accounts.PROVIDER, demo_accounts.SECOND_PROVIDER, demo_accounts.THIRD_PROVIDER]
    # Three bookings a provider a day at most, two and a half hours apart:
    # past the longest service and its buffers, so no lane overlaps itself.
    starts = [10 * 60, 12 * 60 + 30, 15 * 60]
    n = 0
    for back in range(27, 0, -1):
        day = today - back
        weekday = zones.weekday(day)
        if weekday > 5:
            continue
        for p in range(len(who)):
            for slot in range(len(starts)):
                # A salon's week: a quiet Monday and Tuesday, a full Friday,
                # and gaps that move from week to week.
                quiet = 6 if weekday <= 2 else (0 if weekday == 5 else 4)
                if (back * 7 + p * 3 + slot * 5) % 10 < quiet:
                    continue
                n += 1
                svc = s.get(Service, "svc-%d" % (1 + (n + p) % 3))
                state = (states.NO_SHOW if n % 13 == 0 else
                         states.CANCELLED if n % 9 == 0 else states.COMPLETED)
                _past(s, svc, clients[n % 2], names[n % 2], who[p], day, starts[slot], state, zone)
    # Today too: every day view opens on today, and a demo that opens on an
    # empty day shows nothing of the timeline. What has ended is finished, the
    # rest is still to come. They belong to the second demo client: the
    # end-to-end tests cancel whatever the first one holds between tests.
    walk_ins = ["Rae Okafor", "Sam Whitfield", "Ana Costa", "Jordan Lee", "Mira Haddad", "Noor Saleh",
                "Ben Carter", "Lena Vogel"]
    now = clock.wall()
    k = 0
    for p in range(len(who)):
        for slot in range(len(starts)):
            if (p + slot) % 4 == 3:
                continue
            svc = s.get(Service, "svc-%d" % (1 + (k + p) % 3))
            end = zones.at(today, starts[slot], zone) + svc.minutes * MINUTE
            state = states.CONFIRMED if end > now else (states.NO_SHOW if k == 1 else states.COMPLETED)
            _past(s, svc, demo_accounts.FLAGGED_CLIENT, walk_ins[k % len(walk_ins)], who[p], today,
                  starts[slot], state, zone)
            k += 1
    s.flush()


def _past(s, svc, client, client_name, provider, day, minute, state, zone):
    start = zones.at(day, minute, zone)
    end = start + svc.minutes * MINUTE
    deposit = svc.price_cents * 20 // 100
    a = Appointment(id=ids.next_id(), service_id=svc.id, location_id=MAIN_LOCATION, client=client,
                    client_name=client_name, starts_at=start, ends_at=end,
                    block_start=start - svc.buffer_before * MINUTE, block_end=end + svc.buffer_after * MINUTE,
                    state=state, hold_expires_at=start, price_cents=svc.price_cents, deposit_cents=deposit,
                    currency="GBP",
                    payment_state=(states.PAY_CAPTURED if deposit > 0 and state != states.CANCELLED
                                   else states.PAY_NONE),
                    share_token=ids.next_id(), reminded_at=start - DAY, created_at=start - 7 * DAY,
                    updated_at=end, note="", method_id="", payment_ref="", meeting_url="", group_key="",
                    cancel_reason="Something came up" if state == states.CANCELLED else "",
                    rescheduled_from="", online=0)
    s.add(a)
    s.flush()
    row = s.get(Provider, provider)
    s.add(AppointmentParty(id=ids.next_id(), appointment_id=a.id, kind=states.PROVIDER, ref=provider,
                           name=provider if row is None else row.display_name))


def _upcoming(s):
    day = zones.today(catalog.zone_of_business(s)) + 1
    made = 0
    tries = 0
    while tries < 14 and made < 4:
        service = "svc-%d" % (1 + made % 3)
        client = demo_accounts.CLIENT if made % 2 == 0 else demo_accounts.FLAGGED_CLIENT
        free = availability.day_slots(s, client, service, MAIN_LOCATION, zones.day_text(day), "")
        s.commit()
        if free["slots"]:
            slot = free["slots"][min(len(free["slots"]) - 1, 2 + made)]
            held = bookings.hold(s, client, "Riley Park" if made % 2 == 0 else "Rae Okafor",
                                 {"serviceId": service, "locationId": MAIN_LOCATION, "start": slot["start"],
                                  "providers": slot["providers"]})
            bookings.confirm(s, client, held["id"], {"methodId": payments.CASH, "note": "", "guests": []})
            s.commit()
            made += 1
        tries += 1
        day += 1


def _name(vertical):
    if vertical == verticals.TUTOR:
        return "Brightside Tutoring"
    if vertical == verticals.TRAINER:
        return "Northfield Coaching"
    if vertical == verticals.CONSULTANT:
        return "Harbour Advisory"
    if vertical == verticals.CLINIC:
        return "Elm Street Clinic"
    return "Slate Salon"


def _location(s, id_, name, address, zone_id):
    s.add(Location(id=id_, name=name, address=address, time_zone=zone_id, active=1))


def _trip(s, from_, to, minutes):
    s.add(TravelTime(id=from_ + "|" + to, from_location=from_, to_location=to, minutes=minutes))


def _resource(s, id_, location, kind, name):
    s.add(Resource(id=id_, location_id=location, kind=kind, name=name, active=1))


def _service(s, order, row):
    s.add(Service(id="svc-%d" % (order + 1), name=row[0], description=row[1], category=row[2],
                  minutes=int(row[3]), price_cents=int(row[4]), buffer_before=0, buffer_after=int(row[5]),
                  providers_needed=int(row[6]), capacity=int(row[7]), resource_kind=row[8],
                  online=1 if row[9] == "true" else 0, min_notice_minutes=-1, deposit_percent=-1,
                  color=COLORS[order % len(COLORS)],
                  intake_prompt="Anything we should know before you come?" if order == 0 else "", active=1,
                  sort_order=order))


def _provider(s, username, color, location, max_per_day, max_continuous, break_minutes):
    p = s.get(Provider, username)
    if p is None:
        return
    p.color = color
    p.default_location = location
    p.bio = "Ten years in the trade, and still loves the first appointment of the day."
    p.max_per_day = max_per_day
    p.max_continuous_minutes = max_continuous
    p.break_minutes = break_minutes


def _shift(s, username, location, weekday, start, end):
    s.add(WorkingHours(id=ids.next_id(), username=username, location_id=location, weekday=weekday,
                       start_minute=start, end_minute=end))
