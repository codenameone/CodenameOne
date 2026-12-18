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
"""``BoardTest``, ported: the leaderboards' periods, the friends board and
the daily sheet."""
import api
from papercut import clock
from papercut.run import daily_seeds


def test_ties_go_to_the_earlier_run_and_rank_matches_the_board(client):
    early = api.player("tieearly")
    late = api.player("tielate")
    low = api.player("tielow")
    t = clock.wall() - 3 * clock.DAY
    api.accept(late, "CLASSIC", 8200000, 4060, 40, 3600, 20, t + 1000)
    api.accept(early, "CLASSIC", 8200000, 4060, 40, 3600, 20, t)
    api.accept(early, "CLASSIC", 8200000, 4060, 40, 3600, 20, t + 5000)
    api.accept(low, "CLASSIC", 1, 0, 0, 60, 1, t)
    every = api.ok(api.get(client, "/api/leaderboard", late, mode="CLASSIC", period="ALL"))
    assert list(every[0]) == ["rank", "username", "displayName", "score", "quill", "me"]
    assert every[0]["username"] == early
    assert every[1]["username"] == late
    assert api.count(every, early) == 1
    assert api.rank(early, "CLASSIC") == 1
    assert api.rank(late, "CLASSIC") == 2
    low_rank = api.rank(low, "CLASSIC")
    assert low_rank > 2
    for row in every:
        if row["username"] == low:
            assert row["rank"] == low_rank
    assert api.rank(api.player("tienone"), "CLASSIC") == 0


def test_a_board_keeps_each_players_best_within_its_period(client):
    now = api.player("nowplayer")
    old = api.player("oldtimer")
    api.submit(client, now, "FOLD", 8000000, 3600)
    api.submit(client, now, "FOLD", 7000000, 3600)
    api.accept(old, "FOLD", 8100000, 4060, 40, 3600, 20, clock.wall() - 20 * clock.DAY)
    every = api.ok(api.get(client, "/api/leaderboard", now, mode="FOLD", period="ALL"))
    assert len(every) <= 50
    first, second = every[0], every[1]
    assert first["username"] == old
    assert second["username"] == now
    assert second["me"] is True
    assert second["rank"] == 2
    assert api.count(every, now) == 1
    for period in ("WEEK", "TODAY"):
        windowed = api.ok(api.get(client, "/api/leaderboard", now, mode="FOLD", period=period))
        assert windowed[0]["username"] == now
        assert api.count(windowed, old) == 0
    assert api.get(client, "/api/leaderboard", now, mode="CHESS", period="ALL").status_code == 400


def test_the_friends_board_is_the_asker_and_their_friends(client):
    me = api.player("befriender")
    pal = api.player("palfriend")
    api.submit(client, me, "CLASSIC", 5000, 60)
    api.submit(client, pal, "CLASSIC", 6000, 60)
    friends = api.ok(api.post(client, "/api/friends", me, {"name": "palfriend"}))
    assert len(friends) == 1
    assert list(friends[0]) == ["username", "displayName", "bestClassic", "quill"]
    assert friends[0]["bestClassic"] == 6000
    assert api.post(client, "/api/friends", me, {"name": me}).status_code == 400
    assert api.post(client, "/api/friends", me, {"name": "nobody at all"}).status_code == 404
    board = api.ok(api.get(client, "/api/leaderboard", me, mode="CLASSIC", period="FRIENDS"))
    assert len(board) == 2
    assert board[0]["username"] == pal
    assert board[1]["me"] is True
    api.ok(api.post(client, "/api/friends/remove", me, {"name": pal}))
    assert len(api.ok(api.get(client, "/api/leaderboard", me, mode="CLASSIC", period="FRIENDS"))) == 1


def test_the_daily_seed_is_stable_within_a_day_and_an_admin_can_pick_it(client):
    assert clock.date(0) == "1970-01-01"
    assert clock.date(1795132800000 + 3600000) == "2026-11-20"
    assert daily_seeds.hashed("2026-11-20") == daily_seeds.hashed("2026-11-20")
    assert daily_seeds.hashed("2026-11-20") != daily_seeds.hashed("2026-11-21")
    who = api.player("dailyplayer")
    first = api.ok(api.get(client, "/api/daily", who))
    assert list(first) == ["date", "seed", "myBest", "topScore", "topName", "players"]
    seed = first["seed"]
    assert api.ok(api.get(client, "/api/daily", who))["seed"] == seed
    assert api.ok(api.post(client, "/api/runs/start", who, {"mode": "DAILY"}))["seed"] == seed
    picked = api.ok(api.post(client, "/api/admin/daily", "admin@papercut.example", {"seed": 4242}))
    assert picked["seed"] == 4242
    assert api.ok(api.post(client, "/api/runs/start", who, {"mode": "DAILY"}))["seed"] == 4242
    api.submit(client, who, "DAILY", 9000000, 3600)
    daily = api.ok(api.get(client, "/api/daily", who))
    assert daily["myBest"] == 9000000
    assert daily["topScore"] == 9000000
    assert daily["topName"] == "dailyplayer"
    assert daily["players"] > 1
