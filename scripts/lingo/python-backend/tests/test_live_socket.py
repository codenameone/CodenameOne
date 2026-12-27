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
(``lingo.server``), FastAPI's test client standing in for the Java test's
hand-rolled WebSocket client."""
import json
import threading

import pytest
from fastapi.testclient import TestClient
from starlette.websockets import WebSocketDisconnect

from api import LEARNER, learner

from lingo import db
from lingo.community import community
from lingo.live import live_endpoint, live_hub, live_tickets
from lingo.server import create_server
from lingo.studio import studio


@pytest.fixture
def server():
    yield TestClient(create_server())


def _in_session(fn, *args):
    s = db.session()
    try:
        out = fn(s, *args)
        s.commit()
        return out
    finally:
        s.close()


def _ticket(username):
    return _in_session(live_tickets.issue, username)["ticket"]


def _closed_with(ws, code):
    with pytest.raises(WebSocketDisconnect) as closed:
        ws.receive_text()
    assert closed.value.code == code


def test_a_ticket_opens_the_channel_once_and_pushes_arrive(server):
    ticket = _ticket(LEARNER)
    with server.websocket_connect("/ws/live?ticket=" + ticket) as tech:
        assert tech.receive_text() == '{"type":"ready"}'
        tech.send_text('{"type":"ping"}')
        assert tech.receive_text() == '{"type":"pong"}'
        # A live tutorial they hold a seat in opens; one they do not is none
        # of their business.
        live_hub.session_changed("s-2", "live", ["other@test.example"])
        live_hub.session_changed("s-1", "live", [LEARNER])
        assert tech.receive_text() == '{"type":"session","id":"s-1","state":"live"}'
        # The same ticket again opens nothing.
        with server.websocket_connect("/ws/live?ticket=" + ticket) as again:
            _closed_with(again, 4401)
        # Suspending the account closes what it has open.
        live_hub.drop(LEARNER)
        _closed_with(tech, 4403)


def test_no_ticket_no_channel(server):
    for path in ("/ws/live", "/ws/live?ticket=", "/ws/live?ticket=0123456789abcdef"):
        with server.websocket_connect(path) as stranger:
            _closed_with(stranger, 4401)


def test_signaling_is_relayed_only_between_people_in_a_live_session(server):
    # People of its own: the demo creator's sessions are what other tests
    # count.
    host_name = learner("host")
    learner_name = learner("seated")
    outsider_name = learner("outsider")
    session = _in_session(studio.schedule, host_name, {"title": "Signal check", "language": "es-ES", "level": "A1",
                                                       "startsAt": 0, "minutes": 30, "priceCents": 0, "seats": 4})
    _in_session(community.join, learner_name, session["id"])
    with server.websocket_connect("/ws/live?ticket=" + _ticket(host_name)) as host, \
            server.websocket_connect("/ws/live?ticket=" + _ticket(learner_name)) as seated, \
            server.websocket_connect("/ws/live?ticket=" + _ticket(outsider_name)) as outsider:
        host.receive_text()
        seated.receive_text()
        outsider.receive_text()
        hello = json.dumps({"type": "signal", "room": session["id"], "kind": "hello", "data": "x"})
        # Not live yet: nothing is relayed, so the next frame the learner
        # reads is the session opening.
        host.send_text(hello)
        _in_session(studio.start, host_name, session["id"])
        assert seated.receive_text().startswith('{"type":"session"')
        assert host.receive_text().startswith('{"type":"session"')
        # Somebody without a seat cannot speak in the room.
        outsider.send_text(hello)
        host.send_text(hello)
        relayed = seated.receive_text()
        assert '"from":"' + host_name + '"' in relayed, relayed
        assert '"host":true' in relayed and '"kind":"hello"' in relayed, relayed
        # And the learner answers the host alone.
        seated.send_text(hello.replace("hello", "answer"))
        answer = host.receive_text()
        assert '"kind":"answer"' in answer and '"host":false' in answer, answer


def test_a_frame_handled_while_a_session_opens_does_not_undo_it(monkeypatch):
    # A frame has a database session of its own, on the socket's thread. On
    # one shared connection its rollback also took back the "live" that this
    # thread had yet to commit, and nothing was relayed from then on.
    host_name = learner("host")
    session = _in_session(studio.schedule, host_name, {"title": "Early frame", "language": "es-ES", "level": "A1",
                                                       "startsAt": 0, "minutes": 30, "priceCents": 0, "seats": 4})
    hello = json.dumps({"type": "signal", "room": session["id"], "kind": "hello", "data": "x"})
    failed = []

    def handle():
        try:
            live_endpoint.signal(host_name, hello)
        except Exception as e:
            failed.append(e)

    frame = threading.Thread(target=handle)
    changed = live_hub.session_changed
    engine = db.engine()
    raw_connection = engine.raw_connection
    asked = threading.Event()

    def connecting():
        if threading.current_thread() is frame:
            asked.set()
        return raw_connection()

    def between_flush_and_commit(*args):
        changed(*args)
        frame.start()
        # It is at the database now, and has a few reads of an in-memory one
        # to do: it finishes, or is waiting for this thread's connection.
        assert asked.wait(10)
        frame.join(1)

    monkeypatch.setattr(engine, "raw_connection", connecting)
    monkeypatch.setattr(live_hub, "session_changed", between_flush_and_commit)
    _in_session(studio.start, host_name, session["id"])
    frame.join(10)
    assert not frame.is_alive()
    assert failed == []
    assert _in_session(lambda s: community.session(s, session["id"]).state) == "live"
