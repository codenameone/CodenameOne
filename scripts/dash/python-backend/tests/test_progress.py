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
import api
from api import get, ok, post

from dash import rules
from dash.game import rooms
from dash.progress import goals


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


# Each player's quests for two days, as Java's Goals.questsFor picks them
# (computed with the JDK): the app and both servers must agree.
JAVA_PICKS = [
    ("player@dash.example", 1765670400000, ["win-2", "metres-2000", "podium-3"]),
    ("player@dash.example", 1765756800000, ["win-1", "podium-3", "pickups-60"]),
    ("rival@dash.example", 1765670400000, ["pickups-60", "podium-3", "win-1"]),
    ("rival@dash.example", 1765756800000, ["metres-2000", "win-2", "podium-3"]),
]


def test_a_race_counts_towards_quests_and_experience(client):
    who = api.player("grinder")
    rooms.quick(api.profile(who), None, rules.TUTORIAL)
    rooms.fast_forward(rooms.race_of(who))
    p = ok(get(client, "/api/progress", who))
    assert p["xp"] >= 15
    veteran = None
    for a in p["achievements"]:
        if a["id"] == "veteran":
            veteran = a
    assert veteran["progress"] == 1


def test_quests_are_picked_as_the_java_server_picks_them():
    for username, day, expected in JAVA_PICKS:
        assert [q.id for q in goals.quests_for(username, day)] == expected
