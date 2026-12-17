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
"""``FeedFlowTest``: posting and reading through the HTTP API: what a post is
checked against, who may see it, what taking it down leaves, votes and
reports."""
import api
from plaza.account import demo_accounts
from plaza.network import presets


def network(client, preset):
    api.ok(api.post(client, "/api/admin/network", demo_accounts.ADMIN, presets.named(preset)))


def text(client, path, who=None):
    return api.text(api.get(client, path, who))


def publish(client, who, body):
    return api.ok(api.post(client, "/api/posts", who, body))["id"]


def publish_status(client, who, body):
    return api.post(client, "/api/posts", who, body).status_code


def test_a_post_is_published_listed_and_read(client):
    network(client, "microblog")
    who = api.member("ff-writer")
    id_ = publish(client, who, {"type": "post", "text": "hello plaza"})
    # Visitors read the feed and the post without signing in.
    assert id_ in text(client, "/api/feed/latest")
    body = text(client, "/api/posts?ids=" + id_)
    assert "hello plaza" in body, body
    assert '"state":"live"' in body, body
    assert id_ in text(client, "/api/feed/user/" + who)


def test_a_removed_post_stays_in_the_page_as_a_tombstone(client):
    network(client, "microblog")
    who = api.member("ff-remover")
    id_ = publish(client, who, {"type": "post", "text": "regrettable"})
    api.ok(api.post(client, "/api/posts/" + id_ + "/remove", who))
    assert id_ in text(client, "/api/feed/latest")
    body = text(client, "/api/posts?ids=" + id_)
    assert '"state":"deleted"' in body, body
    assert "regrettable" not in body, body


def test_a_followers_post_is_invisible_to_strangers_and_visitors(client):
    network(client, "friends")
    author = api.member("ff-private-author")
    stranger = api.member("ff-stranger")
    id_ = publish(client, author, {"type": "status", "text": "just us", "visibility": "FOLLOWERS"})
    url = "/api/posts?ids=" + id_
    assert text(client, url).strip() == "[]"
    assert text(client, url, stranger).strip() == "[]"
    assert "just us" in text(client, url, author)
    assert id_ not in text(client, "/api/feed/user/" + author)


def test_a_vote_is_exclusive_and_scores_up_minus_down(client):
    network(client, "forum")
    author = api.member("ff-forum-author")
    voter = api.member("ff-voter")
    id_ = publish(client, author, {"type": "thread", "title": "Which one?", "text": "Tabs or spaces"})
    react = "/api/posts/" + id_ + "/react"
    assert api.ok(api.post(client, react, voter, {"kind": "up", "on": True}))["score"] == 1
    assert api.ok(api.post(client, react, voter, {"kind": "down", "on": True}))["score"] == -1
    mine = text(client, "/api/posts/mine?ids=" + id_, voter)
    assert id_ + ":down" in mine, mine
    assert id_ + ":up" not in mine, mine
    assert api.post(client, react, voter, {"kind": "", "on": True}).status_code == 400
    assert api.post(client, react, voter, {"kind": "like", "on": True}).status_code == 422


def test_enough_reports_hide_a_post(client):
    network(client, "microblog")
    author = api.member("ff-reported")
    id_ = publish(client, author, {"type": "post", "text": "questionable"})
    report = {"targetKind": "post", "targetId": id_, "reason": "spam"}
    for i in range(1, 4):
        who = api.member("ff-reporter-" + str(i))
        assert api.ok(api.post(client, "/api/reports", who, report))["count"] == i
    body = text(client, "/api/posts?ids=" + id_)
    assert '"state":"hidden"' in body, body
    assert "questionable" not in body, body


def test_a_post_breaking_its_types_rules_is_refused(client):
    network(client, "microblog")
    who = api.member("ff-rules")
    assert publish_status(client, who, {"type": "post", "text": "x" * 281}) == 422
    assert publish_status(client, who, {"type": "nope", "text": "hi"}) == 422
    # The microblog has no titles, and its announcements are for staff.
    assert publish_status(client, who, {"type": "post", "title": "t", "text": "hi"}) == 422
    assert publish_status(client, who, {"type": "announcement", "text": "hi"}) == 403
    assert publish_status(client, who, {"type": "post", "link": "ftp://x"}) == 422
