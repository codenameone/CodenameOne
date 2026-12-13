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
"""``ProgressTest``, ported."""
import api


def _by_id(achievements):
    return {a["id"]: a for a in achievements}


def test_achievements_follow_the_runs_a_player_has_had(client):
    who = api.player("achiever")
    before = _by_id(api.ok(api.get(client, "/api/achievements", who)))
    assert before["ante-up"]["unlocked"] is False
    assert before["cosmetics-3"]["progress"] == 1
    api.submit(client, who, "SOLO", 3500, 700)
    api.played(client, who, "TRAINER", 2500, 30, 12, 190, 92)
    after = _by_id(api.ok(api.get(client, "/api/achievements", who)))
    assert after["ante-up"]["unlocked"] is True
    assert after["solo-3000"]["unlocked"] is True
    captain = after["solo-6000"]
    assert captain["unlocked"] is False
    assert captain["progress"] == 3500
    assert captain["goal"] == 6000
    assert after["trainer-10"]["unlocked"] is True
    assert after["grind-10m"]["unlocked"] is True
    assert after["face-90"]["unlocked"] is True
    assert after["royale-10"]["unlocked"] is False
    assert after["daily-10"]["progress"] == 0
