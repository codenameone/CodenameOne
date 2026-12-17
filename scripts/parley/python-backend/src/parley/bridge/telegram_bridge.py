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

"""``TelegramBridge``: a Telegram bot linked to conversations."""
import json

from parley import config, http_client
from parley.bridge import signatures

NETWORK = "TELEGRAM"


def _token():
    return config.get("parley.telegram.token", "")


def _secret():
    return config.get("parley.telegram.secret", "")


def configured():
    return len(_token()) > 0 and len(_secret()) >= 16


def bot_name():
    return config.get("parley.telegram.bot", "") if configured() else ""


def authentic(path_secret, header):
    return configured() and signatures.same(_secret(), path_secret) and signatures.same(_secret(), header)


def send(external_chat, sender_name, text):
    api = config.get("parley.telegram.api", "https://api.telegram.org")
    body = {"chat_id": external_chat, "text": sender_name + ": " + text}
    sent = http_client.request("POST", api + "/bot" + _token() + "/sendMessage", ["Content-Type: application/json"],
                               json.dumps(body, separators=(",", ":")).encode("utf-8"))
    if not sent.is_success():
        raise IOError("Telegram answered %d" % sent.status)


def message(update):
    """``[chat, sender, text, update id]`` of a Telegram update that carries
    a person's text message, else None."""
    m = update.get("message")
    if not isinstance(m, dict):
        return None
    chat = m.get("chat")
    text = m.get("text")
    if not isinstance(chat, dict) or not isinstance(text, str):
        return None
    sender = "Someone"
    from_ = m.get("from")
    if isinstance(from_, dict):
        if from_.get("is_bot") is True:
            return None
        first = from_.get("first_name")
        if isinstance(first, str):
            sender = first
    chat_id = chat.get("id")
    if chat_id is None:
        return None
    update_id = update.get("update_id")
    return [_id(chat_id), sender, text, "" if update_id is None else _id(update_id)]


def _id(value):
    if isinstance(value, (int, float)) and not isinstance(value, bool):
        return str(int(value))
    return str(value)
