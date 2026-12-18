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
"""``GameSocketTest``: the game over a real socket: a ticket opens it, a party
seats two friends, inputs come back stamped for both, and leaving ends the
race. FastAPI's test client stands in for a socket client; the race advances
on the rooms' own ticker thread, as it does in the served application."""
import json

import pytest
from fastapi.testclient import TestClient
from starlette.websockets import WebSocketDisconnect

import api
from api import ok, post

from dash import rules
from dash.game import game_tickets, protocol, rooms
from dash.server import create_server


@pytest.fixture
def server():
    rooms.start_ticker()
    return TestClient(create_server())


def _ticket(who):
    return api.service(lambda s: game_tickets.issue(s, who))["ticket"]


def _next(ws):
    return json.loads(ws.receive_text())


def _until(ws, type):
    """Reads messages until one of ``type``, skipping the tick stream."""
    for _ in range(2000):
        m = _next(ws)
        if m["type"] == type:
            return m
    raise AssertionError("no " + type + " message")


def _first_input(ws):
    """The first input a ``ticks`` message carries. The race ending first is
    a failure here, not something to wait past: nothing follows the end."""
    for _ in range(4000):
        m = _next(ws)
        assert m["type"] != protocol.END, "the race ended before an input arrived"
        if m["type"] != protocol.TICKS:
            continue
        if m["i"]:
            return m["i"]
    raise AssertionError("no input arrived")


def test_two_friends_meet_in_a_party_and_see_the_same_inputs(server):
    host = api.player("sockethost")
    guest = api.player("socketguest")
    with server.websocket_connect("/ws/game?ticket=" + _ticket(host)) as a:
        with server.websocket_connect("/ws/game?ticket=" + _ticket(guest)) as b:
            assert _next(a)["type"] == "ready"
            assert _next(b)["type"] == "ready"
            a.send_text(json.dumps({"type": "host", "level": rules.CAUSEWAY}))
            code = _until(a, "party")["code"]
            b.send_text(json.dumps({"type": "join", "code": code}))
            party = _until(b, "party")
            assert len(party["names"]) == 2
            # Voice signaling reaches the other member, and only them.
            b.send_text(json.dumps({"type": "voice", "to": host, "data": "offer"}))
            voice = _until(a, "voice")
            assert voice["from"] == guest
            assert voice["data"] == "offer"

            a.send_text('{"type":"go"}')
            start_a = _until(a, "start")
            start_b = _until(b, "start")
            assert start_a["race"] == start_b["race"]
            assert start_a["seed"] == start_b["seed"]
            assert start_a["you"] == 0
            assert start_b["you"] == 1

            # The host's jump reaches the guest, stamped for a tick to come.
            # Sent during the countdown, which the server stamps for tick
            # INPUT_DELAY like any other: two runners who never jump are
            # both out about 6.4 s into Neon Causeway, the race then ends,
            # and a jump sent after it is dropped. Sending now adds the
            # countdown to that margin, and the online race test holds the
            # stamping of a jump made mid-race, on a clock of its own.
            a.send_text('{"type":"input","b":4}')
            stamped = _first_input(b)
            assert stamped.endswith(",0,4"), stamped
            assert stamped == _first_input(a)

            b.send_text('{"type":"leave"}')
            a.send_text('{"type":"leave"}')
            end = _until(a, "end")
            assert end["race"] == start_a["race"]


def test_no_ticket_no_game(server):
    for path in ("/ws/game", "/ws/game?ticket=", "/ws/game?ticket=0123456789abcdef"):
        with server.websocket_connect(path) as stranger:
            with pytest.raises(WebSocketDisconnect) as closed:
                stranger.receive_text()
            assert closed.value.code == 4401, path
