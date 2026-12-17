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

"""``GroupTest``: who may change a group, invite links, leaving, channels."""
import api
from api import delete, get, ok, post, put
from parley.chat import conversations


def test_only_admins_change_a_group(client):
    owner = api.user("g-owner")
    member = api.user("g-member")
    other = api.user("g-other")
    group = api.conversation(client, owner, conversations.GROUP, "Climbers", member)
    seen = ok(get(client, "/api/conversations/" + group, member))
    assert seen["myRole"] == "MEMBER"
    assert len(seen["members"]) == 2
    assert post(client, "/api/conversations/" + group + "/members", member,
                {"username": other, "role": "MEMBER"}).status_code == 403
    ok(put(client, "/api/conversations/" + group + "/members/" + member, owner,
           {"username": member, "role": "ADMIN"}))
    ok(post(client, "/api/conversations/" + group + "/members", member, {"username": other, "role": "MEMBER"}))
    assert len(ok(get(client, "/api/conversations/" + group, owner))["members"]) == 3
    assert delete(client, "/api/conversations/" + group + "/members/" + owner, member).status_code == 409
    assert put(client, "/api/conversations/" + group, owner,
               {"title": "Climbers", "about": "", "disappearingSeconds": 17, "adminsOnly": False}).status_code == 400
    edited = ok(put(client, "/api/conversations/" + group, owner,
                    {"title": "Climbers", "about": "Tuesdays", "disappearingSeconds": 3600, "adminsOnly": False}))
    assert api.number(edited, "disappearingSeconds") == 3600


def test_an_invite_link_lets_someone_join(client):
    owner = api.user("i-owner")
    guest = api.user("i-guest")
    group = api.conversation(client, owner, conversations.GROUP, "Book club")
    code = ok(post(client, "/api/conversations/" + group + "/invite", owner))["code"]
    assert ok(get(client, "/api/invites/" + code, guest))["title"] == "Book club"
    assert ok(post(client, "/api/invites/" + code + "/join", guest))["id"] == group
    assert get(client, "/api/invites/not-a-code", guest).status_code == 404


def test_an_owner_who_leaves_hands_the_group_on(client):
    owner = api.user("l-owner")
    member = api.user("l-member")
    group = api.conversation(client, owner, conversations.GROUP, "Choir", member)
    post(client, "/api/conversations/" + group + "/leave", owner)
    assert get(client, "/api/conversations/" + group, owner).status_code == 404
    assert ok(get(client, "/api/conversations/" + group, member))["myRole"] == "OWNER"


def test_only_admins_post_in_a_channel(client):
    owner = api.user("c-owner")
    reader = api.user("c-reader")
    readers = api.device(client, reader)
    channel = api.conversation(client, owner, conversations.CHANNEL, "News", reader)
    assert ok(get(client, "/api/conversations/" + channel, reader))["adminsOnly"] is True
    assert post(client, "/api/messages", reader,
                {"conversationId": channel, "senderDevice": readers, "clientId": "n-1", "kind": "MESSAGE",
                 "copies": [], "plaintext": ""}).status_code == 403
