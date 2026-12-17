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
"""``ProgressTest``, ported: achievements, worked out from accepted runs."""
import api


def _by_id(achievements):
    return {a["id"]: a for a in achievements}


def test_achievements_follow_the_runs_a_player_has_had(client):
    who = api.player("achiever")
    listed = api.ok(api.get(client, "/api/achievements", who))
    assert list(listed[0]) == ["id", "name", "description", "unlocked", "progress", "goal"]
    before = _by_id(listed)
    assert before["first-cut"]["unlocked"] is False
    assert before["papers-3"]["progress"] == 1
    api.submit(client, who, "CLASSIC", 150000, 200)
    api.played(client, who, "FOLD", 30000, 30, 27, 190, 20)
    after = _by_id(api.ok(api.get(client, "/api/achievements", who)))
    assert after["first-cut"]["unlocked"] is True
    assert after["classic-100k"]["unlocked"] is True
    razor = after["classic-500k"]
    assert razor["unlocked"] is False
    assert razor["progress"] == 150000
    assert razor["goal"] == 500000
    assert after["fold-25"]["unlocked"] is True
    assert after["survive-3m"]["unlocked"] is True
    assert after["multiplier-20"]["unlocked"] is True
    assert after["daily-10"]["progress"] == 0
