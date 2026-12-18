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
"""The admin channel through the served application (``dash.server``): the
game socket's ticket, ``ready`` and ``ping``, and the flag an admin gets the
moment it is raised. FastAPI's test client stands in for a socket client.

Also the console's other routes -- the 403 on each, the report route and the
purchases a player's detail lists -- which the Java tests reach through
``AdminEndpoint`` and ``GameEndpoint``."""
import json

import pytest
from fastapi.testclient import TestClient
from starlette.websockets import WebSocketDisconnect

import api
from api import get, ok, post, status_of

from dash import clock, db
from dash.account import demo_accounts
from dash.admin import flags
from dash.domain import RaceRecord, StorePurchase
from dash.server import create_server

ADMIN = demo_accounts.ADMIN


@pytest.fixture
def server():
    return TestClient(create_server())


def _ticket(client, who):
    t = ok(post(client, "/api/game/ticket", who))
    assert list(t) == ["ticket", "expiresInSeconds"] and t["expiresInSeconds"] == 30
    return t["ticket"]


def test_no_ticket_no_socket(server):
    with server.websocket_connect("/ws/game?ticket=0123456789abcdef") as stranger:
        with pytest.raises(WebSocketDisconnect) as closed:
            stranger.receive_text()
        assert closed.value.code == 4401


def test_a_ticket_is_good_once_and_the_socket_answers_a_ping(client, server):
    who = api.player("ticketholder")
    t = _ticket(client, who)
    with server.websocket_connect("/ws/game?ticket=" + t) as ws:
        assert ws.receive_text() == '{"type":"ready"}'
        ws.send_text('{"type":"ping"}')
        assert ws.receive_text() == '{"type":"pong"}'
        ws.send_text("not json")
        assert ws.receive_text() == '{"type":"error","message":"Not a message"}'
    with server.websocket_connect("/ws/game?ticket=" + t) as again:
        with pytest.raises(WebSocketDisconnect) as closed:
            again.receive_text()
        assert closed.value.code == 4401


def test_a_binary_frame_closes_the_socket(client, server):
    with server.websocket_connect("/ws/game?ticket=" + _ticket(client, api.player("binary"))) as ws:
        assert ws.receive_text() == '{"type":"ready"}'
        ws.send_bytes(b"\x00")
        with pytest.raises(WebSocketDisconnect) as closed:
            ws.receive_text()
        assert closed.value.code == 1003


def test_a_flag_reaches_the_connected_admin_and_nobody_else(client, server):
    who = api.player("flagged-one")
    other = api.player("bystander")
    reason = 'Said "hi" é'
    with server.websocket_connect("/ws/game?ticket=" + _ticket(client, ADMIN)) as admin:
        with server.websocket_connect("/ws/game?ticket=" + _ticket(client, other)) as player:
            assert admin.receive_text() == '{"type":"ready"}'
            assert player.receive_text() == '{"type":"ready"}'
            api.service(lambda s: flags.auto(s, who, reason, None))
            m = json.loads(admin.receive_text())
            assert list(m) == ["type", "username", "reason"]
            assert m == {"type": "flag", "username": who, "reason": reason}
            # The player's socket saw nothing: the next frame is its own pong.
            player.send_text('{"type":"ping"}')
            assert player.receive_text() == '{"type":"pong"}'


def test_every_console_route_is_for_admins_only(client):
    who = api.player("nosy")
    for path in ("/api/admin/stats", "/api/admin/players", "/api/admin/players/" + who, "/api/admin/flags",
                 "/api/admin/races", "/api/admin/audit", "/api/admin/forge/packs", "/api/admin/forge/assets",
                 "/api/admin/promote", "/api/admin/reports?days=7", "/api/admin/pipelines"):
        assert status_of(get(client, path, who)) == 403, path
        assert status_of(get(client, path)) == 401, path
    for path in ("/api/admin/forge/packs/action", "/api/admin/forge/assets/action", "/api/admin/promote/audience",
                 "/api/admin/promote/broadcast", "/api/admin/promote/spotlight", "/api/admin/query",
                 "/api/admin/pipelines", "/api/admin/pipelines/x/run", "/api/admin/pipelines/x/delete"):
        assert status_of(post(client, path, who, {})) == 403, path


def test_the_console_reads_what_the_services_hold(client):
    assert ok(get(client, "/api/admin/races", ADMIN)) == []
    assert len(ok(get(client, "/api/admin/pipelines", ADMIN))) == 2
    assert ok(get(client, "/api/admin/reports?days=14", ADMIN))["funnel"][0]["count"] >= 4
    assert ok(post(client, "/api/admin/query", ADMIN, {"conditions": []}))["count"] >= 4
    assert status_of(post(client, "/api/admin/forge/packs/action", ADMIN)) == 400
    assert status_of(get(client, "/api/admin/players/nobody", ADMIN)) == 404
    assert status_of(post(client, "/api/admin/flags/nope/resolve", ADMIN)) == 404


def test_a_player_reports_a_runner_once_and_the_console_lists_what_they_bought(client):
    ann = api.player("reporter")
    bob = api.player("reported")
    s = db.session()
    try:
        s.add(RaceRecord(id="race-report", level="endless", players=ann + "," + bob, names="A,B", places="0,1",
                         scores="1,2", trophies="0,0", runners=2, humans=2, ticks=10, ended_at=clock.wall(),
                         rules_version="1", replay=""))
        s.add(StorePurchase(id="apple|tx-1", username=bob, store="apple", sku="gems.100", gems=100,
                            created_at=1700000000000))
        s.add(StorePurchase(id="apple|tx-2", username=bob, store="apple", sku="gems.500", gems=500,
                            created_at=1700000000123))
        s.commit()
    finally:
        s.close()
    assert status_of(post(client, "/api/reports", ann)) == 400
    assert status_of(post(client, "/api/reports", ann, {"raceId": "race-report", "player": ann,
                                                       "reason": "me"})) == 400
    assert status_of(post(client, "/api/reports", bob, {"raceId": "nope", "player": ann, "reason": "x"})) == 404
    mine = {"raceId": "race-report", "player": "1", "reason": "Teleporting"}
    flag = ok(post(client, "/api/reports", ann, mine))
    assert flag["username"] == bob and flag["kind"] == flags.REPORT and flag["reporter"] == ann
    assert flag["open"] is True
    assert status_of(post(client, "/api/reports", ann, mine)) == 409
    detail = ok(get(client, "/api/admin/players/" + bob, ADMIN))
    assert detail["player"]["flagged"] is True
    assert detail["purchases"] == ["apple gems.500 2023-11-14T22:13:20.123Z",
                                   "apple gems.100 2023-11-14T22:13:20Z"]
