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

"""``LiveSocketTest``: the live channel through the served application
(``parley.server``), FastAPI's test client standing in for the Java test's
hand-rolled WebSocket client."""
import pytest
from fastapi.testclient import TestClient
from starlette.websockets import WebSocketDisconnect

import api
from api import copy, delete, ok
from parley import db
from parley.chat import conversations
from parley.live import live_tickets
from parley.server import create_server


@pytest.fixture
def server():
    yield TestClient(create_server())


def _ticket(username):
    s = db.session()
    try:
        out = live_tickets.issue(s, username)["ticket"]
        s.commit()
        return out
    finally:
        s.close()


def _closed_with(ws, code):
    with pytest.raises(WebSocketDisconnect) as closed:
        ws.receive_text()
    assert closed.value.code == code


def test_a_message_arrives_on_the_recipients_channel(client, server):
    alice = api.user("live-a")
    bob = api.user("live-b")
    alices = api.device(client, alice)
    bobs = api.device(client, bob)
    chat = api.conversation(client, alice, conversations.DIRECT, "", bob)
    with server.websocket_connect("/ws/live?ticket=" + _ticket(bob) + "&device=" + bobs) as channel:
        assert channel.receive_text() == '{"type":"ready"}'
        channel.send_text('{"type":"ping"}')
        assert channel.receive_text() == '{"type":"pong"}'
        api.send_message(client, alice, alices, chat, "live-1", [copy(bob, bobs)])
        frame = channel.receive_text()
        assert frame.startswith('{"type":"envelope"'), frame
        assert frame.find(api.sealed(bobs)) > 0, frame


def test_a_ticket_is_good_once_and_only_for_the_accounts_own_device(client, server):
    alice = api.user("live-own-a")
    bob = api.user("live-own-b")
    bobs = api.device(client, bob)
    alices = api.device(client, alice)
    ticket = _ticket(alice)
    with server.websocket_connect("/ws/live?ticket=" + ticket + "&device=" + bobs) as other:
        _closed_with(other, 4401)
    with server.websocket_connect("/ws/live?ticket=" + ticket + "&device=" + alices) as again:
        with pytest.raises(WebSocketDisconnect):
            again.receive_text()


def test_unlinking_a_device_closes_its_channel(client, server):
    alice = api.user("live-unlink")
    alices = api.device(client, alice)
    with server.websocket_connect("/ws/live?ticket=" + _ticket(alice) + "&device=" + alices) as channel:
        assert channel.receive_text() == '{"type":"ready"}'
        ok(delete(client, "/api/devices/" + alices, alice))
        with pytest.raises(WebSocketDisconnect):
            channel.receive_text()
