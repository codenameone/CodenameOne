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
"""``GameSocketTest``: the game over a real socket: a ticket opens it, a
challenge seats two players, plays come back stamped for both, and leaving
ends the match. FastAPI's test client stands in for a socket client; the
match advances on the rooms' own ticker thread, as it does in the served
application."""
import json

import pytest
from fastapi.testclient import TestClient
from starlette.websockets import WebSocketDisconnect

import api

from java.com.codenameone.examples.skirmish.rules import Cards, Deck, Match

from skirmish.game import challenges, game_tickets, rooms
from skirmish.server import create_server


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


def _first_command(ws):
    """The first play a ``ticks`` message carries."""
    for _ in range(2000):
        m = _until(ws, "ticks")
        c = m.get("c")
        if c:
            return c
    raise AssertionError("no play arrived")


def test_two_players_meet_through_a_challenge_and_see_the_same_plays(server):
    host = api.player("sockethost")
    guest = api.player("socketguest")
    code = api.service(lambda s: challenges.create(host))["code"]
    with server.websocket_connect("/ws/game?ticket=" + _ticket(host)) as a:
        with server.websocket_connect("/ws/game?ticket=" + _ticket(guest)) as b:
            assert _next(a)["type"] == "ready"
            assert _next(b)["type"] == "ready"
            a.send_text(json.dumps({"type": "challenge", "code": code}))
            assert _next(a)["type"] == "queued"
            b.send_text(json.dumps({"type": "challenge", "code": code}))
            start_a = _until(a, "start")
            start_b = _until(b, "start")
            assert start_a["match"] == start_b["match"]
            assert start_a["seed"] == start_b["seed"]
            assert start_a["you"] == 0
            assert start_b["you"] == 1

            # The host's play reaches the guest, stamped for a tick to come.
            # The client builds the same match from the start message, so it
            # knows its hand without asking.
            local = Match(int(start_a["seed"]), start_a["deck0"].split(","), start_a["deck1"].split(","))
            card = str(local.player(0).hand(0))
            for i in range(1, int(Deck.HAND)):
                other = str(local.player(0).hand(i))
                if Cards.get(other).cost < Cards.get(card).cost:
                    card = other
            a.send_text(json.dumps({"type": "play", "card": card, "x": 3500, "y": 24000}))
            stamped = _first_command(b)
            assert stamped.index(card) > 0, stamped
            assert stamped == _first_command(a)

            b.send_text('{"type":"leave"}')
            end = _until(a, "end")
            assert end["result"] == 0


def test_no_ticket_no_game(server):
    for path in ("/ws/game", "/ws/game?ticket=", "/ws/game?ticket=0123456789abcdef"):
        with server.websocket_connect(path) as stranger:
            with pytest.raises(WebSocketDisconnect) as closed:
                stranger.receive_text()
            assert closed.value.code == 4401, path
