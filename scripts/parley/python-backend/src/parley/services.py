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

"""``Services``: the providers the settings pick -- text messages (push is ``parley.push.sender``). Each is made once, by the same
rules as the Java server, and a provider whose settings are wrong is a
``Misconfigured`` one that logs the problem and refuses every call."""
from parley import config
from parley.sms.senders import (ConsoleSmsSender, MessageBirdSmsSender, MisconfiguredSmsSender, TwilioSmsSender,
                               VonageSmsSender)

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
    chosen = config.get("parley.sms.provider", "").strip()
    kind = chosen if chosen else ("console" if config.is_development() else "twilio")
    lower = kind.lower()
    if lower == "console":
        if not config.is_development():
            return MisconfiguredSmsSender("parley.sms.provider=console only prints codes and is refused on the '"
                                          + config.profile() + "' profile; set it to twilio, vonage or messagebird")
        return ConsoleSmsSender()
    if lower == "twilio":
        sid = config.get("parley.sms.twilio.sid", "")
        token = config.get("parley.sms.twilio.token", "")
        from_ = config.get("parley.sms.twilio.from", "")
        missing = _missing("parley.sms.twilio.", ["sid", sid, "token", token, "from", from_])
        return MisconfiguredSmsSender(_unset("SMS", "twilio", missing)) if missing else TwilioSmsSender(
            sid, token, from_)
    if lower == "vonage":
        key = config.get("parley.sms.vonage.key", "")
        secret = config.get("parley.sms.vonage.secret", "")
        from_ = config.get("parley.sms.vonage.from", "")
        missing = _missing("parley.sms.vonage.", ["key", key, "secret", secret, "from", from_])
        return MisconfiguredSmsSender(_unset("SMS", "vonage", missing)) if missing else VonageSmsSender(
            key, secret, from_)
    if lower == "messagebird":
        key = config.get("parley.sms.messagebird.key", "")
        originator = config.get("parley.sms.messagebird.originator", "")
        missing = _missing("parley.sms.messagebird.", ["key", key, "originator", originator])
        return MisconfiguredSmsSender(_unset("SMS", "messagebird", missing)) if missing else MessageBirdSmsSender(
            key, originator)
    return MisconfiguredSmsSender("parley.sms.provider is '" + kind + "', which is none of twilio, vonage, "
                                  "messagebird or console")


def sms():
    if "sms" not in _made:
        _made["sms"] = _choose_sms()
    return _made["sms"]


def reset_for_tests():
    _made.clear()
    from parley.push import sender
    del sender._sender[:]
