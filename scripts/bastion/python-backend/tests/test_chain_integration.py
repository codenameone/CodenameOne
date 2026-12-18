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
"""``ChainIntegrationTest``: ether crosses a real node both ways and the
books agree. Runs only against a node (scripts/bastion/run-chain-test.sh
starts a geth dev chain and sets BASTION_CHAIN_RPC_URL)."""
import json
import os
import time
import urllib.request

import pytest
from sqlalchemy import text

from bastion import clock, db
from bastion.chain import chain
from bastion.domain import CryptoAddress
from bastion.ledger import ledger
from bastion.money import money

import api

RPC = os.environ.get("BASTION_CHAIN_RPC_URL", "")
ONE_ETH = 1000000000

pytestmark = pytest.mark.skipif(not RPC, reason="set BASTION_CHAIN_RPC_URL (scripts/bastion/run-chain-test.sh)")


def rpc(method, *params):
    body = json.dumps({"jsonrpc": "2.0", "id": 1, "method": method, "params": list(params)}).encode("utf-8")
    req = urllib.request.Request(RPC, data=body, headers={"Content-Type": "application/json"})
    with urllib.request.urlopen(req, timeout=30) as r:
        answer = json.loads(r.read().decode("utf-8"))
    if answer.get("error") is not None:
        raise AssertionError(method + ": " + str(answer["error"]))
    return answer["result"]


def fund(to, wei):
    return rpc("eth_sendTransaction", {"from": rpc("eth_accounts")[0], "to": to, "value": wei})


def balance(address):
    return int(rpc("eth_getBalance", address, "latest"), 16) // 1000000000


def with_session(fn):
    s = db.session()
    try:
        return fn(s)
    finally:
        s.close()


def tick():
    with_session(chain.tick)


def until(what, done):
    end = time.time() + 120
    while not done():
        if time.time() > end:
            failures = api.tx(lambda s: [r[0] for r in s.execute(text(
                "SELECT detail FROM audit_event WHERE action LIKE 'CHAIN%' ORDER BY seq DESC"))])
            raise AssertionError("timed out waiting for %s; chain failures: %s" % (what, failures))
        time.sleep(1)


def wallet(s, owner):
    for a in ledger.accounts_of(s, owner):
        if a.asset == "ETH" and a.kind == ledger.WALLET:
            return a
    raise AssertionError("no ETH wallet")


def transfers():
    return with_session(lambda s: [(t.direction, t.tx_hash, t.status) for t in chain.transfers(s)])


def status(entry):
    tick()
    return with_session(lambda s: chain.transfer(s, entry).status)


def test_ether_crosses_the_chain_both_ways_and_the_books_agree():
    assert chain.enabled()
    owner = api.CUSTOMER

    def address(s):
        a = chain.deposit_address(s, owner).address
        s.commit()
        return a
    deposit = with_session(address)
    assert with_session(address) == deposit, "one address per customer"
    # A deposit of 1.5 ETH, from outside the bank.
    funding = fund(deposit, "0x14d1120d7b160000")

    def credited():
        tick()
        return any(d == chain.IN and h == funding for d, h, _ in transfers())
    until("the deposit is credited", credited)
    assert with_session(lambda s: wallet(s, owner).balance) == 15 * ONE_ETH // 10

    # Swept into the hot wallet, minus its own fee.
    def swept():
        tick()
        return any(d == chain.SWEEP and st == chain.CONFIRMED for d, _, st in transfers())
    until("the sweep is final", swept)
    hot = chain.hot_wallet()
    assert balance(hot) > ONE_ETH, "the hot wallet holds the deposit"
    # The sweep's fee left the chain while the customer is still owed the
    # whole deposit: the bank pays network fees from a float of its own.
    assert with_session(lambda s: chain.custody(s) < chain.custody_report(s)["owed"]), \
        "a sweep fee is the bank's to cover"
    before = balance(hot)
    fund(hot, "0x2386f26fc10000")  # 0.01 ETH
    until("the float arrives", lambda: balance(hot) > before)

    # A withdrawal of 0.4 ETH to an outside address, past its cooling-off.
    outside = "0x" + bytes(range(1, 21)).hex()
    to = CryptoAddress(id="chaintest-address", owner=owner, asset="ETH", address=outside, label="test",
                       usable_at=0, created_at=clock.wall())

    def withdraw(key, amount):
        def run(s):
            r = money.withdraw_crypto(s, owner, key, wallet(s, owner), to, amount)
            s.commit()
            return r["entryId"]
        return with_session(run)
    entry = withdraw("chain-test-withdrawal-1", 4 * ONE_ETH // 10)
    assert with_session(lambda s: wallet(s, owner).balance) == 11 * ONE_ETH // 10
    until("the withdrawal is final", lambda: status(entry) == chain.CONFIRMED)
    # Exactly the amount arrived, on the chain, at the address.
    assert balance(outside) == 4 * ONE_ETH // 10
    assert with_session(lambda s: ledger.system(s, "ETH", ledger.SYS_CHAIN_TRANSIT).balance) == 0
    out = with_session(lambda s: chain.transfer(s, entry))
    assert out.tx_hash.startswith("0x") and out.fee > 0
    # Reserves: the chain holds at least what the ledger owes.
    custody = with_session(chain.custody_report)
    assert custody["onChain"] >= custody["owed"], custody
    assert with_session(lambda s: ledger.verify(s, [owner])) == []

    # Coins minted in the ledger without a deposit: no withdrawal is signed
    # until a person looks.
    def mint(s):
        cash = ledger.system(s, "ETH", ledger.SYS_CASH)
        ledger.post(s, "chain-test-unbacked-mint", "DEPOSIT", owner, "not backed",
                    [(cash.id, -100 * ONE_ETH), (wallet(s, owner).id, 100 * ONE_ETH)])
        s.commit()
    with_session(mint)
    held = withdraw("chain-test-withdrawal-2", ONE_ETH // 10)
    tick()
    tick()
    stuck = with_session(lambda s: chain.transfer(s, held))
    assert stuck.status == chain.QUEUED
    assert "owes" in stuck.detail, stuck.detail
