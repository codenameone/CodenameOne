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

"""``Notifier``: the push notifications about appointments. An account that
turned booking notifications off, or has no device, hears nothing."""
from java.com.codename1.backend.push import PushNotification, PushTarget
from java.java.util import ArrayList

from slate import ids
from slate.domain import Preference
from slate.push import push_devices
from slate.push import sender as senders

REMINDER = "REMINDER"
BOOKED = "BOOKED"
CHANGED = "CHANGED"
CANCELLED = "CANCELLED"
OFFER = "OFFER"
PAYMENT = "PAYMENT"
CALENDAR = "CALENDAR"


def tell(s, account, kind, appointment_id, title, body):
    wants = s.get(Preference, account)
    if wants is not None and not wants.notify_bookings:
        return
    pairs = push_devices.targets_of(s, account)
    if not pairs:
        return
    to = ArrayList()
    for provider, token in pairs:
        to.add(PushTarget.of(provider, token))
    message = (PushNotification.builder().id(ids.next_id()).title(_cut(title, 120)).body(_cut(body, 400))
               .data("kind", kind))
    if appointment_id:
        message.data("appointmentId", appointment_id).deepLink("slate://appointment/" + appointment_id)
    senders.sender().send(to, message.build(), None)


def _cut(text, limit):
    value = "" if text is None else text
    return value[:limit] if len(value) > limit else value
