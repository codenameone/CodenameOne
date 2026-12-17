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
"""``TableSocketTest``, ported: the table socket through the served
application (``tells.server``), FastAPI's test client standing in for the
Java test's hand-rolled WebSocket client."""
import json

import pytest
from fastapi.testclient import TestClient
from starlette.websockets import WebSocketDisconnect

import api
from tells import clock, db
from tells.server import create_server
from tells.table import royale_director as director
from tells.table import table_tickets
from tells.table.timing import Timing


@pytest.fixture
def server():
    yield TestClient(create_server())
    director.set_timing(Timing())


def _ticket(username):
    s = db.session()
    try:
        t = table_tickets.issue(s, username)
        s.commit()
        return t["ticket"]
    finally:
        s.close()


def _until(ws, kind):
    """Reads frames until one of this type arrives, skipping the rest."""
    for _ in range(200):
        m = json.loads(ws.receive_text())
        if m["type"] == kind:
            return m
    raise AssertionError("no %s frame" % kind)


def _connect(server, username):
    ws = server.websocket_connect("/ws/table?ticket=" + _ticket(username))
    ws.__enter__()
    ready = _until(ws, "ready")
    assert list(ready) == ["type", "name"]
    return ws


def test_no_ticket_no_table(server):
    with server.websocket_connect("/ws/table?ticket=0123456789abcdef") as stranger:
        with pytest.raises(WebSocketDisconnect) as closed:
            stranger.receive_text()
        assert closed.value.code == 4401


def test_a_ticket_is_issued_over_http_and_good_once(client, server):
    who = api.player("ticketholder")
    t = api.ok(api.post(client, "/api/play/ticket", who))
    assert list(t) == ["ticket", "expiresInSeconds"] and t["expiresInSeconds"] == 30
    with server.websocket_connect("/ws/table?ticket=" + t["ticket"]) as ws:
        assert _until(ws, "ready")["name"] == "ticketholder"
        ws.send_text('{"type":"ping"}')
        assert ws.receive_text() == '{"type":"pong"}'
    with server.websocket_connect("/ws/table?ticket=" + t["ticket"]) as again:
        with pytest.raises(WebSocketDisconnect):
            again.receive_text()


def test_two_players_see_their_own_cards_only_and_can_talk(server):
    # A field of two with no lobby wait: the royale starts as soon as both
    # have queued, with no bots, and the clock only moves on tick.
    t = Timing.instant()
    t.field = 2
    t.lobby_millis = 60000
    director.set_timing(t)
    ann = api.player("ann")
    bob = api.player("bob")
    a = _connect(server, ann)
    b = _connect(server, bob)
    try:
        a.send_text('{"type":"queue"}')
        assert list(_until(a, "lobby")) == ["type", "players", "field", "startsIn"]
        b.send_text('{"type":"queue"}')
        start = _until(a, "start")
        assert start["kind"] == "ROYALE"
        assert list(start) == ["type", "game", "kind", "field", "table"]
        _until(b, "start")
        director.tick(clock.now() + 10)
        sa = _until(a, "state")
        sb = _until(b, "state")
        assert list(sa)[:18] == ["type", "game", "kind", "table", "hand", "you", "left", "field", "smallBlind",
                                 "bigBlind", "ante", "button", "street", "toAct", "clock", "pot", "board", "seats"]
        seat_a = sa["you"]
        seat_b = sb["you"]
        assert len(sa["seats"][seat_a]["cards"]) == 2
        assert len(sa["seats"][seat_b]["cards"]) == 0
        assert list(sa["seats"][seat_a]) == ["name", "bot", "chips", "bet", "folded", "allIn", "dealt", "away",
                                             "cards"]
        # Whoever is to act calls or checks; the other gets the news.
        to_act = sa["toAct"]
        actor, other = (a, b) if to_act == seat_a else (b, a)
        mine = sa if to_act == seat_a else sb
        assert list(mine["legal"]) == ["toCall", "canRaise", "minRaise", "maxRaise"]
        action = "CALL" if mine["legal"]["toCall"] > 0 else "CHECK"
        actor.send_text('{"type":"act","action":"%s"}' % action)
        after = _until(other, "state")
        assert len(after["events"]) > 0
        assert list(after["events"][0])[:3] == ["kind", "seat", "amount"]
        a.send_text('{"type":"chat","text":"nice hat"}')
        chat = _until(b, "chat")
        assert chat["text"] == "nice hat"
        assert chat["seat"] == seat_a
        assert "from" not in chat
        a.send_text('{"type":"signal","seat":%d,"kind":"offer","data":"v=0"}' % seat_b)
        signal = _until(b, "signal")
        assert signal["kind"] == "offer"
        # Peers are named by seat: no account name reaches another phone.
        assert signal["seat"] == seat_a
        assert "from" not in signal
        # A bot's seat, or one's own, reaches nobody.
        a.send_text('{"type":"signal","seat":%d,"kind":"offer","data":"x"}' % seat_a)
        a.send_text('{"type":"act","action":"SHOVE"}')
        assert _until(a, "error")["message"] in ("Unknown action", "It is not your turn")
    finally:
        a.__exit__(None, None, None)
        b.__exit__(None, None, None)


def test_a_private_table_starts_when_the_host_says_so(server):
    director.set_timing(Timing.instant())
    host = api.player("host")
    pal = api.player("pal")
    h = _connect(server, host)
    p = _connect(server, pal)
    try:
        h.send_text('{"type":"open"}')
        room = _until(h, "room")
        assert list(room) == ["type", "code", "players", "host"]
        code = room["code"]
        assert len(code) == 6
        p.send_text('{"type":"join","code":"NOSUCH"}')
        error = _until(p, "error")
        assert list(error) == ["type", "message"] and error["message"] == "No table with that code"
        p.send_text('{"type":"join","code":"%s"}' % code)
        assert len(_until(p, "room")["players"]) == 2
        p.send_text('{"type":"start"}')
        assert _until(p, "error")["message"] == "You are not hosting a table"
        h.send_text('{"type":"start"}')
        start = _until(p, "start")
        assert start["kind"] == "PRIVATE"
        # Two friends get two bots so it is a game.
        assert start["field"] == 4
    finally:
        h.__exit__(None, None, None)
        p.__exit__(None, None, None)


def test_an_invite_goes_to_a_friend_only(client):
    me = api.player("inviter")
    pal = api.player("invitee")
    assert api.post(client, "/api/play/invite", me, {"friend": pal, "code": "ABC"}).status_code == 400
    r = api.post(client, "/api/play/invite", me, {"friend": pal, "code": "ABCDEF"})
    assert r.status_code == 404 and r.get_data(as_text=True) == "Not one of your friends"
    api.ok(api.post(client, "/api/friends", me, {"name": "invitee"}))
    assert api.ok(api.post(client, "/api/play/invite", me, {"friend": pal, "code": "ABCDEF"})) == \
        {"friend": pal, "code": "ABCDEF"}
