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

"""``BridgeTest``: linking a group to Telegram and WhatsApp."""
import hmac
import hashlib
import json

import api
from api import get, ok, post
from parley.chat import conversations

TELEGRAM_SECRET = "test-telegram-secret-0123"
WHATSAPP_SECRET = "test-whatsapp-app-secret"


def link(client, who, conversation, network, chat):
    return post(client, "/api/bridges", who, {"conversationId": conversation, "network": network,
                                              "externalChat": chat, "label": ""}).status_code


def webhook(client, path, body, headers=None):
    return client.post(path, data=body, content_type="application/json", headers=headers or {})


def test_a_groups_admin_links_it_to_telegram(client):
    owner = api.user("tg-owner")
    member = api.user("tg-member")
    members = api.device(client, member)
    group = api.conversation(client, owner, conversations.GROUP, "Hikers", member)
    assert ok(get(client, "/api/bridges/status", member))["telegram"] is True
    assert link(client, member, group, "TELEGRAM", "-100200") == 403
    assert link(client, owner, group, "TELEGRAM", "-100200") == 200
    assert link(client, owner, group, "TELEGRAM", "-100200") == 409
    assert ok(get(client, "/api/conversations/" + group, member))["bridge"] == "TELEGRAM"
    update = ('{"update_id":1,"message":{"message_id":5,"from":{"id":7,"is_bot":false,"first_name":"Tomas"},'
              '"chat":{"id":-100200,"type":"group"},"text":"See you at eight"}}')
    header = {"X-Telegram-Bot-Api-Secret-Token": TELEGRAM_SECRET}
    assert webhook(client, "/bridge/telegram/wrong", update, header).status_code == 404
    assert webhook(client, "/bridge/telegram/" + TELEGRAM_SECRET, update).status_code == 404
    assert webhook(client, "/bridge/telegram/" + TELEGRAM_SECRET, update, header).status_code == 200
    arrived = api.await_message(client, member, members, conversations.BOT)
    assert arrived is not None
    assert api.text_of(arrived) == "Tomas (Telegram): See you at eight"
    assert webhook(client, "/bridge/telegram/" + TELEGRAM_SECRET, update, header).status_code == 200
    from_bridge = [e for e in api.envelopes(client, member, members)
                   if e.get("sender") == conversations.BOT and e.get("kind") == "MESSAGE"]
    assert len(from_bridge) == 1


def test_a_direct_chat_is_never_bridged(client):
    alice = api.user("tg-direct-a")
    bob = api.user("tg-direct-b")
    chat = api.conversation(client, alice, conversations.DIRECT, "", bob)
    assert link(client, alice, chat, "TELEGRAM", "-100300") == 400


def test_whatsapp_proves_itself_with_a_signature(client):
    owner = api.user("wa-owner")
    owners = api.device(client, owner)
    group = api.conversation(client, owner, conversations.GROUP, "Support")
    assert link(client, owner, group, "WHATSAPP", "15550001") == 200
    answer = client.get("/bridge/whatsapp?hub.mode=subscribe&hub.verify_token=test-verify&hub.challenge=abc")
    assert answer.get_data(as_text=True) == "abc"
    assert client.get("/bridge/whatsapp?hub.mode=subscribe&hub.verify_token=wrong&hub.challenge=abc"
                      ).status_code == 404
    body = json.dumps({"entry": [{"changes": [{"value": {
        "contacts": [{"profile": {"name": "Rosa"}}],
        "messages": [{"from": "15550001", "type": "text", "text": {"body": "Is it open today?"}}]}}]}]})
    assert webhook(client, "/bridge/whatsapp", body, {"X-Hub-Signature-256": "sha256=00"}).status_code == 404
    signature = hmac.new(WHATSAPP_SECRET.encode(), body.encode(), hashlib.sha256).hexdigest()
    assert webhook(client, "/bridge/whatsapp", body,
                   {"X-Hub-Signature-256": "sha256=" + signature}).status_code == 200
    arrived = api.await_message(client, owner, owners, conversations.BOT)
    assert arrived is not None
    assert api.text_of(arrived) == "Rosa (WhatsApp): Is it open today?"
