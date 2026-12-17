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

"""``StripePaymentsTest``: what is asked of Stripe, and what is made of the
answers, with a transport that replays what Stripe says."""
import pytest

from slate.pay import payment_provider
from slate.pay.payment_provider import PaymentDeclinedError
from slate.pay.stripe_payments import Reply, StripePayments

RETURN = "https://slate.example/pay/return"


class Script:
    def __init__(self):
        self.asked = []
        self.forms = []
        self.keys = []
        self.replies = []

    def reply(self, status, body):
        self.replies.append(Reply(status, body))
        return self

    def send(self, method, path, form, idempotency_key):
        self.asked.append(method + " " + path)
        self.forms.append(form)
        self.keys.append(idempotency_key)
        if not self.replies:
            raise IOError("Nothing more was expected to be asked")
        return self.replies.pop(0)


def has(form, pair):
    assert ("&" + form + "&").find("&" + pair + "&") >= 0, "%s in %s" % (pair, form)


def fault(call):
    """The IOError a call raises, which must not be a declined card."""
    with pytest.raises(IOError) as e:
        call()
    assert not isinstance(e.value, PaymentDeclinedError), "That is a fault, not a refusal"
    return str(e.value)


def declined(call):
    with pytest.raises(PaymentDeclinedError) as e:
        call()
    return str(e.value)


def test_a_customer_is_made_with_the_accounts_name():
    script = Script().reply(200, '{"id":"cus_123","object":"customer"}')
    stripe = StripePayments(script, RETURN)
    assert stripe.name() == "stripe"
    assert stripe.create_customer("ada@slate.example", "Ada & Co") == "cus_123"
    assert script.asked[0] == "POST /v1/customers"
    form = script.forms[0]
    # Escaped, name and value both: an ampersand in a name must not start
    # another field.
    has(form, "email=ada%40slate.example")
    has(form, "name=Ada+%26+Co")
    has(form, "metadata%5Bslate_user%5D=ada%40slate.example")
    # The same request made twice makes one customer: the same key, which
    # does not spell the address out.
    key = script.keys[0]
    assert key.startswith("customer-") and key.find("slate.example") < 0, key
    script.reply(200, '{"id":"cus_123","object":"customer"}')
    stripe.create_customer("ada@slate.example", "Ada & Co")
    assert script.keys[1] == key
    script.reply(200, '{"id":"cus_124","object":"customer"}')
    stripe.create_customer("ada@slate.example", "Ada")
    assert key != script.keys[2], "another name is another request"


def test_a_customer_is_deleted_and_one_already_gone_counts_as_deleted():
    script = (Script().reply(200, '{"id":"cus_123","deleted":true}')
              .reply(404, '{"error":{"type":"invalid_request_error","code":"resource_missing"}}')
              .reply(500, "{}"))
    stripe = StripePayments(script, RETURN)
    stripe.forget_customer("cus_123")
    assert script.asked[0] == "DELETE /v1/customers/cus_123"
    assert script.forms[0] is None
    # Asked again after an answer that was lost.
    stripe.forget_customer("cus_123")
    # Anything else is not a deletion, and the closure it is part of fails.
    assert "500" in fault(lambda: stripe.forget_customer("cus_123"))


def test_a_removed_card_is_detached_and_one_already_detached_counts_as_detached():
    script = (Script()
              .reply(200, '{"id":"pm_1","object":"payment_method","customer":null}')
              # Gone with its customer.
              .reply(404, '{"error":{"type":"invalid_request_error","code":"resource_missing"}}')
              # Asked again after an answer that was lost: Stripe refuses to
              # detach a card attached to nobody, and the card says so.
              .reply(400, '{"error":{"type":"invalid_request_error"}}')
              .reply(200, '{"id":"pm_1","object":"payment_method","customer":null}')
              # Refused while the card is still this customer's: not detached.
              .reply(400, '{"error":{"type":"invalid_request_error"}}')
              .reply(200, '{"id":"pm_1","object":"payment_method","customer":"cus_123"}')
              .reply(500, "{}")
              .reply(500, "{}"))
    stripe = StripePayments(script, RETURN)
    stripe.detach_card("cus_123", "pm_1")
    assert script.asked[0] == "POST /v1/payment_methods/pm_1/detach"
    stripe.detach_card("cus_123", "pm_1")
    stripe.detach_card("cus_123", "pm_1")
    assert script.asked[3] == "GET /v1/payment_methods/pm_1"
    for _ in range(2):
        assert "detaching" in fault(lambda: stripe.detach_card("cus_123", "pm_1"))


def test_a_card_is_added_on_a_hosted_page_and_read_back():
    script = (Script()
              .reply(200, '{"id":"cs_test_1","object":"checkout.session",'
                          '"url":"https://checkout.stripe.com/c/pay/cs_test_1"}')
              .reply(200, '{"id":"cs_test_1","status":"complete","customer":"cus_123",'
                          '"setup_intent":{"id":"seti_1","status":"succeeded","payment_method":{"id":"pm_1",'
                          '"type":"card","card":{"brand":"visa","last4":"4242","exp_month":8,"exp_year":2031}}}}'))
    stripe = StripePayments(script, RETURN)
    setup = stripe.start_card_setup("cus_123", "setup9")
    assert setup.hosted
    assert setup.reference == "cs_test_1"
    assert setup.url == "https://checkout.stripe.com/c/pay/cs_test_1"
    assert script.asked[0] == "POST /v1/checkout/sessions"
    form = script.forms[0]
    has(form, "mode=setup")
    has(form, "customer=cus_123")
    has(form, "payment_method_types%5B0%5D=card")
    has(form, "client_reference_id=setup9")
    has(form, "success_url=https%3A%2F%2Fslate.example%2Fpay%2Freturn%3Fresult%3Ddone")
    has(form, "cancel_url=https%3A%2F%2Fslate.example%2Fpay%2Freturn%3Fresult%3Dcancelled")
    # No card is sent: it was typed on the processor's page.
    card = stripe.finish_card_setup("cus_123", "cs_test_1", None)
    assert script.asked[1] == "GET /v1/checkout/sessions/cs_test_1?expand%5B%5D=setup_intent.payment_method"
    assert script.forms[1] is None
    assert card.token == "pm_1"
    assert card.brand == "Visa"
    assert card.last4 == "4242"
    assert card.exp_month == 8
    assert card.exp_year == 2031


def test_a_setup_not_finished_or_somebody_elses_saves_no_card():
    # The user closed the page: the session is still open, with no card.
    script = Script().reply(200, '{"id":"cs_test_2","status":"open","customer":"cus_123","setup_intent":null}')
    assert "not added" in declined(lambda: StripePayments(script, RETURN).finish_card_setup(
        "cus_123", "cs_test_2", None))
    script = Script().reply(200, '{"id":"cs_test_3","status":"complete","customer":"cus_999",'
                                 '"setup_intent":{"status":"succeeded","payment_method":{"id":"pm_9",'
                                 '"card":{"brand":"visa","last4":"1111","exp_month":1,"exp_year":2030}}}}')
    assert "another customer" in fault(lambda: StripePayments(script, RETURN).finish_card_setup(
        "cus_123", "cs_test_3", None))
    # A page to open is the whole point of starting one.
    script = Script().reply(200, '{"id":"cs_test_4"}')
    assert "no page" in fault(lambda: StripePayments(script, RETURN).start_card_setup("cus_123", "setup1"))


def test_a_delivery_is_charged_once_with_nobody_at_the_screen():
    script = Script().reply(200, '{"id":"pi_1","object":"payment_intent","status":"succeeded","amount":1840}')
    stripe = StripePayments(script, RETURN)
    assert stripe.charge("delivery-77", "cus_123", "pm_1", 1840, "USD", "Slate delivery") == "pi_1"
    assert script.asked[0] == "POST /v1/payment_intents"
    form = script.forms[0]
    has(form, "amount=1840")
    has(form, "currency=usd")
    has(form, "customer=cus_123")
    has(form, "payment_method=pm_1")
    has(form, "off_session=true")
    has(form, "confirm=true")
    has(form, "description=Slate+delivery")
    has(form, "metadata%5Bslate_charge%5D=delivery-77")
    # The key that makes a charge sent twice a charge made once.
    assert script.keys[0] == "delivery-77"


def test_a_charge_the_bank_wants_approved_or_refuses_is_a_decline():
    script = Script().reply(200, '{"id":"pi_2","status":"requires_action"}')
    assert "approval" in declined(lambda: StripePayments(script, RETURN).charge(
        "k1", "cus_123", "pm_1", 500, "USD", "x"))
    # What Stripe answers for a card that is refused: 402, and words written
    # for the cardholder.
    script = Script().reply(402, '{"error":{"type":"card_error","code":"card_declined",'
                                 '"decline_code":"insufficient_funds","message":"Your card has insufficient funds."}}')
    assert declined(lambda: StripePayments(script, RETURN).charge(
        "k2", "cus_123", "pm_1", 500, "USD", "x")) == "Your card has insufficient funds."
    # Anything else is a fault, reported by status and code and without the
    # processor's message, which can quote the request.
    script = Script().reply(401, '{"error":{"type":"invalid_request_error","code":"api_key_invalid",'
                                 '"message":"Invalid API Key provided: sk_x"}}')
    message = fault(lambda: StripePayments(script, RETURN).charge("k3", "cus_123", "pm_1", 500, "USD", "x"))
    assert "401" in message
    assert "api_key_invalid" in message
    assert "sk_x" not in message
    script = Script().reply(502, "<html>Bad gateway</html>")
    assert "502" in fault(lambda: StripePayments(script, RETURN).charge("k4", "cus_123", "pm_1", 500, "USD", "x"))


def test_a_refund_returns_the_charge_once():
    script = (Script().reply(200, '{"id":"re_1","object":"refund","status":"succeeded"}')
              .reply(200, '{"id":"re_2","object":"refund","status":"failed"}'))
    stripe = StripePayments(script, RETURN)
    made = stripe.refund("pi_1", 1840)
    assert made.reference == "re_1"
    assert not made.pending
    assert script.asked[0] == "POST /v1/refunds"
    has(script.forms[0], "payment_intent=pi_1")
    has(script.forms[0], "amount=1840")
    assert script.keys[0] == "refund-pi_1"
    assert "failed" in fault(lambda: stripe.refund("pi_1", 1840))


def test_a_pending_refund_is_asked_about_until_it_ends():
    script = (Script().reply(200, '{"id":"re_3","object":"refund","status":"pending"}')
              .reply(200, '{"id":"re_4","object":"refund","status":"requires_action"}')
              .reply(200, '{"id":"re_3","object":"refund","status":"pending"}')
              .reply(200, '{"id":"re_3","object":"refund","status":"succeeded"}')
              .reply(200, '{"id":"re_4","object":"refund","status":"canceled"}')
              .reply(200, '{"id":"re_5","object":"refund","status":"failed"}'))
    stripe = StripePayments(script, RETURN)
    # Taken, but not yet money back: neither is a refund to record as made.
    pending = stripe.refund("pi_3", 900)
    assert pending.reference == "re_3"
    assert pending.pending
    assert stripe.refund("pi_4", 900).pending
    assert stripe.refund_status("re_3") == payment_provider.REFUND_PENDING
    assert script.asked[2] == "GET /v1/refunds/re_3"
    assert stripe.refund_status("re_3") == payment_provider.REFUND_SUCCEEDED
    # Canceled returned no more money than failed did.
    assert stripe.refund_status("re_4") == payment_provider.REFUND_FAILED
    assert stripe.refund_status("re_5") == payment_provider.REFUND_FAILED
