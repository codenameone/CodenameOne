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
from tells import clock, db
from tells.run import boards, daily_seeds, runs


def _dto(mode, score, hands, wins, seconds, face):
    return {"token": None, "mode": mode, "score": score, "hands": hands, "wins": wins, "seconds": seconds,
            "faceScore": face}


def _accept(who, mode, dto, when):
    s = db.session()
    try:
        runs.accept(s, who, mode, dto, when)
        s.commit()
    finally:
        s.close()


def _rank(who, mode):
    s = db.session()
    try:
        return boards.rank(s, who, mode)
    finally:
        s.close()


def _count(board, username):
    return sum(1 for row in board if row["username"] == username)


def test_ties_go_to_the_earlier_run_and_rank_matches_the_board(client):
    """The board is ranked in SQL: equal bests go to the earlier run, a
    player's weaker runs never take a row, and rank() agrees with the board."""
    early = api.player("tieearly")
    late = api.player("tielate")
    low = api.player("tielow")
    t = clock.wall() - 3 * clock.DAY
    _accept(late, "SOLO", _dto("SOLO", 5900, 4060, 40, 3600, 20), t + 1000)
    _accept(early, "SOLO", _dto("SOLO", 5900, 4060, 40, 3600, 20), t)
    _accept(early, "SOLO", _dto("SOLO", 5900, 4060, 40, 3600, 20), t + 5000)
    _accept(low, "SOLO", _dto("SOLO", 1, 0, 0, 60, 1), t)
    board = api.ok(api.get(client, "/api/leaderboard", late, mode="SOLO", period="ALL"))
    assert list(board[0]) == ["rank", "username", "displayName", "score", "cardBack", "me"]
    assert board[0]["username"] == early
    assert board[1]["username"] == late
    assert _count(board, early) == 1
    assert _rank(early, "SOLO") == 1
    assert _rank(late, "SOLO") == 2
    low_rank = _rank(low, "SOLO")
    assert low_rank > 2
    for row in board:
        if row["username"] == low:
            assert row["rank"] == low_rank
    assert _rank(api.player("tienone"), "SOLO") == 0


def test_a_board_keeps_each_players_best_within_its_period(client):
    now = api.player("nowplayer")
    old = api.player("oldtimer")
    api.submit(client, now, "TRAINER", 5800, 3600)
    api.submit(client, now, "TRAINER", 5700, 3600)
    _accept(old, "TRAINER", _dto("TRAINER", 5850, 4060, 40, 3600, 20), clock.wall() - 20 * clock.DAY)
    board = api.ok(api.get(client, "/api/leaderboard", now, mode="TRAINER", period="ALL"))
    assert len(board) <= 50
    assert board[0]["username"] == old
    assert board[1]["username"] == now
    assert board[1]["me"] is True
    assert board[1]["rank"] == 2
    assert _count(board, now) == 1
    for period in ("WEEK", "TODAY"):
        windowed = api.ok(api.get(client, "/api/leaderboard", now, mode="TRAINER", period=period))
        assert windowed[0]["username"] == now
        assert _count(windowed, old) == 0
    assert api.get(client, "/api/leaderboard", now, mode="CHESS", period="ALL").status_code == 400


def test_the_friends_board_is_the_asker_and_their_friends(client):
    me = api.player("befriender")
    pal = api.player("palfriend")
    api.submit(client, me, "SOLO", 5000, 600)
    api.submit(client, pal, "SOLO", 6000, 600)
    friends = api.ok(api.post(client, "/api/friends", me, {"name": "palfriend"}))
    assert len(friends) == 1
    assert list(friends[0]) == ["username", "displayName", "bestSolo", "cardBack"]
    assert friends[0]["bestSolo"] == 6000
    assert api.post(client, "/api/friends", me, {"name": me}).status_code == 400
    assert api.post(client, "/api/friends", me, {"name": "nobody at all"}).status_code == 404
    board = api.ok(api.get(client, "/api/leaderboard", me, mode="SOLO", period="FRIENDS"))
    assert len(board) == 2
    assert board[0]["username"] == pal
    assert board[1]["me"] is True
    api.ok(api.post(client, "/api/friends/remove", me, {"name": pal}))
    assert len(api.ok(api.get(client, "/api/leaderboard", me, mode="SOLO", period="FRIENDS"))) == 1


def test_the_daily_seed_is_stable_within_a_day_and_an_admin_can_pick_it(client):
    assert clock.date(0) == "1970-01-01"
    assert clock.date(1795132800000 + 3600000) == "2026-11-20"
    assert daily_seeds.hashed("2026-11-20") == daily_seeds.hashed("2026-11-20")
    assert daily_seeds.hashed("2026-11-20") != daily_seeds.hashed("2026-11-21")
    who = api.player("dailyplayer")
    seed = api.ok(api.get(client, "/api/daily", who))["seed"]
    assert api.ok(api.get(client, "/api/daily", who))["seed"] == seed
    assert api.ok(api.post(client, "/api/runs/start", who, {"mode": "DAILY"}))["seed"] == seed
    picked = api.ok(api.post(client, "/api/admin/daily", "admin@tells.example", {"seed": 4242}))
    assert picked["seed"] == 4242
    assert api.ok(api.post(client, "/api/runs/start", who, {"mode": "DAILY"}))["seed"] == 4242
    api.submit(client, who, "DAILY", 5950, 3600)
    daily = api.ok(api.get(client, "/api/daily", who))
    assert list(daily) == ["date", "seed", "myBest", "topScore", "topName", "players"]
    assert daily["myBest"] == 5950
    assert daily["topScore"] == 5950
    assert daily["topName"] == "dailyplayer"
    assert daily["players"] > 1
