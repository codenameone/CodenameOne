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
#
"""``Chart``: the chart of accounts the books are read through. A posting
is a credit when positive and a debit when negative; every account kind
maps to one line of the chart."""
from bastion.ledger import ledger

ASSET = "ASSET"
LIABILITY = "LIABILITY"
EQUITY = "EQUITY"
REVENUE = "REVENUE"
EXPENSE = "EXPENSE"
DEBIT = "DEBIT"
CREDIT = "CREDIT"
SUSPENSE_CODE = "9999"

ACCOUNTS = (
    ("1000", "Cash and reserves", ASSET, ledger.SYS_CASH),
    ("1100", "Digital assets in custody", ASSET, ledger.SYS_CHAIN),
    ("2000", "Customer deposits - checking", LIABILITY, ledger.CHECKING),
    ("2010", "Customer deposits - savings", LIABILITY, ledger.SAVINGS),
    ("2100", "Customer digital asset custody", LIABILITY, ledger.WALLET),
    ("2200", "Order escrow", LIABILITY, ledger.HOLD),
    ("2300", "Withdrawals in transit", LIABILITY, ledger.SYS_CHAIN_TRANSIT),
    ("3000", "Paid-in capital", EQUITY, ledger.SYS_EQUITY),
    ("3100", "Retained earnings", EQUITY, ledger.SYS_RETAINED),
    ("4000", "Fee and trading revenue", REVENUE, ledger.SYS_FEES),
    ("5000", "Interest expense", EXPENSE, ledger.SYS_INTEREST),
    ("5100", "Operational adjustments", EXPENSE, ledger.SYS_ADJUST),
    ("5200", "Network fees", EXPENSE, ledger.SYS_NETWORK_FEES),
)


def all_accounts():
    return [{"code": a[0], "name": a[1], "accountClass": a[2], "normalBalance": normal_of(a[2]), "kind": a[3]}
            for a in ACCOUNTS]


def _find(kind):
    for a in ACCOUNTS:
        if a[3] == kind:
            return a
    return None


def code(kind):
    a = _find(kind)
    return SUSPENSE_CODE if a is None else a[0]


def name(kind):
    a = _find(kind)
    return "Suspense (" + str(kind) + ")" if a is None else a[1]


def class_of(kind):
    a = _find(kind)
    return ASSET if a is None else a[2]


def kind_of(account_code):
    for a in ACCOUNTS:
        if a[0] == account_code:
            return a[3]
    return None


def is_nominal(kind):
    return class_of(kind) in (REVENUE, EXPENSE)


def normal_of(account_class):
    return DEBIT if account_class in (ASSET, EXPENSE) else CREDIT


def normal(kind, net):
    return -net if normal_of(class_of(kind)) == DEBIT else net


def debit(amount):
    return -amount if amount < 0 else 0


def credit(amount):
    return amount if amount > 0 else 0
