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

"""``CallTest``: ringing, answering, busy lines, setup kept for a late callee."""
import api
from api import get, ok, post, put
from parley.chat import conversations


def start(client, caller, chat, video):
    return ok(post(client, "/api/calls", caller, {"conversationId": chat, "video": video}))


def signal(client, who, call, type_, device):
    return ok(post(client, "/api/calls/" + call + "/signal", who,
                   {"callId": call, "type": type_, "payload": "v=0", "fromDevice": device}))


def raw_signal(client, who, call, type_, payload, device):
    return post(client, "/api/calls/" + call + "/signal", who,
                {"callId": call, "type": type_, "payload": payload, "fromDevice": device})


def line(who):
    return api.rows("SELECT id FROM call_line WHERE id = :i", i=who)


def test_a_call_rings_is_answered_and_ends(client):
    alice = api.user("call-a")
    bob = api.user("call-b")
    alices = api.device(client, alice)
    bobs = api.device(client, bob)
    chat = api.conversation(client, alice, conversations.DIRECT, "", bob)
    call = start(client, alice, chat, True)
    id_ = call["id"]
    assert call["state"] == "RINGING"
    assert call["callee"] == bob
    signal(client, alice, id_, "OFFER", alices)
    assert raw_signal(client, bob, id_, "ACCEPT", "", alices).status_code == 400
    assert signal(client, bob, id_, "ACCEPT", bobs)["state"] == "ACCEPTED"
    bobs_other = api.device(client, bob)
    assert raw_signal(client, bob, id_, "ACCEPT", "", bobs_other).status_code == 409
    signal(client, bob, id_, "ANSWER", bobs)
    assert signal(client, alice, id_, "END", alices)["state"] == "ENDED"
    history = ok(get(client, "/api/calls", bob))
    assert history[0]["id"] == id_
    eve = api.user("call-e")
    assert raw_signal(client, eve, id_, "END", "", "").status_code == 404


def test_a_caller_who_hangs_up_first_leaves_a_missed_call(client):
    alice = api.user("miss-a")
    bob = api.user("miss-b")
    chat = api.conversation(client, alice, conversations.DIRECT, "", bob)
    id_ = start(client, alice, chat, False)["id"]
    assert signal(client, alice, id_, "END", "")["state"] == "MISSED"


def test_someone_already_in_a_call_is_busy(client):
    alice = api.user("busy-a")
    bob = api.user("busy-b")
    carol = api.user("busy-c")
    start(client, alice, api.conversation(client, alice, conversations.DIRECT, "", bob), False)
    second = start(client, carol, api.conversation(client, carol, conversations.DIRECT, "", bob), False)
    assert second["state"] == "BUSY"
    assert api.number(second, "endedAt") > 0


def test_the_database_holds_each_person_to_one_live_call(client):
    alice = api.user("line-a")
    bob = api.user("line-b")
    chat = api.conversation(client, alice, conversations.DIRECT, "", bob)
    api.sql("INSERT INTO call_line (id, call_id) VALUES (:i, :c)", i=bob, c="racer")
    assert start(client, alice, chat, False)["state"] == "BUSY"
    api.sql("DELETE FROM call_line WHERE id = :i", i=bob)
    id_ = start(client, alice, chat, False)["id"]
    assert line(bob)
    signal(client, alice, id_, "END", "")
    assert not line(bob)
    assert not line(alice)
    assert start(client, alice, chat, False)["state"] == "RINGING"


def test_a_blocked_caller_never_takes_the_callees_line(client):
    alice = api.user("blockcall-a")
    bob = api.user("blockcall-b")
    carol = api.user("blockcall-c")
    api.device(client, alice)
    api.device(client, bob)
    api.device(client, carol)
    chat = api.conversation(client, alice, conversations.DIRECT, "", bob)
    other = api.conversation(client, carol, conversations.DIRECT, "", bob)
    ok(put(client, "/api/blocks/" + alice, bob))
    assert start(client, alice, chat, False)["state"] == "RINGING"
    assert line(alice)
    assert not line(bob)
    assert start(client, carol, other, False)["state"] == "RINGING"


def test_the_offer_waits_for_a_callee_that_was_not_connected(client):
    alice = api.user("setup-a")
    bob = api.user("setup-b")
    alices = api.device(client, alice)
    bobs = api.device(client, bob)
    chat = api.conversation(client, alice, conversations.DIRECT, "", bob)
    id_ = start(client, alice, chat, True)["id"]
    signal(client, alice, id_, "OFFER", alices)
    signal(client, alice, id_, "ICE", alices)
    offer, candidates = api.rows("SELECT offer, candidates FROM call_setup WHERE id = :i", i=id_)[0]
    assert offer == "v=0"
    assert candidates == "v=0\n"
    signal(client, bob, id_, "ACCEPT", bobs)
    assert api.rows("SELECT id FROM call_setup WHERE id = :i", i=id_) == []


def test_groups_are_not_called(client):
    alice = api.user("gcall-a")
    bob = api.user("gcall-b")
    group = api.conversation(client, alice, conversations.GROUP, "Band", bob)
    assert post(client, "/api/calls", alice, {"conversationId": group, "video": False}).status_code == 400


def test_the_ice_servers_come_from_the_configuration(client):
    alice = api.user("ice-a")
    assert ok(get(client, "/api/calls/ice", alice))["servers"] == []
