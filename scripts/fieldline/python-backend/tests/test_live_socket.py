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
(``fieldline.server``), FastAPI's test client standing in for the Java test's
hand-rolled WebSocket client."""
import pytest
from fastapi.testclient import TestClient
from starlette.websockets import WebSocketDisconnect

from api import DISPATCHER, TECHNICIAN

from fieldline import db
from fieldline.live import live_hub, live_tickets
from fieldline.server import create_server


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


def test_a_ticket_opens_the_channel_once_and_pushes_arrive(server):
    ticket = _ticket(TECHNICIAN)
    with server.websocket_connect("/ws/live?ticket=" + ticket) as tech:
        assert tech.receive_text() == '{"type":"ready"}'
        tech.send_text('{"type":"ping"}')
        assert tech.receive_text() == '{"type":"pong"}'
        # Something happens to a job of theirs.
        live_hub.job_changed("j-1", "EN_ROUTE", TECHNICIAN)
        assert tech.receive_text() == '{"type":"job","id":"j-1","status":"EN_ROUTE"}'
        # And to somebody else's, which is none of their business.
        live_hub.job_changed("j-2", "ON_SITE", "other@test.example")
        live_hub.job_changed("j-3", "COMPLETED", TECHNICIAN)
        text = tech.receive_text()
        assert text.find("j-3") > 0, text
        # A new plan is everybody's news.
        live_hub.schedule_changed("run-1", "Re-planned")
        text = tech.receive_text()
        assert text.startswith('{"type":"schedule"'), text
        # The same ticket again opens nothing.
        with server.websocket_connect("/ws/live?ticket=" + ticket) as again:
            _closed_with(again, 4401)
        # Suspending the account closes what it has open.
        live_hub.drop(TECHNICIAN)
        _closed_with(tech, 4403)


def test_no_ticket_no_channel(server):
    for path in ("/ws/live", "/ws/live?ticket=", "/ws/live?ticket=0123456789abcdef"):
        with server.websocket_connect(path) as stranger:
            _closed_with(stranger, 4401)


def test_a_dispatcher_hears_every_job_and_the_crew_moving(server):
    with server.websocket_connect("/ws/live?ticket=" + _ticket(DISPATCHER)) as desk:
        assert desk.receive_text() == '{"type":"ready"}'
        live_hub.job_changed("j-9", "ON_SITE", "someone@test.example")
        text = desk.receive_text()
        assert text.find("j-9") > 0, text
        live_hub.technician_moved("t101", 45.52, -122.68)
        text = desk.receive_text()
        assert text.startswith('{"type":"tech","id":"t101"'), text
