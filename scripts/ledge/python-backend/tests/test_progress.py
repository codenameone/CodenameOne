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
    assert before["first-clear"]["unlocked"] is False
    assert before["clear-10"]["progress"] == 0
    api.play(client, who, 0)
    api.play(client, who, 1)
    after = _by_id(api.ok(api.get(client, "/api/achievements", who)))
    assert after["first-clear"]["unlocked"] is True
    climber = after["clear-10"]
    assert climber["unlocked"] is False
    assert climber["progress"] == 2
    assert climber["goal"] == 10
    assert after["world-1-3star"]["goal"] == 12
    assert after["daily-1"]["progress"] == 0
