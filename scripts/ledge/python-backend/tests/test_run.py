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
from ledge import clock, db, levels
from ledge.account import accounts
from ledge.domain import RunTicket


def _runs(client, who):
    return api.ok(api.get(client, "/api/me", who))["runs"]


def test_an_honest_run_is_replayed_scored_and_paid(client):
    who = api.player("runner")
    r = api.demo(0)
    assert r.complete
    result = api.play(client, who, 0)
    assert result["accepted"] is True, result["message"]
    assert list(result) == ["accepted", "flagged", "newBest", "score", "ticks", "stars", "best", "rank",
                            "coinsEarned", "message"]
    assert result["flagged"] is False
    assert result["newBest"] is True
    assert result["score"] == levels.points(0, r)
    assert result["ticks"] == r.ticks
    stars = levels.stars(0, r)
    assert result["stars"] == stars
    coins = min(100, r.coins)
    assert result["coinsEarned"] == coins
    assert result["rank"] > 0
    me = api.ok(api.get(client, "/api/me", who))
    assert len(me["progress"]) == len(levels.IDS)
    assert me["progress"][0] == str(stars)
    assert me["runs"] == 1
    assert me["coins"] == accounts.START_COINS + coins
    # The stored run is a ghost anybody signed in can race.
    ghost = api.ok(api.get(client, "/api/ghost", who, level="1-1", username=who))
    assert ghost["log"] == levels.demo(0)
    assert ghost["seed"] == 1
    stranger = api.player("stranger")
    # A board run is public: a stranger races it too.
    assert api.ok(api.get(client, "/api/ghost", stranger, level="1-1", username=who))["log"] == levels.demo(0)
    api.ok(api.get(client, "/api/ghost", stranger, level="1-1"))
    assert api.get(client, "/api/ghost", stranger, level="1-1", username=stranger).status_code == 404


def test_a_tampered_log_is_refused(client):
    who = api.player("tamperer")
    r = api.demo(0)
    log = levels.demo(0)
    # The first steps held a few ticks longer: the claimed result no longer follows.
    tampered = "8*40" + log[log.index(","):]
    refused = api.submit(client, who, api.pinned_ticket(client, who, "1-1"), tampered, r.ticks, r.hash)
    assert refused["accepted"] is False
    assert len(refused["message"]) > 0
    garbage = api.submit(client, who, api.pinned_ticket(client, who, "1-1"), "not a log", r.ticks, r.hash)
    assert garbage["accepted"] is False
    assert _runs(client, who) == 0


def test_a_wrong_hash_is_refused(client):
    who = api.player("hasher")
    r = api.demo(0)
    refused = api.submit(client, who, api.pinned_ticket(client, who, "1-1"), levels.demo(0), r.ticks, r.hash + 1)
    assert refused["accepted"] is False
    assert refused["score"] == 0
    assert _runs(client, who) == 0


def test_an_unfinished_run_is_refused(client):
    who = api.player("quitter")
    log = levels.demo(0)
    cut = 0
    for _ in range(10):
        cut = log.index(",", cut + 1)
    part = log[:cut]
    r = levels.replay(0, 1, part)
    assert not r.complete
    refused = api.submit(client, who, api.pinned_ticket(client, who, "1-1"), part, r.ticks, r.hash)
    assert refused["accepted"] is False
    assert "exit" in refused["message"]


def test_a_run_cannot_be_longer_than_its_ticket_is_old(client):
    who = api.player("hasty")
    r = api.demo(0)
    token = api.pinned_ticket(client, who, "1-1")
    early = api.ok(api.post(client, "/api/runs", who,
                            {"token": token, "log": levels.demo(0), "ticks": r.ticks, "hash": r.hash}))
    assert early["accepted"] is False
    assert _runs(client, who) == 0


def test_a_ticket_is_good_once_for_its_owner_and_until_it_expires(client):
    who = api.player("ticketed")
    r = api.demo(0)
    run = {"log": levels.demo(0), "ticks": r.ticks, "hash": r.hash}
    token = api.pinned_ticket(client, who, "1-1")
    assert api.submit(client, who, token, levels.demo(0), r.ticks, r.hash)["accepted"] is True
    assert api.post(client, "/api/runs", who, dict(run, token=token)).status_code == 409
    assert api.post(client, "/api/runs", who, dict(run, token="no-such-ticket")).status_code == 404
    # Somebody else's ticket is as good as none.
    other = api.player("borrower")
    theirs = api.pinned_ticket(client, other, "1-1")
    assert api.post(client, "/api/runs", who, dict(run, token=theirs)).status_code == 404
    stale = api.pinned_ticket(client, who, "1-1")
    s = db.session()
    try:
        s.get(RunTicket, stale).expires_at = clock.wall() - 1000
        s.commit()
    finally:
        s.close()
    assert api.post(client, "/api/runs", who, dict(run, token=stale)).status_code == 410
    assert api.post(client, "/api/runs/start", who, {"level": "9-9"}).status_code == 400
