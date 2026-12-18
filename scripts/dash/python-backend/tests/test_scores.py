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
"""``ScoresTest``: leaderboards and crews. A daily score counts only on the
day's seed, and a crew's board lists only its members."""
import time

import api
import runs
from api import get, ok, post

from java.com.codenameone.examples.dash.rules import Content


def _row(board, name):
    for r in board:
        if r["displayName"] == name:
            return r
    return None


def test_the_daily_board_takes_only_the_days_seed(client):
    who = api.player("daily-runner")
    daily = ok(get(client, "/api/daily", who))
    assert daily["level"] == str(Content.ENDLESS)
    seed = int(daily["seed"])
    # A clumsy bot, so the endless level ends soon.
    today = runs.bot(Content.endless(), Content.catalog(), seed, 10)
    other = runs.bot(Content.endless(), Content.catalog(), seed + 1, 10)
    ok(post(client, "/api/forge/results", who, {"replay": other}))
    # The development server's seeded field is on the board too, so the
    # test looks for its own runner rather than counting rows.
    assert _row(ok(get(client, "/api/scores?level=endless&board=day&limit=50", who)), "daily-runner") is None
    ok(post(client, "/api/forge/results", who, {"replay": today}))
    mine = _row(ok(get(client, "/api/scores?level=endless&board=day&limit=50", who)), "daily-runner")
    assert mine is not None
    # Anyone can watch the run behind a score.
    watcher = api.player("daily-watcher")
    assert ok(get(client, "/api/races/" + mine["replayId"], watcher))["replay"] == today
    # The ghost is the closest run above the watcher's (none): whichever of
    # the day's runners that is, it was run on the day's seed.
    ghost = ok(get(client, "/api/ghost?level=endless&board=day", watcher))["replay"]
    assert "|%d|" % seed in ghost, ghost


def test_the_all_time_board_refuses_a_seed_the_app_was_not_handed(client):
    who = api.player("seed-picker")
    # Any seed but the ones the server hands out: searched for offline.
    run = runs.bot(Content.endless(), Content.catalog(), 987654321, 10)
    ok(post(client, "/api/forge/results", who, {"replay": run}))
    for row in ok(get(client, "/api/scores?level=endless&board=all&limit=50", who)):
        assert row["displayName"] != "seed-picker", "picked seed reached the board"
    fixed = runs.bot(Content.endless(), Content.catalog(), 1, 10)
    ok(post(client, "/api/forge/results", who, {"replay": fixed}))
    board = ok(get(client, "/api/scores?level=endless&board=all&limit=50", who))
    assert _row(board, "seed-picker") is not None, "the fixed seed is fair"


def test_the_weeks_seed_the_app_derives_counts_on_the_week_and_all_time(client):
    who = api.player("week-runner")
    # The way LevelsForm.week derives it: days since the epoch, over 7.
    week = int(time.time() * 1000) // 86400000 // 7
    seed = int(Content.weeklySeed(week, Content.ENDLESS))
    run = runs.bot(Content.endless(), Content.catalog(), seed, 10)
    ok(post(client, "/api/forge/results", who, {"replay": run}))
    for board in ("week", "all"):
        rows = ok(get(client, "/api/scores?level=endless&board=%s&limit=50" % board, who))
        assert _row(rows, "week-runner") is not None, "the week's seed missed the %s board" % board


def test_a_crew_board_lists_its_members_only(client):
    owner = api.player("crew-owner")
    mate = api.player("crew-mate")
    stranger = api.player("crew-stranger")
    crew = ok(post(client, "/api/crews", owner, {"name": "Night Owls"}))
    code = crew["code"]
    joined = ok(post(client, "/api/crews/%s/join" % code, mate))
    assert len(joined["members"]) == 2
    for who in (owner, mate, stranger):
        run = runs.bot(Content.tutorial(), Content.catalog(), 1, 80)
        ok(post(client, "/api/forge/results", who, {"replay": run}))
    board = ok(get(client, "/api/scores?level=first-steps&board=crew%3A" + code + "&limit=50", owner))
    assert len(board) == 2
    everyone = ok(get(client, "/api/scores?level=first-steps&board=all&limit=50", owner))
    assert len(everyone) >= 3
    assert len(ok(get(client, "/api/crews", mate))) == 1
    ok(post(client, "/api/crews/%s/leave" % code, mate))
    assert len(ok(get(client, "/api/crews", mate))) == 0
    assert post(client, "/api/crews/NOPE/join", stranger).status_code == 404
