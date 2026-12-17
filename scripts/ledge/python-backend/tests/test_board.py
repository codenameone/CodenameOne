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
"""``BoardTest``, ported."""
import api
from ledge import clock, levels
from ledge.run import daily_seeds


def _count(board, username):
    return sum(1 for row in board if row["username"] == username)


def test_a_board_keeps_each_players_best_of_the_level_within_its_period(client):
    now = api.player("nowplayer")
    old = api.player("oldtimer")
    t = clock.wall()
    api.stored(now, "5-1", 8000000, 3000, t)
    api.stored(now, "5-1", 7000000, 3100, t)
    api.stored(old, "5-1", 8100000, 2900, t - 20 * clock.DAY)
    # Another level's run is on another board.
    api.stored(old, "4-2", 9900000, 2900, t)
    every = api.ok(api.get(client, "/api/leaderboard", now, level="5-1", period="ALL"))
    assert len(every) <= 50
    first, second = every[0], every[1]
    assert first["username"] == old
    assert first["ticks"] == 2900
    assert first["scarf"] == "scarf-ember"
    assert second["username"] == now
    assert second["score"] == 8000000
    assert second["me"] is True
    assert second["rank"] == 2
    assert _count(every, now) == 1
    for period in ("WEEK", "TODAY"):
        windowed = api.ok(api.get(client, "/api/leaderboard", now, level="5-1", period=period))
        assert windowed[0]["username"] == now
        assert _count(windowed, old) == 0
    assert api.ok(api.get(client, "/api/leaderboard", now, level="4-2", period="TODAY"))[0]["username"] == old
    assert api.get(client, "/api/leaderboard", now, level="9-9", period="ALL").status_code == 400


def test_the_friends_board_is_the_asker_and_their_friends(client):
    me = api.player("befriender")
    pal = api.player("palfriend")
    api.play(client, me, 0)
    t = clock.wall()
    api.stored(me, "3-3", 5000, 4000, t)
    api.stored(pal, "3-3", 6000, 4000, t)
    friends = api.ok(api.post(client, "/api/friends", me, {"name": "palfriend"}))
    assert len(friends) == 1
    assert friends[0]["stars"] == 0
    assert api.post(client, "/api/friends", me, {"name": me}).status_code == 400
    assert api.post(client, "/api/friends", me, {"name": "nobody at all"}).status_code == 404
    board = api.ok(api.get(client, "/api/leaderboard", me, level="3-3", period="FRIENDS"))
    assert len(board) == 2
    assert board[0]["username"] == pal
    assert board[1]["me"] is True
    # A friend may race my ghost.
    api.ok(api.post(client, "/api/friends", pal, {"name": me}))
    assert api.ok(api.get(client, "/api/ghost", pal, level="1-1", username=me))["username"] == me
    api.ok(api.post(client, "/api/friends/remove", me, {"name": pal}))
    assert len(api.ok(api.get(client, "/api/leaderboard", me, level="3-3", period="FRIENDS"))) == 1


def test_the_daily_is_stable_within_a_day_and_an_admin_can_pick_its_seed(client):
    assert clock.date(0) == "1970-01-01"
    assert clock.date(1795132800000 + 3600000) == "2026-11-20"
    assert daily_seeds.hashed("2026-11-20") == daily_seeds.hashed("2026-11-20")
    assert daily_seeds.hashed("2026-11-20") != daily_seeds.hashed("2026-11-21")
    who = api.player("dailyplayer")
    daily = api.ok(api.get(client, "/api/daily", who))
    seed = daily["seed"]
    level = daily["level"]
    assert level == levels.IDS[levels.daily_level(clock.day_of(clock.now()) // clock.DAY)]
    ticket = api.ticket(client, who, "daily")
    assert ticket["seed"] == seed
    assert ticket["level"] == level
    assert ticket["daily"] is True
    picked = api.ok(api.post(client, "/api/admin/daily", "admin@ledge.example", {"seed": 1}))
    assert picked["seed"] == 1
    token = api.ticket(client, who, "daily")["token"]
    index = levels.index_of(level)
    r = api.demo(index)
    result = api.submit(client, who, token, levels.demo(index), r.ticks, r.hash)
    assert result["accepted"] is True, result["message"]
    assert result["coinsEarned"] == min(100, r.coins) + 5
    after = api.ok(api.get(client, "/api/daily", who))
    assert after["myBest"] == levels.points(index, r)
    assert after["players"] >= 1
    assert api.ok(api.get(client, "/api/me", who))["bestDaily"] == levels.points(index, r)
