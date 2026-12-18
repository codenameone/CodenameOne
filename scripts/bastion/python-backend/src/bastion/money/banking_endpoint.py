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
"""``BankingEndpoint``: ``/api/assets``, ``/api/accounts``, transfers,
cash, payees, cards and devices (``BankingApi``)."""
from flask import Blueprint, request
from sqlalchemy import text

from bastion import config, ids
from bastion.audit import audit
from bastion.ledger import ledger
from bastion.money import devices, money, payees
from bastion.web import body, endpoint, number, string

bp = Blueprint("banking", __name__)

MAX_ACCOUNTS = 20

MOVES = "bastion.transfer.per-minute"
CALLS = "bastion.api.per-minute"


def _limit(group, setting):
    return (group, setting, 60, "principal")


def account_dto(a):
    return {"id": a.id, "asset": a.asset, "kind": a.kind, "name": a.name, "balance": a.balance,
            "frozen": bool(a.frozen), "createdAt": a.created_at}


def _key():
    return request.headers.get("Idempotency-Key")


def _development():
    return config.is_development()


@bp.route("/api/assets", methods=["GET"])
@endpoint()
def assets(s):
    return [{"code": a.code, "name": a.name, "kind": a.kind, "decimals": a.decimals} for a in ledger.assets(s)]


@bp.route("/api/accounts", methods=["GET"])
@endpoint(limit=_limit("accounts", CALLS))
def accounts(s):
    owner = devices.customer()
    return [account_dto(a) for a in ledger.accounts_of(s, owner) if a.kind != ledger.HOLD]


@bp.route("/api/accounts", methods=["POST"])
@endpoint(limit=_limit("accounts", CALLS))
def open_account(s):
    owner = devices.customer()
    b = body()
    if b is None:
        raise ids.refused(400, "say-which-account-open", "Say which account to open")
    kind = string(b, "kind")
    if kind not in (ledger.CHECKING, ledger.SAVINGS, ledger.WALLET):
        raise ids.refused(400, "open-checking-savings-wallet-account", "Open a CHECKING, SAVINGS or WALLET account")
    asset = string(b, "asset")
    name = string(b, "name")
    s.execute(text("UPDATE profile SET created_at = created_at WHERE username = :u"), {"u": owner})
    if len(ledger.accounts_of(s, owner)) >= MAX_ACCOUNTS:
        raise ids.refused(409, "close-account-before-opening-another", "Close an account before opening another")
    clipped = kind if name is None else name[:80]
    a = ledger.open_account(s, owner, asset, kind, clipped)
    audit.append(s, owner, "ACCOUNT_OPENED", a.id, "%s %s" % (kind, ids.java_str(asset)))
    return account_dto(a)


@bp.route("/api/accounts/<account_id>/postings", methods=["GET"])
@endpoint(limit=_limit("accounts", CALLS))
def history(s, account_id):
    owner = devices.customer()
    a = ledger.owned(s, owner, account_id)
    out = []
    entries = {}
    for p in ledger.history(s, a.id):
        if p.entry_id not in entries:
            entries[p.entry_id] = ledger.entry(s, p.entry_id)
        e = entries[p.entry_id]
        out.append({"id": p.id, "entryId": p.entry_id, "asset": p.asset, "amount": p.amount,
                    "createdAt": p.created_at, "kind": "" if e is None else e.kind,
                    "memo": "" if e is None else e.memo})
    return out


@bp.route("/api/transfers", methods=["POST"])
@endpoint(limit=_limit("transfers", MOVES))
def transfer(s):
    owner = devices.customer()
    b = body()
    frm_id = string(b, "fromAccountId")
    to_id = string(b, "toAccountId")
    payee_id = string(b, "payeeId")
    if b is None or frm_id is None or (to_id is None) == (payee_id is None):
        raise ids.refused(400, "name-account-pay-either-account",
                          "Name the account to pay from, and either an account or a payee to pay")
    amount = number(b, "amount")
    memo = string(b, "memo")
    frm = ledger.movable(s, owner, frm_id)
    leaves = payee_id is not None
    device = None
    if money.needs_signature(s, frm, amount, leaves) or devices.present():
        device = devices.require(s, owner)
    if not leaves:
        to = ledger.movable(s, owner, to_id)
        return money.internal(s, owner, _key(), frm, to, amount, memo)
    money.require_trusted(device)
    payee = payees.owned_payee(s, owner, payee_id)
    to = None
    for a in ledger.accounts_of(s, payee.username):
        if to is None and a.kind == ledger.CHECKING and a.asset == frm.asset and not a.frozen:
            to = a
    if to is None:
        raise ids.refused(409, "payee-cannot-receive", "That payee cannot receive {0}", frm.asset)
    return money.pay(s, owner, _key(), frm, payee, to, amount, memo)


@bp.route("/api/accounts/<account_id>/deposit", methods=["POST"])
@endpoint(limit=_limit("accounts", CALLS))
def deposit(s, account_id):
    owner = devices.customer()
    if not _development():
        raise ids.refused(404, "not-found", "Not found")
    to = ledger.movable(s, owner, account_id)
    b = body()
    return money.deposit(s, owner, _key(), to, number(b, "amount"), string(b, "memo"))


@bp.route("/api/accounts/<account_id>/withdraw", methods=["POST"])
@endpoint(limit=_limit("accounts", CALLS))
def withdraw(s, account_id):
    owner = devices.customer()
    frm = ledger.movable(s, owner, account_id)
    device = devices.require(s, owner)
    money.require_trusted(device)
    b = body()
    return money.withdraw(s, owner, _key(), frm, number(b, "amount"), string(b, "memo"))


@bp.route("/api/payees", methods=["GET"])
@endpoint(limit=_limit("payees", MOVES))
def list_payees(s):
    return payees.list_payees(s, devices.customer())


@bp.route("/api/payees", methods=["POST"])
@endpoint(limit=_limit("payees", MOVES))
def add_payee(s):
    owner = devices.customer()
    device = devices.require(s, owner)
    money.require_trusted(device)
    return payees.add_payee(s, owner, body())


@bp.route("/api/payees/<payee_id>", methods=["PUT"])
@endpoint(limit=_limit("payees", MOVES))
def rename_payee(s, payee_id):
    owner = devices.customer()
    devices.require(s, owner)
    return payees.rename_payee(s, owner, payee_id, body())


@bp.route("/api/payees/<payee_id>", methods=["DELETE"])
@endpoint(limit=_limit("payees", MOVES))
def remove_payee(s, payee_id):
    owner = devices.customer()
    devices.require(s, owner)
    return payees.remove_payee(s, owner, payee_id)


@bp.route("/api/cards", methods=["GET"])
@endpoint(limit=_limit("cards", CALLS))
def cards(s):
    return payees.list_cards(s, devices.customer())


@bp.route("/api/accounts/<account_id>/card", methods=["POST"])
@endpoint(limit=_limit("accounts", CALLS))
def issue_card(s, account_id):
    owner = devices.customer()
    device = devices.require(s, owner)
    money.require_trusted(device)
    return payees.issue_card(s, owner, ledger.movable(s, owner, account_id))


@bp.route("/api/cards/<card_id>/freeze", methods=["POST"])
@endpoint(limit=_limit("cards", CALLS))
def freeze_card(s, card_id):
    return payees.freeze_card(s, devices.customer(), card_id, True)


@bp.route("/api/cards/<card_id>/unfreeze", methods=["POST"])
@endpoint(limit=_limit("cards", CALLS))
def unfreeze_card(s, card_id):
    owner = devices.customer()
    device = devices.require(s, owner)
    money.require_trusted(device)
    return payees.freeze_card(s, owner, card_id, False)


@bp.route("/api/cards/<card_id>/limit", methods=["PUT"])
@endpoint(limit=_limit("cards", CALLS))
def card_limit(s, card_id):
    b = body()
    if b is None:
        raise ids.refused(400, "send-limit", "Send the limit")
    owner = devices.customer()
    signed = False
    if devices.present():
        device = devices.require(s, owner)
        money.require_trusted(device)
        signed = True
    return payees.limit_card(s, owner, card_id, number(b, "dailyLimit"), signed)


@bp.route("/api/cards/<card_id>/spend", methods=["POST"])
@endpoint(limit=_limit("cards", CALLS))
def spend(s, card_id):
    owner = devices.customer()
    if not _development():
        raise ids.refused(404, "not-found", "Not found")
    card = payees.owned_card(s, owner, card_id)
    if card.frozen:
        audit.append_now(s, owner, "CARD_DECLINED", card_id, "frozen")
        raise ids.refused(409, "card-frozen", "That card is frozen")
    frm = ledger.movable(s, owner, card.account_id)
    b = body()
    return money.spend(s, owner, _key(), card, frm, number(b, "amount"), string(b, "merchant"))


@bp.route("/api/devices", methods=["GET"])
@endpoint(limit=_limit("devices", MOVES))
def list_devices(s):
    return devices.list_of(s, devices.customer())


@bp.route("/api/devices", methods=["POST"])
@endpoint(limit=_limit("devices", MOVES))
def register_device(s):
    return devices.register(s, devices.customer(), body())


@bp.route("/api/devices/<device_id>/revoke", methods=["POST"])
@endpoint(limit=_limit("devices", MOVES))
def revoke_device(s, device_id):
    owner = devices.customer()
    if devices.present():
        devices.require(s, owner)
    else:
        b = body()
        devices.recheck(s, owner, string(b, "password"))
    return devices.revoke(s, owner, device_id)
