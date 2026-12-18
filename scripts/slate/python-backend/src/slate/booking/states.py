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

"""``States``: the names a booking's, a payment's, a party's and a wait's
state is stored as."""
# Appointment.state
HELD = "HELD"
CONFIRMED = "CONFIRMED"
COMPLETED = "COMPLETED"
NO_SHOW = "NO_SHOW"
CANCELLED = "CANCELLED"

# Appointment.payment_state
PAY_NONE = "NONE"
PAY_PENDING = "PENDING"
PAY_AUTHORIZED = "AUTHORIZED"
PAY_CAPTURED = "CAPTURED"
PAY_RELEASED = "RELEASED"
PAY_FAILED = "FAILED"

# AppointmentParty.kind
PROVIDER = "PROVIDER"
RESOURCE = "RESOURCE"
GUEST = "GUEST"

# Waitlist.state
WAITING = "WAITING"
OFFERED = "OFFERED"
BOOKED = "BOOKED"
EXPIRED = "EXPIRED"
