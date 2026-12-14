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
"""``CryptoWallets``: the allow-list of addresses a customer withdraws
coins to. A new address can be used only after a cooling-off period."""
from sqlalchemy import select, text

from java.com.codename1.crypto.evm import EvmAddress

from bastion import clock, config, ids
from bastion.audit import audit
from bastion.domain import CryptoAddress
from bastion.ledger import ledger

MAX_ADDRESSES = 20


def well_formed(address):
    if len(address) < 20 or len(address) > 100:
        return False
    for c in address:
        if not ("0" <= c <= "9" or "a" <= c <= "z" or "A" <= c <= "Z"):
            return False
    return True


def dto(a):
    """``CryptoAddressDto``."""
    return {"id": a.id, "asset": a.asset, "address": a.address, "label": a.label, "usableAt": a.usable_at,
            "createdAt": a.created_at}


def _of(s, owner):
    return list(s.scalars(select(CryptoAddress).where(CryptoAddress.owner == owner)
                          .order_by(CryptoAddress.created_at, CryptoAddress.id)))


def add(s, owner, req):
    if req is None or req.get("address") is None:
        raise ids.refused(400, "send-address", "Send the address")
    asset = ledger.asset(s, req.get("asset"))
    if asset.kind == "FIAT":
        raise ids.refused(400, "coin-withdrawn-address", "Only a coin is withdrawn to an address")
    address = req.get("address").strip()
    if not well_formed(address):
        raise ids.refused(400, "not-address", "That is not an address")
    if asset.code == "ETH":
        if not EvmAddress.isValid(address):
            raise ids.refused(400, "not-address", "That is not an address")
        address = str(EvmAddress.parse(address).toLowerCaseString())
    s.execute(text("UPDATE profile SET created_at = created_at WHERE username = :u"), {"u": owner})
    live = 0
    today = 0
    since = clock.wall() - 24 * 3600000
    for a in _of(s, owner):
        today += 1 if a.created_at > since else 0
        if not a.removed:
            live += 1
            if a.asset == asset.code and a.address == address:
                raise ids.refused(409, "address-already-list", "That address is already on your list")
    if live >= MAX_ADDRESSES:
        raise ids.refused(409, "remove-address-before-adding-another", "Remove an address before adding another")
    if today >= int(str(config.get("bastion.address.per-day")).strip()):
        raise ids.refused(429, "too-many-new-addresses",
                          "You have added as many addresses as a day allows; try again tomorrow")
    now = clock.wall()
    label = req.get("label") or ""
    a = CryptoAddress(id=ids.next_id(), owner=owner, asset=asset.code, address=address, label=label[:80],
                      usable_at=now + int(str(config.get("bastion.address.cooloff-hours")).strip()) * 3600000,
                      removed=0, created_at=now)
    s.add(a)
    s.flush()
    audit.append(s, owner, "ADDRESS_ADDED", a.id, asset.code + " " + address + " usable at " + ids.instant(a.usable_at))
    return dto(a)


def remove(s, owner, address_id):
    a = owned(s, owner, address_id)
    a.removed = 1
    s.flush()
    audit.append(s, owner, "ADDRESS_REMOVED", a.id, a.asset + " " + a.address)
    return dto(a)


def list_of(s, owner):
    return [dto(a) for a in _of(s, owner) if not a.removed]


def owned(s, owner, address_id):
    a = None if address_id is None else s.get(CryptoAddress, address_id)
    if a is None or a.removed or a.owner != owner:
        raise ids.refused(404, "no-such-address", "No such address")
    return a
