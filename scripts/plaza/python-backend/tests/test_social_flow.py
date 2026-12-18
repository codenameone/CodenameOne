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
"""``SocialFlowTest``: following, requests, friends, the celebrity merge,
groups and notices, through the HTTP API."""
import copy

import api
from plaza.account import accounts, demo_accounts
from plaza.network import presets

NOTE = {"type": "post", "text": "note"}


def network(client, preset):
    api.ok(api.post(client, "/api/admin/network", demo_accounts.ADMIN, presets.named(preset)))


def text(client, path, who=None):
    return api.text(api.get(client, path, who))


def publish(client, who, body):
    return api.ok(api.post(client, "/api/posts", who, body))["id"]


def home(client, who):
    return text(client, "/api/feed/home", who)


def card(client, viewer, username):
    return api.ok(api.get(client, "/api/people/" + username, viewer))


def act(client, who, action, target):
    return api.ok(api.post(client, "/api/people/" + target + "/" + action, who))


def test_a_repost_reaches_the_reposter_followers_but_not_the_original_author(client):
    network(client, "microblog")
    author = api.member("sf-original")
    sharer = api.member("sf-sharer")
    fan = api.member("sf-sharer-fan")
    act(client, author, "follow", sharer)
    act(client, fan, "follow", sharer)
    original = publish(client, author, NOTE)
    repost = publish(client, sharer, {"type": "post", "repostOf": original})
    assert repost in home(client, fan)
    own = home(client, author)
    assert original in own, own
    assert repost not in own, own


def test_following_puts_posts_in_the_home_feed_and_unfollowing_takes_them_out(client):
    network(client, "microblog")
    a = api.member("sf-reader")
    b = api.member("sf-writer")
    early = publish(client, b, NOTE)
    assert early not in home(client, a)
    followed = act(client, a, "follow", b)
    assert followed["relation"] == "FOLLOWING"
    assert followed["followers"] == 1
    assert followed["posts"] == 1
    # The post from before the follow is backfilled; a later one is fanned out.
    late = publish(client, b, NOTE)
    feed = home(client, a)
    assert early in feed, feed
    assert late in feed, feed
    assert card(client, a, b)["relation"] == "FOLLOWING"
    assert card(client, b, a)["relation"] == "NONE"
    assert card(client, a, a)["relation"] == "SELF"
    assert a in text(client, "/api/people/" + b + "/followers")
    assert api.post(client, "/api/people/" + a + "/follow", a).status_code == 400
    gone = act(client, a, "unfollow", b)
    assert gone["relation"] == "NONE"
    feed = home(client, a)
    assert early not in feed, feed
    assert late not in feed, feed
    assert api.post(client, "/api/people/nobody/follow", a).status_code == 404


def test_a_private_account_is_followed_by_request(client):
    network(client, "microblog")
    owner = api.member("sf-private")
    fan = api.member("sf-fan")
    refused = api.member("sf-refused")
    stranger = api.member("sf-outsider")
    prefs = api.ok(api.get(client, "/api/account/preferences", owner))
    prefs["privateAccount"] = True
    api.ok(api.put(client, "/api/account/preferences", owner, prefs))
    id_ = publish(client, owner, {"type": "post", "text": "for approved eyes"})
    assert act(client, fan, "follow", owner)["relation"] == "REQUESTED"
    assert act(client, refused, "follow", owner)["relation"] == "REQUESTED"
    assert card(client, owner, fan)["relation"] == "INCOMING"
    # Nothing yet: not the post, not the list of followers.
    assert text(client, "/api/posts?ids=" + id_, fan).strip() == "[]"
    assert id_ not in home(client, fan)
    waiting = text(client, "/api/people/requests", owner)
    assert fan in waiting and refused in waiting, waiting
    assert '"request"' in text(client, "/api/notifications", owner)
    # Only the account itself can accept.
    assert api.post(client, "/api/people/" + fan + "/accept", stranger).status_code == 404
    act(client, owner, "accept", fan)
    assert card(client, fan, owner)["relation"] == "FOLLOWING"
    assert "for approved eyes" in text(client, "/api/posts?ids=" + id_, fan)
    assert id_ in home(client, fan)
    assert '"follow"' in text(client, "/api/notifications", fan)
    act(client, owner, "decline", refused)
    assert card(client, refused, owner)["relation"] == "NONE"
    # A stranger sees a private account's lists empty, a follower sees them.
    assert text(client, "/api/people/" + owner + "/followers", stranger).strip() == "[]"
    assert fan in text(client, "/api/people/" + owner + "/followers", fan)
    assert card(client, stranger, owner)["privateAccount"] is True


def test_friends_must_accept_and_friends_posts_are_for_friends(client):
    network(client, "friends")
    author = api.member("sf-friend-a")
    other = api.member("sf-friend-b")
    stranger = api.member("sf-friend-c")
    id_ = publish(client, author, {"type": "status", "text": "friends only", "visibility": "FRIENDS"})
    assert act(client, other, "follow", author)["relation"] == "REQUESTED"
    assert card(client, author, other)["relation"] == "INCOMING"
    assert "friends only" not in text(client, "/api/posts?ids=" + id_, other)
    act(client, author, "accept", other)
    assert card(client, author, other)["relation"] == "FRIENDS"
    assert card(client, other, author)["relation"] == "FRIENDS"
    assert "friends only" in text(client, "/api/posts?ids=" + id_, other)
    assert id_ in home(client, other)
    assert "friends only" not in text(client, "/api/posts?ids=" + id_, stranger)
    assert text(client, "/api/posts?ids=" + id_, stranger).strip() == "[]"
    # Unfriending ends it for both.
    assert act(client, other, "unfollow", author)["relation"] == "NONE"
    assert card(client, author, other)["relation"] == "NONE"
    assert id_ not in home(client, other)
    assert text(client, "/api/posts?ids=" + id_, other).strip() == "[]"
    # Asking each other at the same moment settles it.
    act(client, author, "follow", other)
    assert act(client, other, "follow", author)["relation"] == "FRIENDS"
    # An open network has nobody to follow.
    network(client, "forum")
    assert api.post(client, "/api/people/" + other + "/follow", stranger).status_code == 409


def test_a_celebrity_is_merged_when_the_feed_is_read(client):
    config = copy.deepcopy(presets.named("microblog"))
    config["celebrityThreshold"] = 0
    api.ok(api.post(client, "/api/admin/network", demo_accounts.ADMIN, config))
    star = api.member("sf-star")
    fan = api.member("sf-star-fan")
    before = publish(client, star, NOTE)
    act(client, fan, "follow", star)
    after = publish(client, star, NOTE)
    # Neither was written to the fan's inbox; both are in the feed.
    feed = home(client, fan)
    assert before in feed, feed
    assert after in feed, feed


def test_groups_are_made_joined_and_posted_in(client):
    network(client, "microblog")
    maker = api.member("sf-maker")
    assert client.get("/api/groups").status_code == 404
    assert api.post(client, "/api/groups", maker, {"name": "Nope", "description": ""}).status_code == 404
    network(client, "friends")
    joiner = api.member("sf-joiner")
    name = "Club " + maker
    made = api.ok(api.post(client, "/api/groups", maker, {"name": name, "description": "all welcome"}))
    id_ = made["id"]
    assert made["members"] == 1
    assert made["joined"] is True
    assert api.post(client, "/api/groups", joiner, {"name": name.replace("Club", "CLUB"),
                                                    "description": ""}).status_code == 409
    assert api.post(client, "/api/groups", joiner, {"name": "x", "description": ""}).status_code == 422
    listed = text(client, "/api/groups", joiner)
    assert name in listed and '"joined":false' in listed, listed
    group_post = {"type": "status", "text": "to the club", "visibility": "PUBLIC", "group": id_}
    assert api.post(client, "/api/posts", joiner, group_post).status_code == 403
    post_id = publish(client, maker, group_post)
    joined = api.ok(api.post(client, "/api/groups/" + id_ + "/join", joiner))
    assert joined["members"] == 2
    assert joined["joined"] is True
    assert post_id in text(client, "/api/feed/group/" + id_, joiner)
    assert "to the club" in text(client, "/api/posts?ids=" + post_id, joiner)
    left = api.ok(api.post(client, "/api/groups/" + id_ + "/leave", joiner))
    assert left["members"] == 1
    assert left["joined"] is False
    assert api.post(client, "/api/groups/none/join", joiner).status_code == 404


def test_replies_and_reactions_are_noticed_until_read(client):
    network(client, "microblog")
    author = api.member("sf-noticed")
    other = api.member("sf-noticer")
    id_ = publish(client, author, NOTE)
    api.ok(api.post(client, "/api/posts/" + id_ + "/comments", other, {"parentId": "", "text": "well said"}))
    api.ok(api.post(client, "/api/posts/" + id_ + "/react", other, {"kind": "like", "on": True}))
    shown = text(client, "/api/notifications", author)
    assert '"reply"' in shown and '"reaction"' in shown, shown
    assert '"read":false' in shown, shown
    assert '"actor":"' + other + '"' in shown, shown
    assert '"postId":"' + id_ + '"' in shown, shown
    assert api.ok(api.post(client, "/api/notifications/read", author))["count"] == 0
    shown = text(client, "/api/notifications", author)
    assert '"read":false' not in shown, shown
    assert text(client, "/api/notifications", other).strip() == "[]"


def test_people_are_found_by_name_prefix_and_suspended_ones_are_not(client):
    network(client, "microblog")
    seeker = api.member("sf-seeker")
    found = api.member("Zelda-Quest")
    hit = text(client, "/api/people?q=zeld", seeker)
    assert found in hit, hit
    assert found in text(client, "/api/people?q=ZELDA-q", seeker)
    assert text(client, "/api/people?q=", seeker).strip() == "[]"
    api.within(lambda s: accounts.suspend(s, demo_accounts.ADMIN, found, True, "test"))
    assert found not in text(client, "/api/people?q=zeld", seeker)
    assert api.get(client, "/api/people/" + found, seeker).status_code == 404
