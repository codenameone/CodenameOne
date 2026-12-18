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

"""``PaymentProvider``: what the server asks of a card processor, and the
values it gets back. Every method may raise ``IOError`` (the processor could
not be reached or refused) or ``PaymentDeclinedError`` (a card was declined).
"""

REFUND_SUCCEEDED = "succeeded"
REFUND_PENDING = "pending"
REFUND_FAILED = "failed"


class PaymentDeclinedError(IOError):
    """``PaymentDeclinedException``: the card was refused, in words the
    cardholder can read."""


class Refund:
    def __init__(self):
        self.reference = ""
        self.pending = False


class Setup:
    def __init__(self):
        self.hosted = False
        self.url = ""
        self.reference = ""


class Card:
    def __init__(self):
        self.brand = ""
        self.last4 = ""
        self.exp_month = 0
        self.exp_year = 0
        self.token = ""
