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

"""``AccountCleanup``: everything an account owns, removed when it closes."""
from sqlalchemy import delete, select

from slate import clock
from slate.booking import queries, states
from slate.domain import (BusyBlock, CalendarLink, GroupSlot, LiveTicket, PhoneCode, Preference, ProviderService,
                          PushDevice, SlotClaim, TimeOff, Waitlist, WorkingHours)


def remove_everything_of(s, username):
    """Cancels the upcoming bookings, deletes the rest, and answers the
    ids of the services whose times came free."""
    now = clock.wall()
    freed = []
    for a in queries.upcoming(s, username, now):
        if queries.move(s, a.id, a.state, states.CANCELLED, now) == 0:
            continue
        if len(a.group_key) == 0:
            s.execute(delete(SlotClaim).where(SlotClaim.appointment_id == a.id))
        else:
            queries.give(s, a.group_key)
            seats = s.scalar(select(GroupSlot.seats).where(GroupSlot.id == a.group_key))
            if seats is None or seats == 0:
                s.execute(delete(SlotClaim).where(SlotClaim.appointment_id == a.group_key))
        if a.service_id not in freed:
            freed.append(a.service_id)
    s.execute(delete(Waitlist).where(Waitlist.client == username))
    for model in (WorkingHours, TimeOff, BusyBlock, CalendarLink, ProviderService, Preference, PhoneCode,
                  LiveTicket, PushDevice):
        s.execute(delete(model).where(model.username == username))
    return freed
