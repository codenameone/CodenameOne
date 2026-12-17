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

"""``WhatsAppCloudBridge``: a WhatsApp Business number linked to
conversations, through Meta's cloud API."""
import json

from parley import config, http_client
from parley.bridge import signatures

NETWORK = "WHATSAPP"


def _token():
    return config.get("parley.whatsapp.token", "")


def _phone():
    return config.get("parley.whatsapp.phone", "")


def _app_secret():
    return config.get("parley.whatsapp.secret", "")


def _verify_token():
    return config.get("parley.whatsapp.verify", "")


def configured():
    return len(_token()) > 0 and len(_phone()) > 0 and len(_app_secret()) > 0 and len(_verify_token()) > 0


def verifies(mode, given):
    return configured() and mode == "subscribe" and signatures.same(_verify_token(), given)


def signed(body, header):
    return (configured() and header is not None and header.startswith("sha256=")
            and signatures.same(signatures.hmac_hex(_app_secret(), body), header[7:]))


def send(external_chat, sender_name, text):
    api = config.get("parley.whatsapp.api", "https://graph.facebook.com/v21.0")
    body = {"messaging_product": "whatsapp", "to": external_chat, "type": "text",
            "text": {"body": sender_name + ": " + text}}
    sent = http_client.request("POST", api + "/" + _phone() + "/messages",
                               ["Content-Type: application/json", "Authorization: Bearer " + _token()],
                               json.dumps(body, separators=(",", ":")).encode("utf-8"))
    if not sent.is_success():
        raise IOError("WhatsApp answered %d" % sent.status)


def _list(value):
    return value if isinstance(value, list) else []


def messages(payload):
    """``[from, name, text, message id]`` of each text message in a webhook
    delivery."""
    out = []
    for entry in _list(payload.get("entry")):
        if not isinstance(entry, dict):
            continue
        for change in _list(entry.get("changes")):
            if not isinstance(change, dict) or not isinstance(change.get("value"), dict):
                continue
            value = change["value"]
            name = ""
            contacts = _list(value.get("contacts"))
            if contacts and isinstance(contacts[0], dict) and isinstance(contacts[0].get("profile"), dict):
                n = contacts[0]["profile"].get("name")
                name = n if isinstance(n, str) else ""
            for m in _list(value.get("messages")):
                if not isinstance(m, dict):
                    continue
                from_ = m.get("from")
                text = m.get("text")
                if not isinstance(from_, str) or not isinstance(text, dict) or not isinstance(text.get("body"), str):
                    continue
                wamid = m.get("id")
                out.append([from_, name if len(name) > 0 else from_, text["body"],
                            wamid if isinstance(wamid, str) else ""])
    return out
