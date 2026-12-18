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

"""The text-message senders: ``SmsSender`` is ``send(phone, text)``, raising
``IOError`` when the message was not sent, and ``delivers()``, true when a
sent message reaches a phone (so the code need not be handed back)."""
import base64
import json
import sys

from plaza import http_client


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
    """``SmsForm.of``: the pairs as an encoded form body."""
    out = []
    for i in range(0, len(pairs) - 1, 2):
        out.append(encode(pairs[i]) + "=" + encode(pairs[i + 1]))
    return "&".join(out).encode("utf-8")


class ConsoleSmsSender:
    def send(self, phone, text):
        sys.stdout.write("[sms] to " + phone + ": " + text + "\n")
        sys.stdout.flush()

    def delivers(self):
        return False


class MisconfiguredSmsSender:
    def __init__(self, problem):
        self.problem = problem
        sys.stderr.write("[config] " + problem + "\n")

    def send(self, phone, text):
        sys.stderr.write("[config] a text message was not sent: " + self.problem + "\n")
        raise IOError(self.problem)

    def delivers(self):
        return True


class TwilioSmsSender:
    def __init__(self, account_sid, auth_token, from_):
        self.account_sid = account_sid
        self.auth_token = auth_token
        self.from_ = from_

    def send(self, phone, text):
        headers = ["Authorization: Basic " + base64.b64encode((self.account_sid + ":" + self.auth_token)
                                                              .encode("utf-8")).decode("ascii"),
                   "Content-Type: application/x-www-form-urlencoded"]
        sent = http_client.request("POST", "https://api.twilio.com/2010-04-01/Accounts/"
                                   + encode(self.account_sid) + "/Messages.json", headers,
                                   form("To", phone, "From", self.from_, "Body", text))
        if not sent.is_success():
            raise IOError("Twilio answered %d" % sent.status)

    def delivers(self):
        return True


class VonageSmsSender:
    URL = "https://rest.nexmo.com/sms/json"

    def __init__(self, api_key, api_secret, from_):
        self.api_key = api_key
        self.api_secret = api_secret
        self.from_ = from_

    def send(self, phone, text):
        to = phone[1:] if phone.startswith("+") else phone
        sent = http_client.request("POST", self.URL, ["Content-Type: application/x-www-form-urlencoded"],
                                   form("api_key", self.api_key, "api_secret", self.api_secret, "to", to,
                                        "from", self.from_, "text", text))
        if sent.status != 200:
            raise IOError("Vonage answered %d" % sent.status)
        try:
            answer = json.loads(sent.body)
        except ValueError:
            raise IOError("Vonage's answer is not JSON")
        messages = answer.get("messages") if isinstance(answer, dict) else None
        if not isinstance(messages, list) or len(messages) == 0:
            raise IOError("Vonage's answer lists no message")
        for entry in messages:
            status = entry.get("status") if isinstance(entry, dict) else None
            if status != "0":
                raise IOError("Vonage refused the message with status %s" % status)

    def delivers(self):
        return True


class MessageBirdSmsSender:
    URL = "https://rest.messagebird.com/messages"

    def __init__(self, access_key, originator):
        self.access_key = access_key
        self.originator = originator

    def send(self, phone, text):
        headers = ["Authorization: AccessKey " + self.access_key,
                   "Content-Type: application/x-www-form-urlencoded"]
        sent = http_client.request("POST", self.URL, headers,
                                   form("recipients", phone, "originator", self.originator, "body", text))
        if sent.status != 201:
            raise IOError("MessageBird answered %d" % sent.status)

    def delivers(self):
        return True
