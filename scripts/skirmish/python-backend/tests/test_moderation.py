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
"""``ModerationTest``: god mode -- finding a problem player, acting on them,
and the record kept."""
import api
from api import get, ok, post, status_of

from skirmish import db
from skirmish.account import accounts, demo_accounts
from skirmish.admin import flags, moderation

ADMIN = demo_accounts.ADMIN


def _action(client, who, user, body):
    return post(client, "/api/admin/players/" + user + "/action", who, body)


def test_only_admins_see_the_console(client):
    who = api.player("curious")
    assert status_of(get(client, "/api/admin/stats", who)) == 403
    assert status_of(_action(client, who, who, {"action": "BAN", "reason": "me"})) == 403
    stats = ok(get(client, "/api/admin/stats", ADMIN))
    assert stats["players"] >= 4
    assert list(stats) == ["players", "online", "liveMatches", "matchesToday", "openFlags", "suspended",
                           "purchasesToday", "gemsSoldToday"]


def test_a_flagged_player_is_found_suspended_and_the_record_says_why(client):
    who = api.player("griefer")
    api.service(lambda s: flags.auto(s, who, "Sent 40 invalid plays in one match", None))
    open_flags = ok(get(client, "/api/admin/flags?open=true", ADMIN))
    flag = None
    for f in open_flags:
        if f["username"] == who:
            flag = f
    assert flag is not None, "the automatic flag is in the queue"
    assert flag["kind"] == flags.AUTO
    assert list(flag) == ["id", "username", "displayName", "kind", "reason", "matchId", "reporter", "createdAt",
                          "open"]

    found = ok(get(client, "/api/admin/players?q=griefer", ADMIN))
    assert len(found) == 1
    assert found[0]["flagged"] is True

    assert status_of(_action(client, ADMIN, who, {"action": "SUSPEND", "reason": "griefing", "days": 0})) == 400
    player = ok(_action(client, ADMIN, who, {"action": "SUSPEND", "reason": "griefing", "days": 3}))
    assert player["suspended"] is True
    assert not api.service(lambda s: accounts.is_enabled(s, who))

    ok(post(client, "/api/admin/flags/" + flag["id"] + "/resolve", ADMIN))
    detail = ok(get(client, "/api/admin/players/" + who, ADMIN))
    assert list(detail) == ["player", "matches", "flags", "actions", "purchases"]
    actions = detail["actions"]
    assert actions[0]["action"].startswith(moderation.SUSPEND)
    assert actions[0]["admin"] == ADMIN
    assert actions[0]["reason"] == "griefing"
    assert list(actions[0]) == ["id", "admin", "username", "action", "reason", "createdAt"]
    assert detail["flags"][0]["open"] is False

    # A suspension ends by itself.
    import time
    assert api.service(lambda s: moderation.lift(s, int(time.time() * 1000) + 4 * 24 * 3600 * 1000)) >= 1
    assert api.service(lambda s: accounts.is_enabled(s, who))


def test_an_admin_cannot_act_on_themselves(client):
    assert status_of(_action(client, ADMIN, ADMIN, {"action": "BAN", "reason": "oops"})) == 400


def test_the_demo_troublemaker_is_waiting_in_the_queue(client):
    detail = ok(get(client, "/api/admin/players/" + demo_accounts.TROUBLE, ADMIN))
    assert detail["player"]["flagged"] is True
