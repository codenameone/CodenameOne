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

"""``SimulatedPayments``: a processor that holds no money, for development
and the tests. Magic card numbers pick the outcome."""
from slate import clock, days, ids, web
from slate.pay.payment_provider import (REFUND_FAILED, REFUND_SUCCEEDED, Card, PaymentDeclinedError, Refund,
                                        Setup)

DECLINED_NUMBER = "4000000000000002"
FAILS_LATER_NUMBER = "4000000000000341"
FAULTY_NUMBER = "4000000000000119"
SLOW_REFUND_NUMBER = "4000000000007726"

_FAILING_TOKEN = "sim_pm_fail_"
_FAULTY_TOKEN = "sim_pm_fault_"
_SLOW_REFUND_TOKEN = "sim_pm_slow_"
_LOST_REFUND_TOKEN = "sim_pm_lost_"
_SLOW_REFUND_CHARGE = "sim_ch_slow_"
_LOST_REFUND_CHARGE = "sim_ch_lost_"
_FAILING_HOLD = "sim_hold_fail_"
_FAULTY_HOLD = "sim_hold_fault_"
_REFUND = "sim_re_"


def _digits(value):
    out = []
    for c in value or "":
        if "0" <= c <= "9":
            out.append(c)
        elif c != " " and c != "-":
            return ""
    return "".join(out)


def _luhn(number):
    total = 0
    doubled = False
    for c in reversed(number):
        digit = ord(c) - 48
        if doubled:
            digit *= 2
            if digit > 9:
                digit -= 9
        total += digit
        doubled = not doubled
    return total % 10 == 0


def _brand(number):
    if number.startswith("4"):
        return "Visa"
    if number.startswith("34") or number.startswith("37"):
        return "Amex"
    if number.startswith("6011") or number.startswith("65"):
        return "Discover"
    two = int(number[0:2])
    if 51 <= two <= 55 or 22 <= two <= 27:
        return "Mastercard"
    return "Card"


class SimulatedPayments:
    def name(self):
        return "simulated"

    def create_customer(self, username, display_name):
        return "sim_cus_" + ids.next_id()

    def start_card_setup(self, customer, setup_id):
        setup = Setup()
        setup.reference = "sim_seti_" + setup_id
        return setup

    def finish_card_setup(self, customer, reference, typed):
        if typed is None:
            raise PaymentDeclinedError("Enter the card's details")
        number = _digits(web.string(typed, "number"))
        if len(number) < 12 or len(number) > 19 or not _luhn(number):
            raise PaymentDeclinedError("That is not a card number")
        exp_month = web.number(typed, "expMonth")
        exp_year = web.number(typed, "expYear")
        year = exp_year + 2000 if exp_year < 100 else exp_year
        today = days.iso(clock.wall())
        this_year = int(today[0:4])
        this_month = int(today[5:7])
        if (exp_month < 1 or exp_month > 12 or year > this_year + 25 or year < this_year
                or (year == this_year and exp_month < this_month)):
            raise PaymentDeclinedError("That card has expired")
        cvc = (web.string(typed, "cvc") or "").strip()
        if len(cvc) < 3 or len(cvc) > 4 or len(_digits(cvc)) != len(cvc):
            raise PaymentDeclinedError("Check the card's security code")
        if number == DECLINED_NUMBER:
            raise PaymentDeclinedError("Your card was declined")
        card = Card()
        card.brand = _brand(number)
        card.last4 = number[-4:]
        card.exp_month = exp_month
        card.exp_year = year
        card.token = ((_FAILING_TOKEN if number == FAILS_LATER_NUMBER
                       else _FAULTY_TOKEN if number == FAULTY_NUMBER
                       else _SLOW_REFUND_TOKEN if number == SLOW_REFUND_NUMBER else "sim_pm_") + ids.next_id())
        return card

    def detach_card(self, customer, token):
        # Nothing is kept of a card here; its token is all there is, and the
        # server deletes that.
        pass

    def charge(self, key, customer, token, amount_cents, currency, description):
        if token.startswith(_FAILING_TOKEN):
            raise PaymentDeclinedError("Your card was declined")
        if token.startswith(_FAULTY_TOKEN):
            raise IOError("The simulated processor did not answer")
        # A charge says how its refund is to go, as the card did: the refund
        # has only the charge to go by.
        return ((_SLOW_REFUND_CHARGE if token.startswith(_SLOW_REFUND_TOKEN)
                 else _LOST_REFUND_CHARGE if token.startswith(_LOST_REFUND_TOKEN) else "sim_ch_") + key)

    def authorize(self, key, customer, token, amount_cents, currency, description):
        if token.startswith(_FAILING_TOKEN):
            return _FAILING_HOLD + key
        if token.startswith(_FAULTY_TOKEN):
            return _FAULTY_HOLD + key
        return self.charge(key, customer, token, amount_cents, currency, description)

    def capture(self, reference, amount_cents):
        # Otherwise nothing to take: the simulated card holds no money.
        if reference.startswith(_FAILING_HOLD):
            raise PaymentDeclinedError("Your card was declined")
        if reference.startswith(_FAULTY_HOLD):
            raise IOError("The simulated processor did not answer")

    def release(self, reference):
        pass

    def forget_customer(self, customer):
        pass

    def refund(self, charge_reference, amount_cents):
        # Named after the charge, as a real processor's refund is keyed by
        # it: asking twice is one refund, which is what lets a refund whose
        # answer was lost be asked for again.
        r = Refund()
        r.reference = _REFUND + charge_reference
        r.pending = charge_reference.startswith(_SLOW_REFUND_CHARGE) or charge_reference.startswith(
            _LOST_REFUND_CHARGE)
        return r

    def refund_status(self, refund_reference):
        return REFUND_FAILED if refund_reference.startswith(_REFUND + _LOST_REFUND_CHARGE) else REFUND_SUCCEEDED
