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
"""``game/ProgressTest``: levels, quests, chests and achievements, all
granted by the server."""
import time

import api
from api import get, ok, post

from skirmish.game import rooms


def test_a_new_player_starts_at_level_one_with_three_distinct_quests(client):
    who = api.player("rookie")
    p = ok(get(client, "/api/progress", who))
    assert list(p) == ["level", "xp", "levelStart", "levelEnd", "tutorialDone", "chests", "coins", "gems",
                       "streak", "wins", "quests", "achievements"]
    assert p["level"] == 1
    assert p["levelEnd"] == 100
    quests = p["quests"]
    assert len(quests) == 3
    assert list(quests[0]) == ["id", "title", "progress", "goal", "coins", "xp", "claimed"]
    assert list(p["achievements"][0]) == ["id", "title", "detail", "progress", "goal", "unlocked"]
    assert quests[0]["id"] != quests[1]["id"]
    assert quests[1]["id"] != quests[2]["id"]
    assert post(client, "/api/progress/quest", who, {"questId": quests[0]["id"]}).status_code == 409
    assert post(client, "/api/progress/quest", who, {"questId": "nope"}).status_code == 404
    assert post(client, "/api/progress/chest", who).status_code == 409


def test_the_tutorial_pays_once_and_levels_up(client):
    who = api.player("trainee")
    coins = api.profile(who).coins
    r = ok(post(client, "/api/progress/tutorial", who))
    assert list(r) == ["title", "coins", "gems", "xp", "chests", "level", "levelUp", "unlocked"]
    assert r["levelUp"] is True
    assert r["unlocked"][0] == "Recruit"
    again = ok(post(client, "/api/progress/tutorial", who))
    assert again["coins"] == 0
    assert api.profile(who).coins == coins + r["coins"]
    # The tutorial chest and the level-up chest.
    p = ok(get(client, "/api/progress", who))
    assert p["chests"] == 2
    chest = ok(post(client, "/api/progress/chest", who))
    assert chest["coins"] > 0
    assert ok(get(client, "/api/progress", who))["chests"] == 1


def test_a_battle_counts_towards_quests_and_experience(client):
    who = api.player("grinder")
    rooms.queue(api.profile(who), None)
    match_id = rooms.match_of(who)
    rooms.play(who, rooms.cheapest_in_hand(who), 3500, 24000)
    rooms.fast_forward(match_id)
    rooms.tick(int(time.time() * 1000))
    p = ok(get(client, "/api/progress", who))
    assert p["xp"] >= 15
    veteran = None
    for a in p["achievements"]:
        if a["id"] == "veteran":
            veteran = a
    assert veteran["progress"] == 1
