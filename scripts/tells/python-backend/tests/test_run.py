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
"""``RunTest``, ported."""
import api
from tells import clock, db, rules
from tells.account import accounts
from tells.domain import RunTicket


def _me(client, who):
    return api.ok(api.get(client, "/api/me", who))


def test_an_accepted_run_pays_and_counts_as_a_best(client):
    who = api.player("runner")
    result = api.submit(client, who, "SOLO", 5000, 600)
    assert list(result) == ["accepted", "flagged", "newBest", "best", "rank", "coinsEarned", "message"]
    assert result["accepted"] is True
    assert result["flagged"] is False
    assert result["newBest"] is True
    # A coin per fifty chips finished with, capped at 120.
    assert result["coinsEarned"] == 100
    assert result["rank"] > 0
    me = _me(client, who)
    assert me["bestSolo"] == 5000
    assert me["coins"] == accounts.START_COINS + 100
    lower = api.submit(client, who, "SOLO", 1000, 100)
    assert lower["newBest"] is False
    assert lower["coinsEarned"] == 20
    assert lower["best"] == 5000
    daily = api.submit(client, who, "DAILY", 150, 60)
    assert daily["coinsEarned"] == 3 + 5


def test_a_ticket_is_good_once_for_its_mode_and_until_it_expires(client):
    who = api.player("ticketed")
    started = api.ok(api.post(client, "/api/runs/start", who, {"mode": "TRAINER"}))
    assert list(started) == ["token", "mode", "seed", "expiresAt"]
    token = started["token"]
    r = api.post(client, "/api/runs", who, api.run(token, "SOLO", 1000, 10, 0, 60, 1))
    assert r.status_code == 400
    assert r.get_data(as_text=True) == "That ticket is for TRAINER"
    api.ok(api.post(client, "/api/runs", who, api.run(token, "TRAINER", 1000, 10, 3, 60, 1)))
    assert api.post(client, "/api/runs", who, api.run(token, "TRAINER", 1000, 10, 3, 60, 1)).status_code == 409
    assert api.post(client, "/api/runs", who,
                    api.run("no-such-ticket", "TRAINER", 1000, 10, 3, 60, 1)).status_code == 404
    # Somebody else's ticket is as good as none.
    other = api.player("borrower")
    theirs = api.ticket(client, other, "TRAINER")
    assert api.post(client, "/api/runs", who, api.run(theirs, "TRAINER", 1000, 10, 3, 60, 1)).status_code == 404
    stale = api.ticket(client, who, "SOLO")
    s = db.session()
    try:
        s.get(RunTicket, stale).expires_at = clock.wall() - 1000
        s.commit()
    finally:
        s.close()
    assert api.post(client, "/api/runs", who, api.run(stale, "SOLO", 1000, 10, 0, 60, 1)).status_code == 410
    # The royale is dealt by the server and never submitted.
    assert api.post(client, "/api/runs/start", who, {"mode": "ROYALE"}).status_code == 400


def test_an_impossible_score_is_refused_and_a_suspicious_one_flagged(client):
    who = api.player("cheater")
    token = api.ticket(client, who, "SOLO")
    # Nobody ends with more than every chip on the table.
    refused = api.ok(api.post(client, "/api/runs", who,
                              api.run(token, "SOLO", rules.MAX_CHIPS + 1, 10, 5, 60, 20)))
    assert refused["accepted"] is False
    assert refused["rank"] == 0
    assert len(refused["message"]) > 0
    assert _me(client, who)["runs"] == 0
    # Nor wins chips without winning a hand, nor deals a hand a second.
    assert api.played(client, who, "SOLO", 2000, 10, 0, 60, 20)["accepted"] is False
    assert api.played(client, who, "SOLO", 900, 100, 0, 60, 20)["accepted"] is False
    odd = api.played(client, who, "SOLO", rules.MAX_CHIPS, 20, 6, 60, 20)
    assert odd["accepted"] is True
    assert odd["flagged"] is True
    assert _me(client, who)["flagged"] is True


def test_a_run_cannot_last_longer_than_its_ticket(client):
    who = api.player("hasty")
    early = api.ok(api.post(client, "/api/runs", who,
                            api.run(api.ticket(client, who, "SOLO"), "SOLO", 5000, 400, 50, 3600, 20)))
    assert early["accepted"] is False
    assert _me(client, who)["runs"] == 0
