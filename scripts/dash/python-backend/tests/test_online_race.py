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
"""``game/OnlineRaceTest``: whole races, run on the server's own rooms. The
seats have no socket: what goes over the wire is the game socket's, and
these are about what the server decides."""
import api
from api import get, ok, post, status_of

from dash import clock, db, rules
from dash.game import protocol, rooms
from dash.game.race_room import FLOOD_LIMIT
from dash.push import push_devices, sender
from dash.social import crews


def _profile(username):
    return api.profile(username)


def _events(replay):
    """Each input of a stored race as ``[tick, seat, bits]``."""
    return rules.decode_replay(replay).events()


def test_a_crew_party_calls_the_rest_of_the_crew():
    """Opening a party for a crew pushes everyone else in it, and only
    them."""
    host = api.player("crewhost")
    mate = api.player("crewmate")
    stranger = api.player("stranger")
    api.service(lambda s: push_devices.register(s, mate, {"provider": "fcm", "token": "tok-mate",
                                                           "platform": "android"}))
    api.service(lambda s: push_devices.register(s, stranger, {"provider": "fcm", "token": "tok-stranger",
                                                               "platform": "android"}))
    code = api.service(lambda s: crews.create(s, host, "Night Shift"))["code"]
    api.service(lambda s: crews.join(s, mate, code))
    pushes = sender.sender()
    rooms.host(_profile(host), None, rules.CAUSEWAY, code)
    assert pushes.sentTo("tok-mate").size() == 1, "the crewmate hears about the party"
    assert pushes.sentTo("tok-stranger").isEmpty(), "nobody outside the crew does"
    # A crew code alone does not let a non-member call that crew.
    rooms.host(_profile(stranger), None, rules.CAUSEWAY, code)
    assert pushes.sentTo("tok-mate").size() == 1


def test_a_party_races_is_recorded_and_replays_to_the_same_scores(client):
    host = api.player("host")
    guest = api.player("guest")
    rooms.host(_profile(host), None, rules.CAUSEWAY, None)
    code = rooms.party_code(host)
    assert code != ""
    rooms.join(_profile(guest), None, code)
    assert rooms.race_of(host) == ""
    # Only the host starts the race.
    rooms.go(guest, None)
    assert rooms.race_of(host) == ""
    rooms.go(host, None)
    id = rooms.race_of(host)
    assert id != ""
    assert id == rooms.race_of(guest)

    # Past the countdown, an input is stamped a few ticks ahead.
    rooms.tick(clock.wall() + protocol.COUNTDOWN_MILLIS + 100)
    rooms.input(host, rules.INPUT_JUMP)
    rooms.fast_forward(id)
    assert rooms.race_of(host) == ""

    mine = ok(get(client, "/api/races", host))
    assert len(mine) == 1
    assert list(mine[0]) == ["id", "level", "place", "runners", "score", "trophyChange", "endedAt", "ticks"]
    assert mine[0]["id"] == id
    assert mine[0]["runners"] == 2

    # The record is the level, the seed and every input. Run again here,
    # with the same rules, it ends exactly as it did on the server.
    stored = ok(get(client, "/api/races/" + id, guest))
    replay = rules.decode_replay(stored["replay"])
    assert len(replay.events()) >= 1
    again = replay.scores(rules.game_level(rules.CAUSEWAY))
    for i in range(2):
        assert stored["scores"][i] == again[i]


def test_a_quick_race_fills_with_bots_and_never_costs_trophies(client):
    who = api.player("lonely")
    before = _profile(who).trophies
    rooms.quick(_profile(who), None, rules.TUTORIAL)
    id = rooms.race_of(who)
    assert id != "", "the test profile gets bots at once"
    rooms.fast_forward(id)
    assert _profile(who).trophies >= before
    record = ok(get(client, "/api/races", who))[0]
    assert record["runners"] == rooms.QUICK_RUNNERS
    # A bot is not someone to report.
    assert status_of(post(client, "/api/reports", who, {"raceId": id, "player": "1", "reason": "too good"})) == 400


def test_an_input_mid_race_is_stamped_for_a_tick_to_come(client):
    """A jump a second into the race is stamped ``INPUT_DELAY`` ticks after
    the tick it arrived on, not at the start: the socket test sends its jump
    during the countdown, so this is where a running race's stamping is
    held."""
    who = api.player("midrace")
    rooms.quick(_profile(who), None, rules.CAUSEWAY)
    id = rooms.race_of(who)
    rooms.tick(clock.wall() + protocol.COUNTDOWN_MILLIS + 1000)
    rooms.input(who, rules.INPUT_JUMP)
    rooms.fast_forward(id)
    stored = ok(get(client, "/api/races/" + id, who))
    first = -1
    for e in _events(stored["replay"]):
        if first < 0 and e[1] == 0:
            first = e[0]
    assert first > protocol.INPUT_DELAY, "stamped for tick %d" % first


def test_an_input_flood_is_cut(client):
    who = api.player("masher")
    rooms.quick(_profile(who), None, rules.CAUSEWAY)
    id = rooms.race_of(who)
    rooms.tick(clock.wall() + protocol.COUNTDOWN_MILLIS + 100)
    for _ in range(100):
        rooms.input(who, rules.INPUT_LEFT)
    rooms.fast_forward(id)
    stored = ok(get(client, "/api/races/" + id, who))
    mine = sum(1 for e in _events(stored["replay"]) if e[1] == 0)
    assert mine <= FLOOD_LIMIT, "accepted %d" % mine


def test_trophies_sum_to_zero_and_alone_never_go_negative():
    from dash.game import results
    total = 0
    for p in range(4):
        total += results.trophies(p, 4, 4)
        assert results.trophies(p, 4, 1) >= 0
    assert total == 0
    assert results.trophies(0, 4, 4) == 30
