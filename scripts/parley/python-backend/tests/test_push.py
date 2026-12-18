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

"""``PushTest``: what a recipient's devices are sent, and what they are not."""
import api
from api import copy, get, ok, post, put
from parley.chat import conversations
from parley.push import push_devices


def test_an_offline_recipient_is_woken_with_nothing_in_the_push(client):
    alice = api.user("push-a")
    bob = api.user("push-b")
    alices = api.device(client, alice)
    bobs = api.device(client, bob)
    api.register_push(client, bob, "push-b-phone", "and")
    chat = api.conversation(client, alice, conversations.DIRECT, "", bob)
    api.send_message(client, alice, alices, chat, "p-1", [copy(bob, bobs)])
    pushes = api.pushes_to("push-b-phone")
    assert pushes
    message = pushes[-1]
    assert message["data"]["type"] == "sync"
    assert api.sealed(bobs) not in str(message), message


def test_turning_message_notifications_off_stops_the_wake(client):
    alice = api.user("quiet-a")
    bob = api.user("quiet-b")
    alices = api.device(client, alice)
    bobs = api.device(client, bob)
    api.register_push(client, bob, "quiet-b-phone", "and")
    prefs = ok(get(client, "/api/account/preferences", bob))
    prefs["notifyMessages"] = False
    ok(put(client, "/api/account/preferences", bob, prefs))
    chat = api.conversation(client, alice, conversations.DIRECT, "", bob)
    api.send_message(client, alice, alices, chat, "q-1", [copy(bob, bobs)])
    assert api.pushes_to("quiet-b-phone") == []


def test_a_call_rings_the_voip_token_and_not_the_others(client):
    alice = api.user("ring-a")
    bob = api.user("ring-b")
    api.register_push(client, bob, "ring-b-voip", push_devices.VOIP)
    api.register_push(client, bob, "ring-b-phone", "and")
    chat = api.conversation(client, alice, conversations.DIRECT, "", bob)
    ok(post(client, "/api/calls", alice, {"conversationId": chat, "video": False}))
    voip = api.pushes_to("ring-b-voip")
    assert len(voip) == 1
    assert voip[0]["data"]["cn1call"]["displayName"] == "ring-a"
    phone = api.pushes_to("ring-b-phone")
    assert len(phone) == 1
    assert phone[0]["data"]["type"] == "call"
    assert phone[0]["data"].get("cn1call") is None
