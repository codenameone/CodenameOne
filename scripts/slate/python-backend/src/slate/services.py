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

"""``Services``: the providers the settings pick -- text messages, payments
and calendars (push is ``slate.push.sender``). Each is made once, by the same
rules as the Java server, and a provider whose settings are wrong is a
``Misconfigured`` one that logs the problem and refuses every call."""
from slate import config
from slate.pay.misconfigured_payments import MisconfiguredPayments
from slate.pay.simulated_payments import SimulatedPayments
from slate.pay.stripe_payments import StripePayments, WebTransport
from slate.sms.senders import (ConsoleSmsSender, MessageBirdSmsSender, MisconfiguredSmsSender, TwilioSmsSender,
                               VonageSmsSender)

ISSUER_KEY = "cn1.security.authorizationserver.issuer"

_made = {}


def _missing(prefix, names_and_values):
    out = []
    for i in range(0, len(names_and_values) - 1, 2):
        v = names_and_values[i + 1]
        if v is None or not v.strip():
            out.append(prefix + names_and_values[i])
    return ", ".join(out)


def _unset(service, provider, missing):
    return service + " provider '" + provider + "' is not configured; set " + missing


def _choose_sms():
    chosen = config.get("slate.sms.provider", "").strip()
    kind = chosen if chosen else ("console" if config.is_development() else "twilio")
    lower = kind.lower()
    if lower == "console":
        if not config.is_development():
            return MisconfiguredSmsSender("slate.sms.provider=console only prints codes and is refused on the '"
                                          + config.profile() + "' profile; set it to twilio, vonage or messagebird")
        return ConsoleSmsSender()
    if lower == "twilio":
        sid = config.get("slate.sms.twilio.sid", "")
        token = config.get("slate.sms.twilio.token", "")
        from_ = config.get("slate.sms.twilio.from", "")
        missing = _missing("slate.sms.twilio.", ["sid", sid, "token", token, "from", from_])
        return MisconfiguredSmsSender(_unset("SMS", "twilio", missing)) if missing else TwilioSmsSender(
            sid, token, from_)
    if lower == "vonage":
        key = config.get("slate.sms.vonage.key", "")
        secret = config.get("slate.sms.vonage.secret", "")
        from_ = config.get("slate.sms.vonage.from", "")
        missing = _missing("slate.sms.vonage.", ["key", key, "secret", secret, "from", from_])
        return MisconfiguredSmsSender(_unset("SMS", "vonage", missing)) if missing else VonageSmsSender(
            key, secret, from_)
    if lower == "messagebird":
        key = config.get("slate.sms.messagebird.key", "")
        originator = config.get("slate.sms.messagebird.originator", "")
        missing = _missing("slate.sms.messagebird.", ["key", key, "originator", originator])
        return MisconfiguredSmsSender(_unset("SMS", "messagebird", missing)) if missing else MessageBirdSmsSender(
            key, originator)
    return MisconfiguredSmsSender("slate.sms.provider is '" + kind + "', which is none of twilio, vonage, "
                                  "messagebird or console")


def _choose_payments():
    chosen = config.get("slate.payments.provider", "").strip()
    kind = chosen if chosen else ("simulated" if config.is_development() else "stripe")
    if kind.lower() == "simulated":
        return SimulatedPayments()
    if kind.lower() != "stripe":
        return MisconfiguredPayments(kind, "slate.payments.provider is '" + kind
                                     + "', which is neither stripe nor simulated")
    secret = config.get("slate.payments.stripe.secret", "")
    public_url = config.get("slate.public.url", "")
    address = public_url if public_url else config.get(ISSUER_KEY, "")
    missing = _missing("", ["slate.payments.stripe.secret", secret,
                            "slate.public.url (or " + ISSUER_KEY + ")", address])
    if missing:
        return MisconfiguredPayments("stripe", _unset("payments", "stripe", missing))
    while address.endswith("/"):
        address = address[:-1]
    return StripePayments(WebTransport(secret), address + "/pay/return")


def sms():
    if "sms" not in _made:
        _made["sms"] = _choose_sms()
    return _made["sms"]


def payments():
    if "payments" not in _made:
        _made["payments"] = _choose_payments()
    return _made["payments"]


def calendar_sources():
    if "calendars" not in _made:
        from slate.catalog import catalog
        from slate.sync.calendar_sources import CalendarSources
        _made["calendars"] = CalendarSources(
            config.get("slate.calendar.google.id", "").strip(), config.get("slate.calendar.google.secret", "").strip(),
            config.get("slate.calendar.microsoft.id", "").strip(),
            config.get("slate.calendar.microsoft.secret", "").strip(), config.is_development(),
            catalog.zone(config.get("slate.timezone", "Europe/London")))
    return _made["calendars"]


def reset_for_tests():
    _made.clear()
    from slate.push import sender
    del sender._sender[:]
