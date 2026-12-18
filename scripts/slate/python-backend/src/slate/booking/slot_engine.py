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

"""``SlotEngine``: which of a list of start times a booking fits, and why not.

A pure function over plain values (no database), as the Java one is. Times
are epoch milliseconds, the grid is five minutes wide.
"""
CELL_MINUTES = 5
MINUTE = 60000
CELL = CELL_MINUTES * MINUTE

OK = "OK"
TOO_SOON = "TOO_SOON"
TOO_FAR = "TOO_FAR"
OUTSIDE_HOURS = "OUTSIDE_HOURS"
BOOKED = "BOOKED"
TIME_OFF = "TIME_OFF"
CALENDAR = "CALENDAR"
TRAVEL = "TRAVEL"
DAY_FULL = "DAY_FULL"
NEEDS_BREAK = "NEEDS_BREAK"
LEAVES_GAP = "LEAVES_GAP"
NOT_ADJACENT = "NOT_ADJACENT"
NO_RESOURCE = "NO_RESOURCE"
CLIENT_BUSY = "CLIENT_BUSY"
CLIENT_GAP = "CLIENT_GAP"
CLIENT_DAY_FULL = "CLIENT_DAY_FULL"
GROUP_FULL = "GROUP_FULL"
NOT_ENOUGH_PROVIDERS = "NOT_ENOUGH_PROVIDERS"

KIND_APPOINTMENT = "APPOINTMENT"
KIND_TIME_OFF = "TIME_OFF"
KIND_CALENDAR = "CALENDAR"


class Rules:
    def __init__(self):
        self.now = 0
        self.min_notice_minutes = 0
        self.horizon_days = 0
        self.client_gap_minutes = 0
        self.client_per_day = 0
        self.min_usable_gap_minutes = 0
        self.tight = False


class Need:
    def __init__(self):
        self.service_id = ""
        self.location_id = ""
        self.minutes = 0
        self.buffer_before = 0
        self.buffer_after = 0
        self.capacity = 1
        self.providers_needed = 1
        self.resource_kind = ""


class Busy:
    def __init__(self, start, end, kind, location_id, group_key):
        self.start = start
        self.end = end
        self.kind = kind
        self.location_id = location_id or ""
        self.group_key = group_key or ""


class Shift:
    def __init__(self, start, end, location_id):
        self.start = start
        self.end = end
        self.location_id = location_id


class Party:
    def __init__(self):
        self.id = ""
        self.shifts = []
        self.busy = []
        self.appointments_today = 0
        self.max_per_day = 0
        self.max_continuous_minutes = 0
        self.break_minutes = 0


class Res:
    def __init__(self):
        self.id = ""
        self.busy = []


class Request:
    def __init__(self):
        self.starts = []
        self.rules = Rules()
        self.need = Need()
        self.providers = []
        self.required = []
        self.resources = []
        self.client = []
        self.client_appointments_today = 0
        self.group_seats = {}
        self.explain = False
        self._travel = {}

    def travel(self, from_location, to_location, minutes):
        self._travel[from_location + "|" + to_location] = minutes


class Slot:
    def __init__(self, start, end, providers, resource_id, seats_left):
        self.start = start
        self.end = end
        self.providers = providers
        self.resource_id = resource_id
        self.seats_left = seats_left


class Verdict:
    def __init__(self, start, provider, reason):
        self.start = start
        self.provider = provider
        self.reason = reason


class Result:
    def __init__(self):
        self.slots = []
        self.verdicts = []

    def at(self, start):
        for s in self.slots:
            if s.start == start:
                return s
        return None

    def reason(self, start):
        """Why ``start`` is not offered: its start rule, else the first
        provider's reason; ``OK`` when it is offered."""
        if self.at(start) is not None:
            return OK
        anything = ""
        for v in self.verdicts:
            if v.start == start:
                if len(v.provider) == 0:
                    return v.reason
                if len(anything) == 0 and v.reason != OK:
                    anything = v.reason
        return anything


def evaluate(r):
    out = Result()
    need = r.need
    rules = r.rules
    length = need.minutes * MINUTE
    before = need.buffer_before * MINUTE
    after = need.buffer_after * MINUTE
    earliest = rules.now + rules.min_notice_minutes * MINUTE
    latest = (1 << 63) - 1 if rules.horizon_days <= 0 else rules.now + rules.horizon_days * 86400000
    group = need.capacity > 1
    needed = max(1, need.providers_needed)
    for start in r.starts:
        end = start + length
        start_reason = _start_rule(r, start, end, earliest, latest)
        if start_reason is not None:
            out.verdicts.append(Verdict(start, "", start_reason))
            continue
        free = []
        required_missing = False
        joining = None
        group_seats_left = need.capacity
        for party in r.providers:
            key = group_key(need.service_id, party.id, start) if group else ""
            taken = r.group_seats.get(key) if group else None
            if taken is not None:
                reason = GROUP_FULL if taken >= need.capacity else OK
            else:
                reason = provider_rule(r, party, start - before, end + after, key)
            if r.explain:
                out.verdicts.append(Verdict(start, party.id, reason))
            if reason == OK:
                free.append(party)
                if taken is not None and joining is None:
                    joining = party
                    group_seats_left = need.capacity - taken
            elif party.id in r.required:
                required_missing = True
        if required_missing:
            continue
        if joining is not None and (len(r.required) == 0 or joining.id in r.required):
            out.slots.append(Slot(start, end, [joining.id], "", group_seats_left))
            continue
        chosen = _choose(r, free, needed)
        if chosen is None:
            if not r.explain and len(r.providers) > 0:
                out.verdicts.append(Verdict(
                    start, "", _first_provider_reason(r, start - before, end + after, start)
                    if len(free) == 0 else NOT_ENOUGH_PROVIDERS))
            continue
        resource = ""
        if len(need.resource_kind) > 0:
            resource = _free_resource(r, start - before, end + after)
            if resource is None:
                out.verdicts.append(Verdict(start, "", NO_RESOURCE))
                continue
        out.slots.append(Slot(start, end, chosen, resource, group_seats_left if group else 1))
    return out


def group_key(service_id, provider, start):
    return "%s|%s|%d" % (service_id, provider, start)


def _start_rule(r, start, end, earliest, latest):
    rules = r.rules
    if start < earliest:
        return TOO_SOON
    if start > latest:
        return TOO_FAR
    if rules.client_per_day > 0 and r.client_appointments_today >= rules.client_per_day:
        return CLIENT_DAY_FULL
    gap = rules.client_gap_minutes * MINUTE
    for own in r.client:
        if own.start < end and start < own.end:
            return CLIENT_BUSY
        if own.start < end + gap and start - gap < own.end:
            return CLIENT_GAP
    return None


def provider_rule(r, party, block_start, block_end, key):
    shift = None
    for s in party.shifts:
        if s.location_id == r.need.location_id and s.start <= block_start and block_end <= s.end:
            shift = s
            break
    if shift is None:
        return OUTSIDE_HOURS
    previous_end = shift.start
    next_start = shift.end
    for b in party.busy:
        if len(key) > 0 and key == b.group_key:
            continue
        if b.start < block_end and block_start < b.end:
            return _busy_reason(b)
        if b.end <= block_start:
            if (b.kind == KIND_APPOINTMENT and len(b.location_id) > 0 and b.location_id != r.need.location_id
                    and b.end + travel(r, b.location_id, r.need.location_id) * MINUTE > block_start):
                return TRAVEL
            if b.end > previous_end:
                previous_end = b.end
        else:
            if (b.kind == KIND_APPOINTMENT and len(b.location_id) > 0 and b.location_id != r.need.location_id
                    and block_end + travel(r, r.need.location_id, b.location_id) * MINUTE > b.start):
                return TRAVEL
            if b.start < next_start:
                next_start = b.start
    if party.max_per_day > 0 and party.appointments_today >= party.max_per_day:
        return DAY_FULL
    if party.max_continuous_minutes > 0 and _continuous_run(party, block_start, block_end) \
            > party.max_continuous_minutes * MINUTE:
        return NEEDS_BREAK
    usable = r.rules.min_usable_gap_minutes * MINUTE
    if usable > 0:
        gap_before = block_start - max(previous_end, shift.start)
        gap_after = min(next_start, shift.end) - block_end
        if (0 < gap_before < usable) or (0 < gap_after < usable):
            return LEAVES_GAP
    if r.rules.tight and block_start != previous_end and block_end != next_start:
        return NOT_ADJACENT
    return OK


def _busy_reason(b):
    if b.kind == KIND_TIME_OFF:
        return TIME_OFF
    if b.kind == KIND_CALENDAR:
        return CALENDAR
    return BOOKED


def _continuous_run(party, block_start, block_end):
    gap = party.break_minutes * MINUTE
    run_start = block_start
    run_end = block_end
    grew = True
    while grew:
        grew = False
        for b in party.busy:
            if b.kind != KIND_APPOINTMENT:
                continue
            if b.end <= run_start and run_start - b.end < max(gap, 1) and b.start < run_start:
                run_start = b.start
                grew = True
            elif b.start >= run_end and b.start - run_end < max(gap, 1) and b.end > run_end:
                run_end = b.end
                grew = True
    return run_end - run_start


def travel(r, from_location, to_location):
    there = r._travel.get(from_location + "|" + to_location)
    if there is None:
        there = r._travel.get(to_location + "|" + from_location)
    return 0 if there is None else there


def _choose(r, free, needed):
    out = list(r.required)
    rest = [p for p in free if p.id not in out]
    # The least busy first, so that work spreads across the team; by name
    # when two are equal, so the same request always gets the same answer.
    rest.sort(key=lambda p: (p.appointments_today, p.id))
    for p in rest:
        if len(out) >= needed:
            break
        out.append(p.id)
    return None if len(out) < needed else out


def _first_provider_reason(r, block_start, block_end, start):
    reason = OUTSIDE_HOURS
    for party in r.providers:
        key = group_key(r.need.service_id, party.id, start) if r.need.capacity > 1 else ""
        taken = r.group_seats.get(key) if len(key) > 0 else None
        if taken is not None:
            one = GROUP_FULL if taken >= r.need.capacity else OK
        else:
            one = provider_rule(r, party, block_start, block_end, key)
        # The most telling reason wins: being booked says more than being
        # outside the hours, which every provider off that day also is.
        if one != OUTSIDE_HOURS:
            return one
    return reason


def _free_resource(r, block_start, block_end):
    for res in r.resources:
        taken = False
        for busy in res.busy:
            if busy.start < block_end and block_start < busy.end:
                taken = True
                break
        if not taken:
            return res.id
    return None


def cell(millis):
    return millis // CELL
