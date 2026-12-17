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
"""``AccountTest``: opening an account, naming yourself and building a
deck."""
import api
from api import get, ok, post


def test_a_new_player_starts_with_the_starter_deck_and_a_purse(client):
    me = ok(post(client, "/api/account/register", body={"email": "newcomer@test.example",
                                                        "password": api.PASSWORD, "displayName": "Newcomer"}))
    assert list(me) == ["username", "displayName", "trophies", "wins", "losses", "draws", "coins", "gems",
                        "admin", "suspended", "muted", "flagged", "deck", "owned", "arena"]
    who = me["username"]
    assert me["displayName"] == "Newcomer"
    assert len(me["deck"]) == 8
    assert me["coins"] == 100
    assert me["gems"] == 20
    assert me["admin"] is False
    again = ok(get(client, "/api/me", who))
    assert again["username"] == who


def test_a_name_has_to_be_readable(client):
    who = api.player("renamer")
    assert post(client, "/api/me/profile", who, {"displayName": "x"}).status_code == 400
    me = ok(post(client, "/api/me/profile", who, {"displayName": "Sir Renamer"}))
    assert me["displayName"] == "Sir Renamer"


def test_a_deck_is_eight_different_playable_cards(client):
    who = api.player("deckbuilder")
    assert post(client, "/api/deck", who, {"cards": ["squire", "squire", "ogre", "drake", "imp-den", "fire-orb",
                                                     "arrow-rain", "spearmen"]}).status_code == 400
    assert post(client, "/api/deck", who, {"cards": ["squire", "ogre"]}).status_code == 400
    assert post(client, "/api/deck", who, {"cards": ["imp", "squire", "ogre", "drake", "imp-den", "fire-orb",
                                                     "arrow-rain", "spearmen"]}).status_code == 400
    good = ["bat-swarm", "squire", "ogre", "drake", "imp-den", "fire-orb", "arrow-rain", "spearmen"]
    assert ok(post(client, "/api/deck", who, {"cards": good})) == {"cards": good}
    deck = ok(get(client, "/api/deck", who))["cards"]
    assert deck[0] == "bat-swarm"
    assert "drake" in deck
    assert "twin-archers" not in deck


def test_the_api_needs_a_token(client):
    assert get(client, "/api/me").status_code == 401
    assert get(client, "/api/deck").status_code == 401
