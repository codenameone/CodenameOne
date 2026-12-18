#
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
#
"""``LiveSocketTest``: the live channel through the served application
(``plaza.server``), FastAPI's test client standing in for the Java test's
hand-rolled WebSocket client."""
import pytest
from fastapi.testclient import TestClient
from starlette.websockets import WebSocketDisconnect

import api
from plaza.account import demo_accounts
from plaza.live import live_hub, live_tickets
from plaza.server import create_server


@pytest.fixture
def server():
    yield TestClient(create_server())


def ticket_for(username):
    return api.within(lambda s: live_tickets.issue(s, username))["ticket"]


def frame(type_, id_):
    return {"type": type_, "id": id_}


def closed_with(ws, code):
    with pytest.raises(WebSocketDisconnect) as closed:
        ws.receive_text()
    assert closed.value.code == code


def test_a_ticket_opens_the_channel_once_and_pushes_arrive(server):
    ticket = ticket_for(demo_accounts.MEMBER)
    with server.websocket_connect("/ws/live?ticket=" + ticket) as member:
        assert member.receive_text() == '{"type":"ready"}'
        member.send_text('{"type":"ping"}')
        assert member.receive_text() == '{"type":"pong"}'
        # Something is said to them.
        live_hub.to_user(demo_accounts.MEMBER, frame("reply", "post-1"))
        assert member.receive_text() == '{"type":"reply","id":"post-1"}'
        # And to somebody else, which is none of their business.
        live_hub.to_user(demo_accounts.SECOND_MEMBER, frame("reply", "post-2"))
        live_hub.to_user(demo_accounts.MEMBER, frame("reply", "post-3"))
        assert "post-3" in member.receive_text()
        # Staff frames are not for members.
        live_hub.to_staff(frame("report", "report-1"))
        live_hub.to_user(demo_accounts.MEMBER, frame("reply", "post-4"))
        assert "post-4" in member.receive_text()
        # The same ticket again opens nothing.
        with server.websocket_connect("/ws/live?ticket=" + ticket) as again:
            closed_with(again, 4401)
        # Suspending the account closes what it has open.
        live_hub.drop(demo_accounts.MEMBER)
        closed_with(member, 4403)


def test_changing_an_accounts_roles_closes_the_channel_it_has_open(server, client):
    # The channel keeps the roles it was opened with, so one opened as an
    # admin would go on hearing the staff frames after the role was taken
    # away.
    username = api.member("live-roles")
    with server.websocket_connect("/ws/live?ticket=" + ticket_for(username)) as channel:
        assert channel.receive_text() == '{"type":"ready"}'
        api.ok(api.post(client, "/api/admin/users/" + username + "/roles", demo_accounts.ADMIN,
                        {"moderator": True, "admin": False}))
        with pytest.raises(WebSocketDisconnect):
            channel.receive_text()


def test_no_ticket_no_channel(server):
    for path in ("/ws/live", "/ws/live?ticket=", "/ws/live?ticket=0123456789abcdef"):
        with server.websocket_connect(path) as stranger:
            closed_with(stranger, 4401)


def test_an_admin_hears_the_staff_frames_and_everyone_hears_the_broadcasts(server):
    with server.websocket_connect("/ws/live?ticket=" + ticket_for(demo_accounts.ADMIN)) as admin, \
            server.websocket_connect("/ws/live?ticket=" + ticket_for(demo_accounts.MEMBER)) as member:
        assert admin.receive_text() == '{"type":"ready"}'
        assert member.receive_text() == '{"type":"ready"}'
        live_hub.to_staff(frame("report", "report-9"))
        assert admin.receive_text() == '{"type":"report","id":"report-9"}'
        live_hub.to_everyone(frame("settings", "all"))
        assert "settings" in admin.receive_text()
        # The member heard nothing of the report: the first frame it reads
        # is the broadcast.
        assert "settings" in member.receive_text()
