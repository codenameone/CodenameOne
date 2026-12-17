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
"""``AdminTest``, ported."""
import api
from ledge import clock, db, levels
from ledge.admin import flags
from ledge.push import broadcasts

ADMIN = "admin@ledge.example"


def _top(client, level, period, asker):
    board = api.ok(api.get(client, "/api/leaderboard", asker, level=level, period=period))
    return board[0]["username"] if board else None


def _audited(client, username, action):
    return any(row["username"] == username and row["action"] == action and row["admin"] == ADMIN
               for row in api.ok(api.get(client, "/api/admin/audit", ADMIN)))


def _act(client, who, action, reason):
    return api.ok(api.post(client, "/api/admin/players/%s/action" % who, ADMIN,
                           {"action": action, "reason": reason, "days": 0}))


def test_every_route_needs_the_admin_role(client):
    who = api.player("nosy")
    assert api.get(client, "/api/admin/stats", who).status_code == 403
    assert api.get(client, "/api/admin/audit", who).status_code == 403
    assert api.post(client, "/api/admin/players/%s/action" % who, who,
                    {"action": "BAN", "reason": "me", "days": 0}).status_code == 403
    assert api.post(client, "/api/admin/daily", who, {"seed": 1}).status_code == 403
    stats = api.ok(api.get(client, "/api/admin/stats", ADMIN))
    assert stats["players"] >= 19
    assert stats["flagsOpen"] >= 1
    assert len(api.ok(api.get(client, "/api/admin/players", ADMIN, q="ledge"))) > 0


def test_a_ban_takes_a_player_off_the_boards_and_is_audited(client):
    who = api.player("banned")
    api.play(client, who, 0)
    api.stored(who, "1-3", 12345678, 3000, clock.wall())
    assert _top(client, "1-3", "TODAY", who) == who
    assert _act(client, who, "BAN", "test ban")["suspended"] is True
    assert _top(client, "1-3", "TODAY", "player@ledge.example") != who
    assert _audited(client, who, "BAN")
    _act(client, who, "UNBAN", "appeal")
    assert _top(client, "1-3", "TODAY", "player@ledge.example") == who
    assert _act(client, who, "RESET_SCORES", "start over")["progress"] == "0000000000000"
    assert _top(client, "1-3", "TODAY", "player@ledge.example") != who
    assert _audited(client, who, "RESET_SCORES")


def test_removing_a_flagged_run_strikes_it_and_recomputes_the_best(client):
    who = api.player("suspect")
    assert api.play(client, who, 0)["accepted"] is True
    api.play(client, who, 1)
    s = db.session()
    try:
        flags.report(s, who, "test report")
        s.commit()
    finally:
        s.close()
    assert api.ok(api.get(client, "/api/me", who))["flagged"] is True
    flag = next(f["id"] for f in api.ok(api.get(client, "/api/admin/flags", ADMIN, open="true"))
                if f["username"] == who)
    closed = api.ok(api.post(client, "/api/admin/flags/%s/resolve" % flag, ADMIN, {"verdict": "REMOVE"}))
    assert closed["open"] is False
    me = api.ok(api.get(client, "/api/me", who))
    assert me["progress"][0] > "0"
    assert me["progress"][1] == "0"
    assert me["flagged"] is False
    for row in api.ok(api.get(client, "/api/leaderboard", who, level="1-2", period="ALL")):
        assert row["username"] != who
    assert api.post(client, "/api/admin/flags/%s/resolve" % flag, ADMIN, {"verdict": "KEEP"}).status_code == 409
    assert _audited(client, who, "FLAG REMOVE")


def test_a_broadcast_is_audited_and_counts_its_audience(client):
    who = api.player("listener")
    api.ok(api.post(client, "/api/account/push", who,
                    {"provider": "fcm", "token": "device-token-for-listener-0001", "platform": "ios"}))
    sent = api.ok(api.post(client, "/api/admin/broadcast", ADMIN,
                           {"title": "New scarf", "body": "Gold is in the shop", "days": 0}))
    assert sent["targets"] >= 1
    assert _audited(client, "", "BROADCAST")
    # Handed to the push sender the Java server sends with (the recording
    # one on the test profile), as Broadcasts builds it.
    mine = list(broadcasts.sender().sentTo("device-token-for-listener-0001"))
    assert len(mine) == 1 and str(mine[0].provider()) == "fcm"
    message = mine[0].message()
    assert str(message.get("title")) == "New scarf" and str(message.get("body")) == "Gold is in the shop"
    assert str(message.get("collapseKey")) == "broadcast" and int(message.get("ttl")) == 86400
    assert str(message.get("data").get("broadcast")) == sent["id"]
    assert str(message.get("data").get("screen")) == "daily"


def test_deaths_land_on_the_map(client):
    who = api.player("faller")
    ticket = api.ticket(client, who, "1-1")
    log = levels.encode([levels.RIGHT | (levels.JUMP if t % 40 < 12 else 0) for t in range(3600)])
    r = levels.replay(0, ticket["seed"], log)
    assert r.deaths > 0 and not r.complete, "the blind run dies"
    before = api.ok(api.get(client, "/api/admin/heatmap/1-1", ADMIN))
    assert api.submit(client, who, ticket["token"], log, r.ticks, r.hash)["accepted"] is False
    after = api.ok(api.get(client, "/api/admin/heatmap/1-1", ADMIN))
    assert after["deaths"] == before["deaths"] + r.deaths
    assert api.get(client, "/api/admin/heatmap/1-1", who).status_code == 403
    assert api.get(client, "/api/admin/heatmap/9-9", ADMIN).status_code == 404
