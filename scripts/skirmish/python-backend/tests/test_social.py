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
"""``SocialTest``: inviting friends and the operator's Promote tab: who is
paid for an invite and when, the claims that are refused, broadcasts and
the banner."""
import api
from api import get, ok, post

from skirmish.account import demo_accounts
from skirmish.social import referrals

ADMIN = demo_accounts.ADMIN


def _code(client, who):
    return ok(get(client, "/api/social/invite", who))["code"]


def _claim(client, who, code):
    return post(client, "/api/social/claim", who,
                {"code": code, "campaign": "friends", "channel": "share_sheet", "match": "direct"}).status_code


def _coins(client, who):
    return ok(get(client, "/api/me", who))["coins"]


# tag::skirmish-referral-test[]
def test_a_friend_is_welcomed_on_joining_and_the_inviter_paid_once_they_play(client):
    host = api.player("inviter-one")
    friend = api.player("invited-one")
    code = _code(client, host)
    assert code == _code(client, host), "a player keeps one code"

    before = _coins(client, friend)
    assert _claim(client, friend, code) == 200
    assert _coins(client, friend) == before + referrals.FRIEND_COINS
    assert _claim(client, friend, code) == 409, "an invite counts once"

    friends = ok(get(client, "/api/social/friends", host))
    assert len(friends) == 1
    assert friends[0]["state"] == referrals.JOINED

    host_before = _coins(client, host)
    ok(post(client, "/api/progress/tutorial", friend))
    assert _coins(client, host) == host_before + referrals.INVITER_COINS, "paid when the friend has played"
    mine = ok(get(client, "/api/social/invite", host))
    assert mine["rewarded"] == 1
    assert ok(get(client, "/api/social/friends", host))[0]["state"] == referrals.PLAYED

    # A second battle pays nothing more.
    ok(post(client, "/api/progress/tutorial", friend))
    assert _coins(client, host) == host_before + referrals.INVITER_COINS
# end::skirmish-referral-test[]


def test_invites_that_would_farm_coins_are_refused(client):
    a = api.player("farm-a")
    b = api.player("farm-b")
    assert _claim(client, a, _code(client, a)) == 400, "not your own code"
    assert _claim(client, a, "nosuchcode") == 404
    assert _claim(client, b, _code(client, a)) == 200
    assert _claim(client, a, _code(client, b)) == 400, "not the player you invited"


def test_an_operator_broadcasts_to_a_segment_and_sets_the_banner(client):
    everyone = {"segment": "all", "days": 0, "title": "", "body": "", "screen": ""}
    size = ok(post(client, "/api/admin/promote/audience", ADMIN, everyone))
    assert size["targets"] >= 4, "the demo accounts at least"
    assert post(client, "/api/admin/promote/broadcast", ADMIN, everyone).status_code == 400, \
        "a push needs a title and a message"
    assert post(client, "/api/admin/promote/audience", ADMIN,
                {"segment": "lapsed", "days": 0, "screen": ""}).status_code == 400, "lapsed for how long"
    assert post(client, "/api/admin/promote/broadcast", demo_accounts.PLAYER, everyone).status_code == 403

    sent = ok(post(client, "/api/admin/promote/broadcast", ADMIN,
                   {"segment": "new", "days": 7, "title": "Double coins", "body": "All weekend long",
                    "screen": "shop", "campaign": "weekend"}))
    assert sent["campaign"] == "weekend"
    promote = ok(get(client, "/api/admin/promote", ADMIN))
    assert len(promote["broadcasts"]) >= 1

    ok(post(client, "/api/admin/promote/spotlight", ADMIN,
            {"text": "The Border War campaign is here", "packId": "border-war", "screen": ""}))
    banner = ok(get(client, "/api/social/spotlight", demo_accounts.PLAYER))
    assert banner["text"] == "The Border War campaign is here"
    assert banner["packId"] == "border-war"


def test_reports_and_the_query_tool_read_the_games_own_records(client):
    report = ok(get(client, "/api/admin/reports?days=14", ADMIN))
    assert len(report["joined"]) == 14
    assert len(report["active"]) == 14
    funnel = report["funnel"]
    assert funnel[0]["name"] == "Joined"
    assert funnel[0]["count"] >= 4, "the demo accounts at least"
    assert len(report["retention"]) == 3

    everyone = ok(post(client, "/api/admin/query", ADMIN,
                       {"conditions": [{"field": "trophies", "op": ">=", "value": 0}]}))
    assert everyone["count"] >= 4
    none = ok(post(client, "/api/admin/query", ADMIN,
                   {"conditions": [{"field": "trophies", "op": ">", "value": 1000000}]}))
    assert none["count"] == 0
    assert post(client, "/api/admin/query", ADMIN,
                {"conditions": [{"field": "password", "op": "=", "value": 1}]}).status_code == 400
    assert get(client, "/api/admin/reports?days=7", demo_accounts.PLAYER).status_code == 403


def test_a_pipeline_acts_once_a_player_per_cool_down(client):
    assert len(ok(get(client, "/api/admin/pipelines", ADMIN))) >= 2, "the two the server starts with"
    assert post(client, "/api/admin/pipelines", ADMIN,
                {"name": "Everyone", "enabled": True, "conditions": [], "action": "push", "title": "Hi",
                 "body": "Hello", "screen": "", "cooldownDays": 1}).status_code == 400, \
        "a pipeline for everyone is a broadcast"
    before = ok(get(client, "/api/admin/players/" + demo_accounts.PLAYER, ADMIN))["player"]["gems"]
    saved = ok(post(client, "/api/admin/pipelines", ADMIN,
                    {"name": "Gift", "enabled": False,
                     "conditions": [{"field": "trophies", "op": ">=", "value": 0}], "action": "gems",
                     "title": "A gift", "body": "Five gems", "screen": "shop", "amount": 5, "cooldownDays": 30}))
    id = saved["id"]
    first = ok(post(client, "/api/admin/pipelines/" + id + "/run", ADMIN))
    reached = first["reached"]
    assert reached >= 4
    player = ok(get(client, "/api/admin/players/" + demo_accounts.PLAYER, ADMIN))["player"]
    assert player["gems"] == before + 5
    again = ok(post(client, "/api/admin/pipelines/" + id + "/run", ADMIN))
    assert again["reached"] == reached, "nobody twice within the cool-down"
    ok(post(client, "/api/admin/pipelines/" + id + "/delete", ADMIN))
    assert post(client, "/api/admin/pipelines/" + id + "/run", ADMIN).status_code == 404
