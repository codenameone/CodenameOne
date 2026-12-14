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
"""``MoneyTest``: devices and signed requests, payees and their cooling
off, limits valued in USD, cards, crypto withdrawals, step-up, passkeys and
the start-up checks."""
import base64
import hashlib
import json
import time

import pytest
from sqlalchemy import select, text

from java.com.codename1.security import Base32, Otp

import api
from bastion import config, db, jose, security
from bastion.audit import audit
from bastion.domain import Passkey
from bastion.ledger import ledger
from bastion.money import devices

PASSWORD = "a long passphrase for money"


def now():
    return int(time.time() * 1000)


def key():
    return api.random_id()


def nonce():
    return api.random_id()


def claims_of(token):
    payload = token[token.index(".") + 1:token.rindex(".")]
    return json.loads(api.unb64(payload).decode("utf-8"))


def aged(token, minutes, amr=None):
    """The token re-signed with its sign-in ``minutes`` older, and with
    ``amr`` in place of how it was made when given."""
    claims = claims_of(token)
    claims["auth_time"] = int(claims["auth_time"]) - minutes * 60
    if amr is not None:
        claims["amr"] = list(amr)
    return jose.sign(claims, "at+jwt")


def intact():
    return api.tx(audit.verify) == []


def refused_as(answer, code):
    return ("(" + code) in api.text(answer)


def internal(frm, to, amount):
    return json.dumps({"fromAccountId": frm, "toAccountId": to, "amount": amount, "memo": "save"})


def device_body(public_key, rooted=False, password=None):
    b = {"publicKey": api.b64(public_key), "platform": "and", "rooted": rooted, "attested": True,
         "integrityToken": "t"}
    if password is not None:
        b["password"] = password
    return json.dumps(b)


class Customer:
    def __init__(self, client, rooted=False):
        self.client = client
        self.name = api.register(client, "m" + key()[:12] + "@bastion.example", PASSWORD)
        self.token = api.token(client, self.name, PASSWORD)
        self.checking = self.accounts()[0]["id"]
        self.key = api.TestKeys()
        self.device = self.register(self.key, rooted)

    def register(self, pair, rooted):
        plain = self.token
        self.token = aged(plain, 0, ["pwd", "otp", "mfa"])
        try:
            answer = self.post("/api/devices", device_body(pair.public_key, rooted, PASSWORD))
        finally:
            self.token = plain
        assert answer.status_code == 200, api.text(answer)
        d = api.parse(answer)
        assert d["trusted"] == (not rooted)
        return d["id"]

    def send(self, method, path, body=None, headers=None):
        return api.send(self.client, method, path, self.token, "" if body is None else body, headers)

    def get(self, path):
        return api.get(self.client, path, self.token)

    def post(self, path, body="{}", headers=None):
        return self.send("POST", path, body, headers)

    def keyed(self, path, body, k=None):
        return self.post(path, body, {"Idempotency-Key": k or key()})

    def accounts(self):
        answer = self.get("/api/accounts")
        assert answer.status_code == 200
        return api.parse(answer)

    def balance(self, account):
        for a in self.accounts():
            if a["id"] == account:
                return a["balance"]
        raise AssertionError("no account " + account)

    def deposit(self, account, amount):
        answer = self.keyed("/api/accounts/" + account + "/deposit", json.dumps({"amount": amount, "memo": "cash"}))
        assert answer.status_code == 200, api.text(answer)

    def open(self, asset, kind):
        answer = self.post("/api/accounts", json.dumps({"asset": asset, "kind": kind, "name": "x"}))
        assert answer.status_code == 200, api.text(answer)
        return api.parse(answer)["id"]

    def signature(self, method, path, body, pair, ts, n, idempotency_key):
        signed = "|".join([method, path, hashlib.sha256(body.encode("utf-8")).hexdigest(),
                           idempotency_key or "", n, str(ts)])
        return "v1;device=%s;ts=%d;nonce=%s;sig=%s" % (self.device, ts, n, api.b64(pair.sign(signed.encode("utf-8"))))

    def signed(self, path, body, idempotency_key, pair=None, ts=None, n=None):
        headers = {"Bastion-Signature": self.signature("POST", path, body, pair or self.key,
                                                       now() if ts is None else ts, n or nonce(), idempotency_key)}
        if idempotency_key is not None:
            headers["Idempotency-Key"] = idempotency_key
        return self.post(path, body, headers)

    def signed_as(self, method, path, body):
        return self.send(method, path, body,
                         {"Bastion-Signature": self.signature(method, path, body, self.key, now(), nonce(), None)})

    def unsigned(self, method, path, body):
        return self.send(method, path, body)

    def add_payee(self, other):
        answer = self.signed("/api/payees", json.dumps({"email": other.name, "nickname": "friend"}), None)
        assert answer.status_code == 200, api.text(answer)
        return api.parse(answer)["id"]

    def pay_body(self, payee, amount, frm=None):
        return json.dumps({"fromAccountId": frm or self.checking, "payeeId": payee, "amount": amount,
                           "memo": "rent"})


def totp(secret, offset_millis):
    return str(Otp.totp(Base32.decode(secret), now() + offset_millis, 30, 6, "SHA1"))


def add_passkey(username, credential, label):
    api.tx(lambda s: s.add(Passkey(id=api.b64(credential), username=username, label=label,
                                   public_key=api.b64(b"\x01"), sign_count=0, created=1, last_used=2)))


def passkey_exists(credential):
    return api.tx(lambda s: s.scalars(select(Passkey.id).where(Passkey.id == api.b64(credential))).first()) \
        is not None


def test_lists_and_removes_only_the_callers_passkeys(client):
    c = Customer(client)
    other = Customer(client)
    credential = key().encode("utf-8")
    add_passkey(c.name, credential, "phone")
    pid = api.b64(credential)
    listed = api.parse(c.get("/api/account/passkeys"))
    assert len(listed) == 1
    assert listed[0]["label"] == "phone"
    assert listed[0]["id"] == pid
    assert api.parse(other.get("/api/account/passkeys")) == []
    remove = "/api/account/passkeys/" + pid + "/remove"
    right = json.dumps({"password": PASSWORD})
    assert other.unsigned("POST", remove, right).status_code == 404
    assert c.unsigned("POST", remove, "{}").status_code == 403
    assert c.unsigned("POST", remove, json.dumps({"password": "not it"})).status_code == 403
    assert len(api.parse(c.get("/api/account/passkeys"))) == 1
    removed = c.unsigned("POST", remove, right)
    assert removed.status_code == 200, api.text(removed)
    assert api.parse(removed) == []
    second = key().encode("utf-8")
    add_passkey(c.name, second, "laptop")
    signed = c.signed_as("POST", "/api/account/passkeys/" + api.b64(second) + "/remove", "{}")
    assert signed.status_code == 200, api.text(signed)
    assert not passkey_exists(second)
    assert not passkey_exists(credential)
    assert intact()


def test_lists_the_ledgers_assets(client):
    c = Customer(client)
    answer = c.get("/api/assets")
    assert answer.status_code == 200, api.text(answer)
    seen = 0
    for asset in api.parse(answer):
        if asset["code"] == "USD":
            assert asset["decimals"] == 2
            assert asset["kind"] == "FIAT"
            seen += 1
        elif asset["code"] == "ETH":
            assert asset["decimals"] == 9
            assert asset["kind"] == "CRYPTO"
            seen += 1
    assert seen == 2


def test_moves_money_between_own_accounts(client):
    c = Customer(client)
    c.deposit(c.checking, 50000)
    savings = c.open("USD", "SAVINGS")
    answer = c.keyed("/api/transfers", internal(c.checking, savings, 12000))
    assert answer.status_code == 200, api.text(answer)
    assert c.balance(c.checking) == 38000
    assert c.balance(savings) == 12000
    assert len(api.parse(c.get("/api/accounts/" + savings + "/postings"))) == 1
    assert intact()


def test_a_move_between_two_currencies_is_refused_not_a_fault(client):
    c = Customer(client)
    c.deposit(c.checking, 50000)
    euros = c.open("EUR", "CHECKING")
    answer = c.keyed("/api/transfers", internal(c.checking, euros, 2500))
    assert answer.status_code == 400, api.text(answer)
    assert c.balance(c.checking) == 50000
    assert c.balance(euros) == 0


def test_refuses_what_the_account_does_not_hold(client):
    c = Customer(client)
    savings = c.open("USD", "SAVINGS")
    assert c.keyed("/api/transfers", internal(c.checking, savings, 5000)).status_code == 409
    assert c.balance(c.checking) == 0


def test_a_retry_moves_money_once(client):
    c = Customer(client)
    c.deposit(c.checking, 50000)
    savings = c.open("USD", "SAVINGS")
    k = key()
    first = c.keyed("/api/transfers", internal(c.checking, savings, 7000), k)
    again = c.keyed("/api/transfers", internal(c.checking, savings, 7000), k)
    assert again.status_code == 200, api.text(again)
    assert api.parse(first)["entryId"] == api.parse(again)["entryId"]
    assert c.balance(savings) == 7000
    assert c.keyed("/api/transfers", internal(c.checking, savings, 9000), k).status_code == 422
    assert c.post("/api/transfers", internal(c.checking, savings, 9000)).status_code == 400


def test_a_step_up_needs_a_signature(client):
    c = Customer(client)
    c.deposit(c.checking, 500000)
    savings = c.open("USD", "SAVINGS")
    body = internal(c.checking, savings, 200000)
    assert c.keyed("/api/transfers", body).status_code == 403
    assert c.signed("/api/transfers", body, key()).status_code == 200


def test_a_replayed_signature_is_refused(client):
    a = Customer(client)
    b = Customer(client)
    a.deposit(a.checking, 50000)
    payee = a.add_payee(b)
    body = a.pay_body(payee, 3000)
    ts = now()
    n = nonce()
    k = key()
    first = a.signed("/api/transfers", body, k, ts=ts, n=n)
    assert first.status_code == 200, api.text(first)
    assert a.signed("/api/transfers", body, k, ts=ts, n=n).status_code == 403
    assert a.signed("/api/transfers", body, key(), ts=ts, n=n).status_code == 403
    assert b.balance(b.checking) == 3000


def test_a_bad_signature_is_refused(client):
    a = Customer(client)
    b = Customer(client)
    a.deposit(a.checking, 50000)
    payee = a.add_payee(b)
    assert a.signed("/api/transfers", a.pay_body(payee, 1000), key(), pair=api.TestKeys()).status_code == 403
    swap_key = key()
    sig = a.signature("POST", "/api/transfers", a.pay_body(payee, 10), a.key, now(), nonce(), swap_key)
    assert a.post("/api/transfers", a.pay_body(payee, 9000),
                  {"Bastion-Signature": sig, "Idempotency-Key": swap_key}).status_code == 403
    rekeyed = a.signature("POST", "/api/transfers", a.pay_body(payee, 10), a.key, now(), nonce(), key())
    assert a.post("/api/transfers", a.pay_body(payee, 10),
                  {"Bastion-Signature": rekeyed, "Idempotency-Key": key()}).status_code == 403
    assert a.keyed("/api/transfers", a.pay_body(payee, 10)).status_code == 403
    assert b.balance(b.checking) == 0


def test_a_skewed_clock_is_refused(client):
    a = Customer(client)
    b = Customer(client)
    a.deposit(a.checking, 50000)
    payee = a.add_payee(b)
    assert a.signed("/api/transfers", a.pay_body(payee, 1000), key(), ts=now() - 5 * 60 * 1000).status_code == 403
    assert a.signed("/api/transfers", a.pay_body(payee, 1000), key(), ts=now() + 5 * 60 * 1000).status_code == 403


def test_removing_and_adding_a_payee_again_keeps_its_cooling_off(client):
    a = Customer(client)
    b = Customer(client)
    a.deposit(a.checking, 100000)
    payee = a.add_payee(b)
    assert a.signed("/api/transfers", a.pay_body(payee, 10000), key()).status_code == 200
    assert a.signed_as("DELETE", "/api/payees/" + payee, "").status_code == 200
    assert payee not in api.text(a.get("/api/payees"))
    assert a.signed("/api/transfers", a.pay_body(payee, 1), key()).status_code == 404
    assert a.add_payee(b) == payee
    again = a.signed("/api/transfers", a.pay_body(payee, 1), key())
    assert again.status_code == 409
    assert "new-payee-receive-until-their" in api.text(again), api.text(again)
    assert b.balance(b.checking) == 10000


def test_new_payees_are_capped_per_day_removed_ones_counted(client):
    a = Customer(client)
    for _ in range(5):
        pid = a.add_payee(Customer(client))
        assert a.signed_as("DELETE", "/api/payees/" + pid, "").status_code == 200
    sixth = Customer(client)
    refused = a.signed("/api/payees", json.dumps({"email": sixth.name, "nickname": "x"}), None)
    assert refused.status_code == 429, api.text(refused)


def test_staff_need_a_second_factor(client):
    coded = api.token(client, api.AUDITOR)
    assert api.get(client, "/api/books/trial-balance", coded).status_code == 200
    plain = aged(coded, 0, ["pwd"])
    assert api.get(client, "/api/books/trial-balance", plain).status_code == 403


def test_production_refuses_the_shipped_settings():
    config.check_production(True, "", "", "localhost", "http://localhost:8080")
    for c in (("", "k", "bank.example", "https://bank.example"),
              ("/keys.json", "", "bank.example", "https://bank.example"),
              ("/keys.json", "k", "localhost", "https://bank.example"),
              ("/keys.json", "k", "bank.example", "http://localhost:8080")):
        with pytest.raises(RuntimeError):
            config.check_production(False, *c)
    config.check_production(False, "/keys.json", "k", "bank.example", "https://bank.example")


def test_a_new_payee_is_cooling_off(client):
    a = Customer(client)
    b = Customer(client)
    a.deposit(a.checking, 100000)
    payee = a.add_payee(b)
    assert a.signed("/api/transfers", a.pay_body(payee, 6000), key()).status_code == 200
    assert a.signed("/api/transfers", a.pay_body(payee, 4000), key()).status_code == 200
    assert a.signed("/api/transfers", a.pay_body(payee, 1), key()).status_code == 409
    assert b.balance(b.checking) == 10000


def test_the_daily_limit_holds(client):
    a = Customer(client)
    a.deposit(a.checking, 2000000)
    path = "/api/accounts/" + a.checking + "/withdraw"
    assert a.signed(path, '{"amount":500001}', key()).status_code == 409
    assert a.signed(path, '{"amount":500000}', key()).status_code == 200
    assert a.signed(path, '{"amount":500000}', key()).status_code == 200
    assert a.signed(path, '{"amount":1}', key()).status_code == 409
    assert a.balance(a.checking) == 1000000


def test_a_rooted_device_keeps_money_at_home(client):
    a = Customer(client)
    b = Customer(client)
    a.deposit(a.checking, 50000)
    payee = a.add_payee(b)
    rooted = api.TestKeys()
    a.device = a.register(rooted, True)
    a.key = rooted
    assert a.signed("/api/transfers", a.pay_body(payee, 1000), key()).status_code == 403
    assert a.signed("/api/accounts/" + a.checking + "/withdraw", '{"amount":10}', key()).status_code == 403
    savings = a.open("USD", "SAVINGS")
    assert a.signed("/api/transfers", internal(a.checking, savings, 1000), key()).status_code == 200
    assert b.balance(b.checking) == 0


def test_another_customers_account_does_not_exist(client):
    a = Customer(client)
    b = Customer(client)
    a.deposit(a.checking, 50000)
    assert b.get("/api/accounts/" + a.checking + "/postings").status_code == 404
    assert b.get("/api/accounts/nope/postings").status_code == 404
    assert b.keyed("/api/transfers", internal(a.checking, b.checking, 100)).status_code == 404
    assert a.balance(a.checking) == 50000


def test_a_frozen_card_is_declined(client):
    a = Customer(client)
    a.deposit(a.checking, 50000)
    issued = a.signed_as("POST", "/api/accounts/" + a.checking + "/card", "")
    assert issued.status_code == 200, api.text(issued)
    card = api.parse(issued)
    assert len(card["last4"]) == 4
    spend = "/api/cards/" + card["id"] + "/spend"
    coffee = json.dumps({"amount": 450, "merchant": "Coffee"})
    assert a.keyed(spend, coffee).status_code == 200
    assert a.post("/api/cards/" + card["id"] + "/freeze", "").status_code == 200
    assert a.keyed(spend, coffee).status_code == 409
    unfreeze = "/api/cards/" + card["id"] + "/unfreeze"
    assert a.post(unfreeze, "").status_code == 403
    assert a.signed_as("POST", unfreeze, "").status_code == 200
    assert a.keyed(spend, coffee).status_code == 200
    assert a.balance(a.checking) == 49100


def test_adding_a_device_needs_a_fresh_second_factor_sign_in(client):
    c = Customer(client)
    public_key = api.TestKeys().public_key
    no_password = device_body(public_key)
    right = device_body(public_key, password=PASSWORD)
    plain = c.post("/api/devices", right)
    assert plain.status_code == 403
    assert "second-factor-add-device" in api.text(plain), api.text(plain)
    fresh = c.token
    c.token = aged(fresh, 30, ["pwd", "otp", "mfa"])
    assert c.post("/api/devices", no_password).status_code == 403
    c.token = aged(fresh, 1, ["pwd", "otp", "mfa"])
    assert c.post("/api/devices", no_password).status_code == 200
    assert intact()


def test_a_passkey_sign_in_adds_a_device(client):
    c = Customer(client)
    assert claims_of(c.token)["amr"] == ["pwd"]
    no_password = device_body(api.TestKeys().public_key)
    assert c.post("/api/devices", no_password).status_code == 403
    c.token = aged(c.token, 1, ["hwk"])
    assert c.post("/api/devices", no_password).status_code == 403
    assert c.post("/api/devices", no_password[:-1] + ',"password":"' + PASSWORD + '"}').status_code == 200
    c.token = aged(c.token, 1, ["hwk", "user", "mfa"])
    assert c.post("/api/devices", no_password).status_code == 200


def test_coins_leave_only_signed_to_an_allow_listed_address(client):
    c = Customer(client)
    wallet = c.open("BTC", "WALLET")
    c.deposit(wallet, 50000000)
    path = "/api/accounts/" + wallet + "/crypto-withdraw"
    nowhere = '{"addressId":"nope","amount":100000}'
    assert c.keyed(path, nowhere).status_code == 403
    assert c.signed(path, nowhere, key()).status_code == 403
    add = json.dumps({"asset": "BTC", "address": "bc1qexampleexampleexample0000", "label": "cold"})
    assert c.post("/api/crypto/addresses", add).status_code == 403
    added = c.signed("/api/crypto/addresses", add, None)
    assert added.status_code == 200, api.text(added)
    aid = api.parse(added)["id"]
    spare = c.signed("/api/crypto/addresses", json.dumps({"asset": "BTC", "address": "bc1qspareexamplespareexample00",
                                                          "label": "spare"}), None)
    spare_id = api.parse(spare)["id"]
    assert c.unsigned("DELETE", "/api/crypto/addresses/" + spare_id, "").status_code == 403
    assert c.signed_as("DELETE", "/api/crypto/addresses/" + spare_id, "").status_code == 200
    body = json.dumps({"addressId": aid, "amount": 100000})
    assert c.signed(path, body, key()).status_code == 409, "still cooling off"
    api.tx(lambda s: s.execute(text("UPDATE crypto_address SET usable_at = :t WHERE id = :i"),
                               {"t": now() - 1000, "i": aid}))
    assert c.keyed(path, body).status_code == 403
    sent = c.signed(path, body, key())
    assert sent.status_code == 200, api.text(sent)
    assert c.balance(wallet) == 50000000 - 100000
    assert c.signed(path, json.dumps({"addressId": aid, "amount": 20000000}), key()).status_code == 409
    big = json.dumps({"addressId": aid, "amount": 16000000})
    assert c.signed(path, big, key()).status_code == 200
    assert c.signed(path, big, key()).status_code == 200
    assert c.signed(path, big, key()).status_code == 409
    assert c.balance(wallet) == 50000000 - 32100000
    assert intact()


def test_client_idempotency_keys_are_the_owners_and_never_system_keys(client):
    a = Customer(client)
    b = Customer(client)
    a.deposit(a.checking, 50000)
    b.deposit(b.checking, 50000)
    a_savings = a.open("USD", "SAVINGS")
    b_savings = b.open("USD", "SAVINGS")
    k = key()
    assert a.keyed("/api/transfers", internal(a.checking, a_savings, 100), k).status_code == 200
    theirs = b.keyed("/api/transfers", internal(b.checking, b_savings, 100), k)
    assert theirs.status_code == 200, api.text(theirs)
    assert b.balance(b_savings) == 100
    hijack = a.keyed("/api/transfers", internal(a.checking, a_savings, 100), "hold:" + key())
    assert hijack.status_code == 400, api.text(hijack)
    assert a.balance(a_savings) == 100


def test_an_app_enrolled_with_a_password_token_does_not_stand_in_for_the_password(client):
    c = Customer(client)
    fresh = c.token
    c.token = aged(fresh, 30)
    with_password = json.dumps({"password": PASSWORD})
    assert c.post("/api/account/mfa/totp", with_password).status_code == 403
    c.token = fresh
    assert c.post("/api/account/mfa/totp", "{}").status_code == 403
    started = c.post("/api/account/mfa/totp", with_password)
    assert started.status_code == 200, api.text(started)
    secret = api.parse(started)["secret"]
    confirmed = c.post("/api/account/mfa/totp/confirm", json.dumps({"code": totp(secret, 0), "password": PASSWORD}))
    assert confirmed.status_code == 200, api.text(confirmed)
    no_password = device_body(api.TestKeys().public_key)
    assert c.post("/api/devices", no_password).status_code == 403
    c.token = aged(fresh, 1, ["pwd", "otp", "mfa"])
    assert c.post("/api/devices", no_password).status_code == 200


def test_an_order_is_signed_and_held_to_the_limits(client):
    a = Customer(client)
    b = Customer(client)
    a.deposit(a.checking, 2000000)
    b_wallet = b.open("BTC", "WALLET")
    b.deposit(b_wallet, 16000000)
    path = "/api/exchange/orders"
    resting = json.dumps({"market": "BTC-USD", "side": "BUY", "type": "LIMIT", "price": 5500000,
                          "quantity": 1000000, "budget": 0})
    assert a.keyed(path, resting).status_code == 403, "a token alone places nothing"
    placed = a.signed(path, resting, key())
    assert placed.status_code == 200, api.text(placed)
    big = json.dumps({"market": "BTC-USD", "side": "BUY", "type": "LIMIT", "price": 5900000, "quantity": 10000000,
                      "budget": 0})
    assert refused_as(a.signed(path, big, key()), "more-than-payment-may-move")
    ask = json.dumps({"market": "BTC-USD", "side": "SELL", "type": "LIMIT", "price": 5900000, "quantity": 8000000,
                      "budget": 0})
    assert b.signed(path, ask, key()).status_code == 200
    take = ask.replace("SELL", "BUY")
    filled = a.signed(path, take, key())
    assert filled.status_code == 200, api.text(filled)
    assert "FILLED" in api.text(filled), api.text(filled)
    assert refused_as(a.signed(path, take, key()), "would-pass-limit-day")
    withdraw = "/api/accounts/" + a.checking + "/withdraw"
    assert a.signed(withdraw, '{"amount":500000}', key()).status_code == 200
    assert refused_as(a.signed(withdraw, '{"amount":30000}', key()), "would-pass-limit-day")
    assert intact()


def test_a_strong_sign_in_must_still_be_fresh_to_enrol_an_app(client):
    c = Customer(client)
    fresh = c.token
    c.token = aged(fresh, 30, ["hwk", "user", "mfa"])
    assert c.post("/api/account/mfa/totp", "{}").status_code == 403
    c.token = aged(fresh, 1, ["hwk", "user", "mfa"])
    started = c.post("/api/account/mfa/totp", "{}")
    assert started.status_code == 200, api.text(started)


def test_the_simulated_verifier_runs_only_on_a_development_profile():
    assert devices.simulated_for_profile(True) is not None
    with pytest.raises(RuntimeError):
        devices.simulated_for_profile(False)


def test_wrong_passwords_at_once_are_all_counted(client):
    user = api.register(client, "m" + key()[:12] + "@bastion.example", PASSWORD)
    api.together([lambda: api.tx(lambda s: security.failed(s, user))] * 5)
    assert api.tx(lambda s: security.locked(s, user)), "five failures at once lock the account"


def test_an_order_hold_cannot_be_moved_by_the_customer(client):
    c = Customer(client)
    c.deposit(c.checking, 50000)
    hold = api.tx(lambda s: ledger.open_account(s, c.name, "USD", "HOLD", "hold").id)
    assert c.keyed("/api/transfers", internal(hold, c.checking, 1)).status_code == 404
    assert c.keyed("/api/transfers", internal(c.checking, hold, 1)).status_code == 404
    assert c.keyed("/api/accounts/" + hold + "/deposit", '{"amount":100,"memo":"x"}').status_code == 404
    assert c.signed("/api/accounts/" + hold + "/withdraw", '{"amount":1}', key()).status_code == 404


def test_a_new_payees_limit_is_valued_in_usd_across_currencies(client):
    a = Customer(client)
    b = Customer(client)
    a.deposit(a.checking, 100000)
    euros = a.open("EUR", "CHECKING")
    a.deposit(euros, 100000)
    b.open("EUR", "CHECKING")
    payee = a.add_payee(b)
    assert a.signed("/api/transfers", a.pay_body(payee, 5000), key()).status_code == 200
    refused = a.signed("/api/transfers", a.pay_body(payee, 4600, euros), key())
    assert refused_as(refused, "new-payee-receive-until-their"), api.text(refused)
    c = Customer(client)
    c_euros = c.open("EUR", "CHECKING")
    c.deposit(c_euros, 100000)
    c_payee = c.add_payee(b)
    alone = c.signed("/api/transfers", c.pay_body(c_payee, 9500, c_euros), key())
    assert refused_as(alone, "new-payee-receive-until-their"), api.text(alone)


def test_the_step_up_threshold_is_valued_in_usd(client):
    c = Customer(client)
    euros = c.open("EUR", "CHECKING")
    c.deposit(euros, 500000)
    savings = c.open("EUR", "SAVINGS")
    body = internal(euros, savings, 95000)
    assert c.keyed("/api/transfers", body).status_code == 403
    assert c.signed("/api/transfers", body, key()).status_code == 200


def test_sensitive_card_payee_and_device_changes_are_signed(client):
    a = Customer(client)
    b = Customer(client)
    assert a.post("/api/accounts/" + a.checking + "/card", "").status_code == 403
    issued = a.signed_as("POST", "/api/accounts/" + a.checking + "/card", "")
    assert issued.status_code == 200, api.text(issued)
    limit = "/api/cards/" + api.parse(issued)["id"] + "/limit"
    assert a.unsigned("PUT", limit, '{"dailyLimit":100}').status_code == 200
    assert a.unsigned("PUT", limit, '{"dailyLimit":5000}').status_code == 403
    assert a.signed_as("PUT", limit, '{"dailyLimit":5000}').status_code == 200
    assert a.unsigned("PUT", limit, '{"dailyLimit":5000}').status_code == 200
    assert a.unsigned("PUT", limit, '{"dailyLimit":5001}').status_code == 403
    payee = "/api/payees/" + a.add_payee(b)
    rename = json.dumps({"email": b.name, "nickname": "Landlord"})
    assert a.unsigned("PUT", payee, rename).status_code == 403
    assert a.signed_as("PUT", payee, rename).status_code == 200
    assert a.unsigned("DELETE", payee, "").status_code == 403
    assert a.signed_as("DELETE", payee, "").status_code == 200
    second = a.register(api.TestKeys(), False)
    revoke = "/api/devices/" + second + "/revoke"
    assert a.unsigned("POST", revoke, "{}").status_code == 403
    assert a.unsigned("POST", revoke, json.dumps({"password": "not it"})).status_code == 403
    assert a.unsigned("POST", revoke, json.dumps({"password": PASSWORD})).status_code == 200
    third = a.register(api.TestKeys(), False)
    assert a.signed_as("POST", "/api/devices/" + third + "/revoke", "{}").status_code == 200


def test_the_daily_limit_counts_every_currency(client):
    a = Customer(client)
    a.deposit(a.checking, 2000000)
    euros = a.open("EUR", "CHECKING")
    a.deposit(euros, 2000000)
    assert a.signed("/api/accounts/" + euros + "/withdraw", '{"amount":460000}', key()).status_code == 409
    usd = "/api/accounts/" + a.checking + "/withdraw"
    assert a.signed(usd, '{"amount":500000}', key()).status_code == 200
    assert a.signed(usd, '{"amount":500000}', key()).status_code == 200
    assert a.signed("/api/accounts/" + euros + "/withdraw", '{"amount":1}', key()).status_code == 409


def test_accounts_opened_at_once_stay_under_the_cap(client):
    c = Customer(client)
    for _ in range(len(c.accounts()), 18):
        c.open("USD", "SAVINGS")
    body = json.dumps({"asset": "USD", "kind": "SAVINGS", "name": "r"})
    api.together([lambda: c.post("/api/accounts", body)] * 6)
    assert len(c.accounts()) == 20


def _nudge(account_id, by):
    api.tx(lambda s: s.execute(text("UPDATE ledger_account SET balance = balance + :b WHERE id = :i"),
                               {"b": by, "i": account_id}))


def test_verify_finds_a_balance_its_postings_do_not_explain(client):
    c = Customer(client)
    c.deposit(c.checking, 1234)
    assert api.tx(lambda s: ledger.verify(s, [c.name])) == []
    _nudge(c.checking, 1)
    problems = api.tx(lambda s: ledger.verify(s, [c.name]))
    _nudge(c.checking, -1)
    assert len(problems) == 1, problems


def _detail(seq, detail):
    api.tx(lambda s: s.execute(text("UPDATE audit_event SET detail = :d WHERE seq = :s"), {"d": detail, "s": seq}))


def test_the_audit_chain_is_verified_across_pages():
    def many(s):
        for i in range(520):
            audit.append(s, "pager", "PAGE_TEST", "s", "#%d" % i)
    api.tx(many)
    assert intact()
    last = api.tx(lambda s: int(s.execute(text("SELECT MAX(seq) FROM audit_event")).scalar()))
    _detail(last - 1, "changed")
    problems = api.tx(audit.verify)
    _detail(last - 1, "#518")
    assert len(problems) == 1, problems
    assert intact()


def test_isolation_is_read_from_tx_isolation_where_the_new_name_is_unknown():
    def query(sql):
        if "@@transaction_isolation" in sql:
            raise IOError("Unknown system variable 'transaction_isolation'")
        return "READ-COMMITTED"
    assert db.isolation_level(query) == "READ-COMMITTED"


def test_a_payee_answers_the_same_whether_or_not_anyone_banks_there(client):
    a = Customer(client)
    a.deposit(a.checking, 50000)
    added = a.signed("/api/payees", json.dumps({"email": "nobody-" + key()[:10] + "@bastion.example",
                                                "nickname": "x"}), None)
    assert added.status_code == 200, api.text(added)
    ghost = api.parse(added)["id"]
    paid = a.signed("/api/transfers", a.pay_body(ghost, 100), key())
    assert paid.status_code == 409
    assert refused_as(paid, "payee-cannot-receive"), api.text(paid)


def test_paying_a_frozen_customer_does_not_say_frozen(client):
    a = Customer(client)
    b = Customer(client)
    a.deposit(a.checking, 50000)
    payee = a.add_payee(b)
    api.tx(lambda s: ledger.freeze(s, b.checking, True))
    paid = a.signed("/api/transfers", a.pay_body(payee, 100), key())
    assert paid.status_code == 409
    assert refused_as(paid, "payee-cannot-receive"), api.text(paid)
    assert a.balance(a.checking) == 50000



def _meet_before(monkeypatch, module, name):
    """Holds the first two calls of ``module.name`` until both arrive, so
    two copies of a request have both looked for an earlier one and found
    none: the race the retry exists for, every run."""
    import threading
    gate = threading.Barrier(2, timeout=10)
    seen = []
    real = getattr(module, name)

    def met(*a, **k):
        seen.append(1)
        if len(seen) <= 2:
            try:
                gate.wait()
            except threading.BrokenBarrierError:
                pass  # SQLite takes turns, so the other copy never arrives
        return real(*a, **k)

    monkeypatch.setattr(module, name, met)


def test_two_copies_of_one_deposit_at_once_move_money_once(client, monkeypatch):
    # Money.move's retry: both copies find no entry; the one that loses the
    # unique index rolls back and, asked again, answers the first receipt.
    from bastion.money import money
    c = Customer(client)
    before = c.balance(c.checking)
    k = key()
    body = json.dumps({"amount": 1234, "memo": "twice"})
    answers = []
    _meet_before(monkeypatch, money.ledger, "post")
    api.together([lambda: answers.append(c.keyed("/api/accounts/" + c.checking + "/deposit", body, k))] * 2)
    assert [a.status_code for a in answers] == [200] * 2, [api.text(a) for a in answers]
    assert len({api.parse(a)["entryId"] for a in answers}) == 1
    assert c.balance(c.checking) == before + 1234
    assert intact()


def test_two_copies_of_one_order_at_once_place_it_once(client, monkeypatch):
    # Exchange.place's retry, on the (owner, client_key) index.
    from bastion.exchange import exchange
    c = Customer(client)
    c.deposit(c.checking, 2000000)
    k = key()
    body = json.dumps({"market": "BTC-USD", "side": "BUY", "type": "LIMIT", "price": 5500000,
                       "quantity": 1000000, "budget": 0})
    answers = []
    _meet_before(monkeypatch, exchange, "_lock")
    api.together([lambda: answers.append(c.signed("/api/exchange/orders", body, k))] * 2)
    assert [a.status_code for a in answers] == [200] * 2, [api.text(a) for a in answers]
    assert len({api.parse(a)["id"] for a in answers}) == 1
    assert intact()
