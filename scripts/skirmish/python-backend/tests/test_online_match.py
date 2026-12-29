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
"""``game/OnlineMatchTest``: whole matches, played on the server's own rooms.
The seats have no socket: what goes over the wire is the game socket's, and
these are about what the server decides."""
import time

import api
from api import get, ok, post, status_of

from java.com.codenameone.examples.skirmish.rules import Replay

from skirmish.game import rooms
from skirmish.push import game_pushes


def _profile(username):
    return api.profile(username)


def _now():
    return int(time.time() * 1000)


# tag::skirmish-match-test[]
def test_a_challenge_is_played_recorded_and_replays_to_the_same_result(client):
    host = api.player("host")
    guest = api.player("guest")
    challenge = ok(post(client, "/api/challenges", host))
    code = challenge["code"]
    assert challenge["url"].endswith("?challenge=" + code)

    rooms.challenge(_profile(host), None, code)
    assert rooms.match_of(host) == ""
    rooms.challenge(_profile(guest), None, code)
    id = rooms.match_of(host)
    assert id != ""
    assert id == rooms.match_of(guest)

    # A play is stamped a few ticks ahead, then the match runs out.
    rooms.play(host, rooms.cheapest_in_hand(host), 3500, 24000)
    rooms.fast_forward(id)
    rooms.tick(_now())
    assert rooms.match_of(host) == ""

    mine = ok(get(client, "/api/matches", host))
    assert len(mine) == 1
    assert list(mine[0]) == ["id", "opponent", "opponentName", "result", "myCrowns", "theirCrowns",
                             "trophyChange", "endedAt", "ticks"]
    assert mine[0]["id"] == id

    # The record is the seed, the decks and the plays. Run again here, with
    # the same rules, it ends exactly as it did on the server.
    stored = ok(get(client, "/api/matches/" + id, guest))
    assert list(stored) == ["id", "player0", "player1", "name0", "name1", "result", "crowns0", "crowns1",
                            "replay", "rulesVersion", "endedAt"]
    replay = Replay.decode(stored["replay"])
    assert replay.commands().size() == 1
    again = replay.start()
    again.runToEnd(replay.commands())
    assert stored["result"] == int(again.result())
    assert stored["crowns0"] == int(again.player(0).crowns())
    assert stored["crowns1"] == int(again.player(1).crowns())
# end::skirmish-match-test[]


def test_a_player_alone_gets_the_bot_and_no_trophies_change(client):
    who = api.player("lonely")
    before = _profile(who).trophies
    rooms.queue(_profile(who), None)
    id = rooms.match_of(who)
    assert id != "", "the test profile pairs with the bot at once"
    rooms.fast_forward(id)
    rooms.tick(_now())
    assert _profile(who).trophies == before
    record = ok(get(client, "/api/matches", who))[0]
    assert record["opponentName"] == rooms.BOT_NAME
    # The bot is not someone to report.
    assert status_of(post(client, "/api/reports", who, {"matchId": id, "reason": "too good"})) == 400


def test_leaving_three_matches_in_a_row_raises_a_flag(client):
    who = api.player("quitter")
    for _ in range(3):
        rooms.queue(_profile(who), None)
        id = rooms.match_of(who)
        rooms.leave(who)
        rooms.fast_forward(id)
        rooms.tick(_now())
    assert _profile(who).flagged


def test_a_play_the_rules_refuse_is_not_stamped(client):
    who = api.player("cheater")
    rooms.queue(_profile(who), None)
    id = rooms.match_of(who)
    # Across the river, and a card not in the deck: seat 0 plays from the
    # bottom of the arena.
    rooms.play(who, "ogre", 3500, 8000)
    rooms.play(who, "drake", 3500, 24000)
    rooms.fast_forward(id)
    rooms.tick(_now())
    stored = ok(get(client, "/api/matches/" + id, who))
    replay = Replay.decode(stored["replay"])
    for c in replay.commands():
        assert int(c.player) == 1, "only the bot's plays were accepted"


def test_a_guest_who_arrives_first_calls_the_host(client, monkeypatch):
    host = api.player("awayhost")
    guest = api.player("earlyguest")
    code = ok(post(client, "/api/challenges", host))["code"]
    told = []
    monkeypatch.setattr(game_pushes, "challenge_accepted", lambda s, *args: told.append(args))
    rooms.challenge(_profile(guest), None, code)
    assert told == [(host, _profile(guest).display_name, code)]
    rooms.challenge(_profile(host), None, code)
    assert rooms.match_of(host) != ""
    assert len(told) == 1
