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

"""``MessagingTest``: keys, routing of sealed copies, blocking, the demo bot."""
import base64

import api
from api import ID_PUBLIC, PRE, copy, delete, get, ok, post, put
from parley.chat import conversations


def test_a_device_must_sign_its_pre_key_with_its_identity_key(client):
    who = api.user("signer")
    assert post(client, "/api/devices", who, api.registration(PRE[0], PRE[1])).status_code == 400
    device = api.device(client, who)
    devices = ok(get(client, "/api/devices", who))
    assert len(devices) == 1
    assert devices[0]["id"] == device


def test_each_one_time_pre_key_is_handed_out_once(client):
    asker = api.user("asker")
    owner = api.user("keyholder")
    device = api.device(client, owner)
    path = "/api/keys/" + owner + "/" + device
    first = ok(get(client, path, asker))
    second = ok(get(client, path, asker))
    third = ok(get(client, path, asker))
    assert api.number(first["oneTimePreKey"], "id") == 1
    assert api.number(second["oneTimePreKey"], "id") == 2
    assert third.get("oneTimePreKey") is None
    assert third["signedPreKey"]["publicKey"] == PRE[0]
    assert third["identityKey"] == ID_PUBLIC
    assert api.number(ok(get(client, "/api/devices/" + device + "/prekeys/count", owner)), "remaining") == 0


def test_a_message_goes_to_every_other_device_and_none_other(client):
    alice = api.user("router-a")
    bob = api.user("router-b")
    phone = api.device(client, alice)
    laptop = api.device(client, alice)
    bobs = api.device(client, bob)
    chat = api.conversation(client, alice, conversations.DIRECT, "", bob)
    missing = api.send_message(client, alice, phone, chat, "m-1", [copy(bob, bobs)])
    assert missing["messageId"] == ""
    assert missing["missing"][0]["deviceId"] == laptop
    assert api.envelopes(client, bob, bobs) == []
    both = [copy(bob, bobs), copy(alice, laptop)]
    sent = api.send_message(client, alice, phone, chat, "m-1", both)
    message_id = sent["messageId"]
    assert len(message_id) > 0
    assert api.send_message(client, alice, phone, chat, "m-1", both)["messageId"] == message_id
    waiting = api.envelopes(client, bob, bobs)
    assert len(waiting) == 1
    envelope = waiting[0]
    assert envelope["sender"] == alice
    assert envelope["senderDevice"] == phone
    assert envelope["ciphertext"] == api.sealed(bobs)
    assert envelope["header"] == "h:" + bobs
    stored = api.rows("SELECT payload FROM envelope WHERE id = :i", i=envelope["id"])
    assert bytes(stored[0][0]) == base64.b64decode(api.sealed(bobs))
    assert len(api.envelopes(client, alice, laptop)) == 1
    assert api.envelopes(client, alice, phone) == []
    ok(post(client, "/api/messages/" + bobs + "/ack", bob, {"ids": [envelope["id"]]}))
    assert api.envelopes(client, bob, bobs) == []
    assert get(client, "/api/messages/" + laptop + "?limit=100", bob).status_code == 404


def test_a_stranger_cannot_see_or_write_to_a_conversation(client):
    alice = api.user("private-a")
    bob = api.user("private-b")
    eve = api.user("private-e")
    eves = api.device(client, eve)
    chat = api.conversation(client, alice, conversations.DIRECT, "", bob)
    assert get(client, "/api/conversations/" + chat, eve).status_code == 404
    assert post(client, "/api/messages", eve,
                {"conversationId": chat, "senderDevice": eves, "clientId": "x", "kind": "MESSAGE",
                 "copies": [], "plaintext": ""}).status_code == 404
    assert api.conversation(client, bob, conversations.DIRECT, "", alice) == chat


def test_a_blocked_senders_messages_are_dropped_without_saying_so(client):
    alice = api.user("blocked-a")
    bob = api.user("blocker-b")
    alices = api.device(client, alice)
    bobs = api.device(client, bob)
    chat = api.conversation(client, alice, conversations.DIRECT, "", bob)
    ok(put(client, "/api/blocks/" + alice, bob))
    sent = api.send_message(client, alice, alices, chat, "b-1", [copy(bob, bobs)])
    assert len(sent["messageId"]) > 0
    assert api.envelopes(client, bob, bobs) == []
    disguised = api.send_message(client, alice, alices, chat, "b-2", [copy(alice, bobs)])
    assert disguised["messageId"] == ""
    assert disguised["stale"][0]["deviceId"] == bobs
    assert api.envelopes(client, bob, bobs) == []


def test_the_demo_bot_answers_in_plain_text(client):
    alice = api.user("bot-friend")
    alices = api.device(client, alice)
    chat = api.conversation(client, alice, conversations.DIRECT, "", conversations.BOT)
    assert ok(get(client, "/api/conversations/" + chat, alice))["bridge"] == "BOT"
    api.say(client, alice, alices, chat, "hi-1", "hello")
    reply = api.await_message(client, alice, alices, conversations.BOT)
    assert reply is not None, "the bot did not answer"
    assert api.text_of(reply).startswith("Hi "), api.text_of(reply)
