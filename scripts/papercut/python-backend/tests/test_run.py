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
"""``RunTest``, ported: the ticket checks a submitted run is held to, and
what an accepted run pays."""
import api
from papercut import bounds, clock, db
from papercut.account import accounts
from papercut.domain import RunTicket


def test_an_accepted_run_pays_and_counts_as_a_best(client):
    who = api.player("runner")
    result = api.submit(client, who, "CLASSIC", 250000, 300)
    assert list(result) == ["accepted", "flagged", "newBest", "best", "rank", "coinsEarned", "message"]
    assert result["accepted"] is True
    assert result["flagged"] is False
    assert result["newBest"] is True
    # A coin per thousand points, capped at a hundred.
    assert result["coinsEarned"] == 100
    assert result["rank"] > 0
    me = api.ok(api.get(client, "/api/me", who))
    assert me["bestClassic"] == 250000
    assert me["inkCoins"] == accounts.START_COINS + 100
    lower = api.submit(client, who, "CLASSIC", 20000, 100)
    assert lower["newBest"] is False
    assert lower["coinsEarned"] == 20
    assert lower["best"] == 250000
    daily = api.submit(client, who, "DAILY", 3000, 60)
    assert daily["coinsEarned"] == 3 + 5


def test_a_ticket_is_good_once_for_its_mode_and_until_it_expires(client):
    who = api.player("ticketed")
    started = api.ok(api.post(client, "/api/runs/start", who, {"mode": "FOLD"}))
    assert list(started) == ["token", "mode", "seed", "expiresAt"]
    token = started["token"]
    assert api.post(client, "/api/runs", who, api.run(token, "CLASSIC", 1000, 10, 0, 60, 1)).status_code == 400
    api.ok(api.post(client, "/api/runs", who, api.run(token, "FOLD", 1000, 10, 3, 60, 1)))
    assert api.post(client, "/api/runs", who, api.run(token, "FOLD", 1000, 10, 3, 60, 1)).status_code == 409
    assert api.post(client, "/api/runs", who,
                    api.run("no-such-ticket", "FOLD", 1000, 10, 3, 60, 1)).status_code == 404
    # Somebody else's ticket is as good as none.
    other = api.player("borrower")
    theirs = api.ticket(client, other, "FOLD")
    assert api.post(client, "/api/runs", who, api.run(theirs, "FOLD", 1000, 10, 3, 60, 1)).status_code == 404
    stale = api.ticket(client, who, "CLASSIC")
    s = db.session()
    try:
        s.get(RunTicket, stale).expires_at = clock.wall() - 1000
        s.commit()
    finally:
        s.close()
    assert api.post(client, "/api/runs", who, api.run(stale, "CLASSIC", 1000, 10, 0, 60, 1)).status_code == 410


def test_an_impossible_score_is_refused_and_a_suspicious_one_flagged(client):
    who = api.player("cheater")
    token = api.ticket(client, who, "CLASSIC")
    # Ten cuts cannot be worth more than ten times the best cut at x20.
    ceiling = 10 * bounds.MAX_POINTS * bounds.MAX_MULTIPLIER
    refused = api.ok(api.post(client, "/api/runs", who, api.run(token, "CLASSIC", ceiling + 1, 10, 0, 60, 20)))
    assert refused["accepted"] is False
    assert refused["rank"] == 0
    assert len(refused["message"]) > 0
    assert api.ok(api.get(client, "/api/me", who))["runs"] == 0
    odd = api.played(client, who, "CLASSIC", 700000, 200, 0, 60, 20)
    assert odd["accepted"] is True
    assert odd["flagged"] is True
    assert api.ok(api.get(client, "/api/me", who))["flagged"] is True


def test_a_run_cannot_last_longer_than_its_ticket(client):
    who = api.player("hasty")
    early = api.ok(api.post(client, "/api/runs", who,
                            api.run(api.ticket(client, who, "CLASSIC"), "CLASSIC", 1000000, 4000, 0, 3600, 20)))
    assert early["accepted"] is False
    assert api.ok(api.get(client, "/api/me", who))["runs"] == 0
