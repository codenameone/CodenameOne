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

"""``StripePayments``: cards through Stripe's HTTP API. A card is typed on
Stripe's hosted page, never here; the server keeps the customer, the payment
method's token and the references of holds and refunds.

The network is a ``Transport``: ``send(method, path, form, idempotency_key)``
answering a ``Reply``. The tests replace it with a script of canned answers.
"""
import json

from slate import ids
from slate.pay.payment_provider import (REFUND_FAILED, REFUND_PENDING, REFUND_SUCCEEDED, Card, PaymentDeclinedError,
                                        Refund, Setup)

API = "https://api.stripe.com"

_SAFE = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789.-*_"


def encode(value):
    """``URLEncoder.encode(value, "UTF-8")``."""
    out = []
    for b in value.encode("utf-8"):
        c = chr(b)
        if c in _SAFE:
            out.append(c)
        elif c == " ":
            out.append("+")
        else:
            out.append("%%%02X" % b)
    return "".join(out)


def form(*pairs):
    out = []
    for i in range(0, len(pairs) - 1, 2):
        out.append(encode(pairs[i]) + "=" + encode("" if pairs[i + 1] is None else pairs[i + 1]))
    return "&".join(out)


class Reply:
    def __init__(self, status, body):
        self.status = status
        self.body = body


class WebTransport:
    def __init__(self, secret):
        self.secret = secret

    def send(self, method, path, form_body, idempotency_key):
        import urllib.error
        import urllib.request
        headers = {"Authorization": "Bearer " + self.secret}
        if form_body is not None:
            headers["Content-Type"] = "application/x-www-form-urlencoded"
        if idempotency_key:
            headers["Idempotency-Key"] = idempotency_key
        data = None if form_body is None else form_body.encode("utf-8")
        req = urllib.request.Request(API + path, data=data, method=method, headers=headers)
        try:
            with urllib.request.urlopen(req, timeout=30) as answer:
                return Reply(answer.status, answer.read().decode("utf-8"))
        except urllib.error.HTTPError as e:
            return Reply(e.code, e.read().decode("utf-8", "replace"))
        except urllib.error.URLError as e:
            raise IOError(str(e))


def _object(body):
    try:
        value = json.loads(body or "")
    except ValueError:
        raise IOError("not JSON")
    if not isinstance(value, dict):
        raise IOError("not an object")
    return value


def _text(obj, key):
    v = obj.get(key)
    return v if isinstance(v, str) else ""


def _number(obj, key):
    v = obj.get(key)
    return int(v) if isinstance(v, (int, float)) and not isinstance(v, bool) else 0


def _id(obj):
    out = _text(obj, "id")
    if len(out) == 0:
        raise IOError("The payment processor's answer has no id")
    return out


def _brand(name):
    if len(name) == 0:
        return "Card"
    return name[0].upper() + name[1:] if "a" <= name[0] <= "z" else name


def _ascii_lower(text):
    return "".join(chr(ord(c) + 32) if "A" <= c <= "Z" else c for c in text)


def _refund_state(stripe):
    if stripe == "succeeded":
        return REFUND_SUCCEEDED
    if stripe == "failed" or stripe == "canceled":
        return REFUND_FAILED
    return REFUND_PENDING


class StripePayments:
    def __init__(self, transport, return_url):
        self.transport = transport
        self.return_url = return_url

    def name(self):
        return "stripe"

    def create_customer(self, username, display_name):
        # Two first cards started together both find the account without a
        # customer and both ask for one. Only one reference is kept, and the
        # other would be left at the processor with nothing pointing at it.
        # With the same key the second request is answered with the first
        # one's customer. The key is a digest, since the header is logged in
        # places an address should not be, and it covers the name too: the
        # processor refuses a key it has seen with other fields, and a customer
        # who renamed themselves between two attempts must not be refused.
        # The price is one orphan in a case that takes two mishaps: the
        # answer to the first attempt is lost, and the customer renames
        # themselves before trying again. The second customer is the one
        # kept; the first holds no card and no money, and is left at the
        # processor rather than looked up by address on every first card.
        key = "customer-" + ids.sha256(username + "\n" + display_name)
        made = self._ask("POST", "/v1/customers", form("email", username, "name", display_name,
                                                       "metadata[slate_user]", username), key)
        return _id(made)

    def forget_customer(self, customer):
        # Deleting a customer detaches its payment methods too. 404 is the
        # answer for one deleted by a request whose answer never arrived.
        reply = self.transport.send("DELETE", "/v1/customers/" + encode(customer), None, "")
        if reply.status != 404 and (reply.status < 200 or reply.status >= 300):
            raise IOError("The payment processor answered %d to deleting a customer" % reply.status)

    def start_card_setup(self, customer, setup_id):
        session = self._ask("POST", "/v1/checkout/sessions", form(
            "mode", "setup", "customer", customer, "payment_method_types[0]", "card",
            "client_reference_id", setup_id, "success_url", self.return_url + "?result=done",
            "cancel_url", self.return_url + "?result=cancelled"), "")
        setup = Setup()
        setup.hosted = True
        setup.reference = _id(session)
        setup.url = _text(session, "url")
        if len(setup.url) == 0:
            raise IOError("The payment processor returned no page to open")
        return setup

    def finish_card_setup(self, customer, reference, typed):
        session = self._ask("GET", "/v1/checkout/sessions/" + encode(reference)
                            + "?expand%5B%5D=setup_intent.payment_method", None, "")
        intent = session.get("setup_intent")
        method = intent.get("payment_method") if isinstance(intent, dict) else None
        if (_text(session, "status") != "complete" or not isinstance(intent, dict)
                or _text(intent, "status") != "succeeded" or not isinstance(method, dict)):
            raise PaymentDeclinedError("The card was not added. Try again.")
        # The session is looked up by a reference this server stored for this
        # customer, so this cannot differ -- unless something is very wrong, in
        # which case the card is not attached to anybody.
        if customer != _text(session, "customer"):
            raise IOError("The payment processor's session is for another customer")
        card = Card()
        card.token = _id(method)
        details = method.get("card")
        if isinstance(details, dict):
            card.brand = _brand(_text(details, "brand"))
            card.last4 = _text(details, "last4")
            card.exp_month = _number(details, "exp_month")
            card.exp_year = _number(details, "exp_year")
        return card

    def detach_card(self, customer, token):
        path = "/v1/payment_methods/" + encode(token)
        reply = self.transport.send("POST", path + "/detach", "", "")
        if 200 <= reply.status < 300 or reply.status == 404:
            # Detached, or no such card: 404 is the answer for one deleted
            # with its customer, or never there.
            return
        # Stripe refuses to detach a card that is attached to nobody, which
        # is what a second request finds after the first one's answer was
        # lost. Rather than read that from an error's wording, the card is
        # looked at: no longer this customer's, it is detached.
        now = self.transport.send("GET", path, None, "")
        if now.status == 404:
            return
        if 200 <= now.status < 300:
            try:
                method = _object(now.body)
            except IOError:
                method = None
            if method is not None and customer != _text(method, "customer"):
                return
        raise IOError("The payment processor answered %d to detaching a card" % reply.status)

    def charge(self, key, customer, token, amount_cents, currency, description):
        intent = self._ask("POST", "/v1/payment_intents", form(
            "amount", str(amount_cents), "currency", _ascii_lower(currency), "customer", customer,
            "payment_method", token, "off_session", "true", "confirm", "true", "description", description,
            "metadata[slate_charge]", key), key)
        if _text(intent, "status") != "succeeded":
            # Most often `requires_action`: the bank wants the cardholder to
            # approve it, and there is nobody at a screen to do so.
            raise PaymentDeclinedError("The card needs its owner's approval")
        return _id(intent)

    def authorize(self, key, customer, token, amount_cents, currency, description):
        intent = self._ask("POST", "/v1/payment_intents", form(
            "amount", str(amount_cents), "currency", _ascii_lower(currency), "customer", customer,
            "payment_method", token, "off_session", "true", "confirm", "true", "capture_method", "manual",
            "description", description, "metadata[slate_charge]", key), key)
        if _text(intent, "status") != "requires_capture":
            raise PaymentDeclinedError("The card needs its owner's approval")
        return _id(intent)

    def capture(self, reference, amount_cents):
        path = "/v1/payment_intents/" + encode(reference)
        if _text(self._ask("GET", path, None, None), "status") == "succeeded":
            return
        intent = self._ask("POST", path + "/capture", form("amount_to_capture", str(amount_cents)),
                           "capture-" + reference)
        if _text(intent, "status") != "succeeded":
            raise IOError("The hold was not captured: " + _text(intent, "status"))

    def release(self, reference):
        path = "/v1/payment_intents/" + encode(reference)
        if _text(self._ask("GET", path, None, None), "status") == "canceled":
            return
        self._ask("POST", path + "/cancel", form(), "release-" + reference)

    def refund(self, charge_reference, amount_cents):
        answer = self._ask("POST", "/v1/refunds", form("payment_intent", charge_reference,
                                                       "amount", str(amount_cents)), "refund-" + charge_reference)
        status = _refund_state(_text(answer, "status"))
        if status == REFUND_FAILED:
            raise IOError("The refund was not accepted: " + _text(answer, "status"))
        r = Refund()
        r.reference = _id(answer)
        # A pending refund can still fail or be canceled, so it is not yet a
        # refund to record as made: the caller keeps asking.
        r.pending = status == REFUND_PENDING
        return r

    def refund_status(self, refund_reference):
        return _refund_state(_text(self._ask("GET", "/v1/refunds/" + encode(refund_reference), None, None),
                                   "status"))

    def _ask(self, method, path, form_body, key):
        reply = self.transport.send(method, path, form_body, key)
        try:
            body = _object(reply.body)
        except IOError:
            raise IOError("The payment processor answered %d with something that is not JSON" % reply.status)
        if 200 <= reply.status < 300:
            return body
        error = body.get("error")
        if isinstance(error, dict):
            if _text(error, "type") == "card_error":
                message = _text(error, "message")
                raise PaymentDeclinedError(message if len(message) > 0 else "Your card was declined")
            raise IOError("The payment processor answered %d %s %s" % (reply.status, _text(error, "type"),
                                                                     _text(error, "code")))
        raise IOError("The payment processor answered %d" % reply.status)
