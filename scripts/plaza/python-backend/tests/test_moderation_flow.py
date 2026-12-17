#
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
"""``ModerationFlowTest``: the moderation queue over HTTP: what is reported,
and what a moderator does with it."""
import json

import api
from plaza.account import demo_accounts
from plaza.network import presets


def text(client, path, who=None):
    return api.text(api.get(client, path, who))


def publish(client, who, body):
    return api.ok(api.post(client, "/api/posts", who, {"type": "post", "text": body}))["id"]


def report(client, who, kind, id_, reason):
    api.ok(api.post(client, "/api/reports", who, {"targetKind": kind, "targetId": id_, "reason": reason}))


def item(client, moderator, id_):
    for row in api.parse(api.get(client, "/api/moderation/reports", moderator)):
        if row["targetId"] == id_:
            return row
    return None


def act(client, moderator, kind, id_, action):
    return api.ok(api.post(client, "/api/moderation/" + kind + "/" + id_, moderator,
                           {"action": action, "reason": "because"}))


def test_a_reported_post_is_hidden_kept_as_a_tombstone_and_restored(client):
    api.ok(api.post(client, "/api/admin/network", demo_accounts.ADMIN, presets.named("microblog")))
    author = api.member("mf-author")
    mod = api.moderator("mf-mod")
    id_ = publish(client, author, "dubious claim")
    report(client, api.member("mf-r1"), "post", id_, "spam")
    report(client, api.member("mf-r2"), "post", id_, "spam")
    line = item(client, mod, id_)
    assert line["reports"] == 2
    assert line["author"] == author
    assert line["preview"] == "dubious claim"
    assert line["hidden"] is False
    assert '"spam"' in json.dumps(line["reasons"]), line
    assert act(client, mod, "post", id_, "hide")["hidden"] is True
    # Still in the queue, marked hidden, so it can be put back from there.
    assert item(client, mod, id_)["hidden"] is True
    body = text(client, "/api/posts?ids=" + id_)
    assert '"state":"hidden"' in body, body
    assert "dubious claim" not in body, body
    assert id_ in text(client, "/api/feed/latest")
    notices = text(client, "/api/notifications", author)
    assert '"moderation"' in notices, notices
    assert act(client, mod, "post", id_, "restore")["hidden"] is False
    assert item(client, mod, id_) is None
    assert "dubious claim" in text(client, "/api/posts?ids=" + id_)
    # What was decided is on the author's record.
    record = text(client, "/api/admin/users/" + author, demo_accounts.ADMIN)
    assert '"hide"' in record and '"restore"' in record, record


def test_dismissing_closes_the_reports_and_keeps_the_post_up(client):
    author = api.member("mf-kept")
    mod = api.moderator("mf-mod2")
    id_ = publish(client, author, "fine really")
    report(client, api.member("mf-r3"), "post", id_, "other")
    assert item(client, mod, id_)["reports"] == 1
    act(client, mod, "post", id_, "dismiss")
    assert item(client, mod, id_) is None
    assert "fine really" in text(client, "/api/posts?ids=" + id_)
    assert api.post(client, "/api/moderation/post/" + id_, mod, {"action": "delete"}).status_code == 422
    assert api.post(client, "/api/moderation/post/nothing", mod, {"action": "hide"}).status_code == 404


def test_a_reported_answer_is_hidden(client):
    author = api.member("mf-talker")
    mod = api.moderator("mf-mod3")
    id_ = publish(client, author, "a post with answers")
    comment = api.ok(api.post(client, "/api/posts/" + id_ + "/comments", api.member("mf-rude"),
                              {"parentId": "", "text": "rude remark"}))
    cid = comment["id"]
    report(client, api.member("mf-r4"), "comment", cid, "harassment")
    line = item(client, mod, cid)
    assert line["targetKind"] == "comment"
    assert line["preview"] == "rude remark"
    assert act(client, mod, "comment", cid, "hide")["hidden"] is True
    answers = text(client, "/api/posts/" + id_ + "/comments")
    assert "rude remark" not in answers, answers


def test_a_member_cannot_reach_the_queue(client):
    member = api.member("mf-nosy")
    assert api.get(client, "/api/moderation/reports", member).status_code == 403
    assert api.post(client, "/api/moderation/post/x", member, {"action": "hide"}).status_code == 403
    assert client.get("/api/moderation/reports").status_code == 401
