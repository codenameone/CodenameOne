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

"""``MisconfiguredPayments``: the provider a server gets when its payment
settings are wrong. It starts, logs the problem, and refuses every call."""
import sys


class MisconfiguredPayments:
    def __init__(self, provider, problem):
        self.provider = provider
        self.problem = problem
        sys.stderr.write("[config] " + problem + "\n")

    def name(self):
        return self.provider

    def _fail(self):
        sys.stderr.write("[config] a payment call was refused: " + self.problem + "\n")
        return IOError(self.problem)

    def create_customer(self, username, display_name):
        raise self._fail()

    def forget_customer(self, customer):
        raise self._fail()

    def start_card_setup(self, customer, setup_id):
        raise self._fail()

    def finish_card_setup(self, customer, reference, typed):
        raise self._fail()

    def detach_card(self, customer, token):
        raise self._fail()

    def charge(self, key, customer, token, amount_cents, currency, description):
        raise self._fail()

    def authorize(self, key, customer, token, amount_cents, currency, description):
        raise self._fail()

    def capture(self, reference, amount_cents):
        raise self._fail()

    def release(self, reference):
        raise self._fail()

    def refund(self, charge_reference, amount_cents):
        raise self._fail()

    def refund_status(self, refund_reference):
        raise self._fail()
