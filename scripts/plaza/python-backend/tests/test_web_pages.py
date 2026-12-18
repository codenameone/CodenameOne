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
"""``WebPagesTest``: the web version: pages a browser reads without the app,
the htmx fragments its buttons swap in, and what a cache in between is told."""
import api
from plaza.account import demo_accounts
from plaza.network import presets
from plaza.pages import feed_caching


def publish(client, who, text):
    return api.ok(api.post(client, "/api/posts", who, {"type": "post", "text": text, "tags": ["webtest"]}))["id"]


def page(client, path, session=None, extra=None):
    headers = {"Host": api.HOST}
    if session is None:
        # The test client keeps cookies; a visitor must not inherit a session.
        client = client.application.test_client()
    if session is not None:
        headers["Cookie"] = "CN1SESSION=" + session
    if extra:
        headers.update(extra)
    return client.get(path, headers=headers)


def form(client, path, session, pairs, extra=None):
    headers = {"Host": api.HOST}
    if session is not None:
        headers["Cookie"] = "CN1SESSION=" + session
    if extra:
        headers.update(extra)
    return client.post(path, data=pairs, headers=headers)


def network(client, preset):
    api.ok(api.post(client, "/api/admin/network", demo_accounts.ADMIN, presets.named(preset)))


def csrf(html):
    marker = 'name="_csrf" value="'
    at = html.find(marker)
    assert at > 0, "no CSRF token on a signed-in page"
    return html[at + len(marker):html.index('"', at + len(marker))]


def test_a_group_post_does_not_break_the_feed_once_groups_are_off(client):
    network(client, "friends")
    maker = api.member("web-grouper")
    made = api.ok(api.post(client, "/api/groups", maker, {"name": "Web club", "description": ""}))
    api.ok(api.post(client, "/api/posts", maker, {"type": "status", "text": "in the web club",
                                                  "visibility": "PUBLIC", "group": made["id"]}))
    network(client, "microblog")
    feed = page(client, "/web")
    html = api.text(feed)
    assert feed.status_code == 200, html[:600]


def test_a_visitor_reads_the_feed_from_a_shared_cache(client):
    # More than a page of posts, so the feed ends in the htmx "More posts"
    # link. Spread over members so no preset's posts-per-hour limit applies.
    for member in range(10):
        poster = api.member("web-poster-" + str(member))
        for i in range(6):
            publish(client, poster, "Filler " + str(member) + "-" + str(i))
    who = api.member("web-reader")
    publish(client, who, "Hello from the web feed")
    feed = page(client, "/web")
    html = api.text(feed)
    assert feed.status_code == 200, html[:600]
    assert "Hello from the web feed" in html, html[:600]
    assert "/web/theme.css" in html
    assert feed.headers["Cache-Control"] == feed_caching.HEAD
    assert feed.headers["Vary"] == "Cookie, HX-Request"
    # The same bytes for every visitor: no session, no token, no form.
    assert "hx-get" in html, "the feed should end in the More posts link"
    assert not any(v.startswith("CN1SESSION") for v in feed.headers.getlist("Set-Cookie")), \
        "a visitor page made a session"
    assert 'name="_csrf"' not in html, "a shared page carries a CSRF token"


def test_a_post_page_shows_its_comments(client):
    who = api.member("web-commenter")
    id_ = publish(client, who, "A post with a thread")
    session = api.session(client, who, api.PASSWORD)
    own = page(client, "/web/p/" + id_, session)
    html = api.text(own)
    assert own.status_code == 200
    form(client, "/web/p/" + id_ + "/comment", session, {"text": "First comment here", "_csrf": csrf(html)})
    visitor = page(client, "/web/p/" + id_)
    assert visitor.status_code == 200
    assert "A post with a thread" in api.text(visitor)
    assert "First comment here" in api.text(visitor)
    assert visitor.headers["Cache-Control"] == feed_caching.HEAD
    assert page(client, "/web/p/no-such-post").status_code == 404


def test_an_htmx_like_answers_with_the_actions_alone(client):
    author = api.member("web-author")
    fan = api.member("web-fan")
    id_ = publish(client, author, "Like me on the web")
    session = api.session(client, fan, api.PASSWORD)
    signed_in = page(client, "/web/p/" + id_, session)
    assert signed_in.headers["Cache-Control"] == feed_caching.PERSONAL
    token = csrf(api.text(signed_in))
    liked = form(client, "/web/p/" + id_ + "/react", session, {"kind": "like", "on": "1", "_csrf": token},
                 {"HX-Request": "true"})
    assert liked.status_code == 200
    fragment = api.text(liked)
    assert fragment.startswith("<div") and 'class="acts' in fragment, fragment
    assert "<html" not in fragment, fragment
    assert 'aria-pressed="true"' in fragment, fragment
    # Without JavaScript the same form redirects back to a page.
    plain = form(client, "/web/p/" + id_ + "/react", session, {"kind": "like", "on": "0", "_csrf": token})
    assert plain.status_code == 303
    assert plain.headers.get("Location")


def test_a_visitor_is_sent_to_sign_in_and_pages_are_theirs(client):
    who = api.member("web-profile")
    publish(client, who, "On my profile")
    profile = page(client, "/web/u/" + who)
    assert profile.status_code == 200
    assert "On my profile" in api.text(profile)
    tag = page(client, "/web/t/webtest")
    assert tag.status_code == 200
    sign_in = page(client, "/web/signin")
    assert sign_in.headers["Cache-Control"] == feed_caching.MINE
    theme = page(client, "/web/theme.css")
    assert "--brand:" in api.text(theme)
    assert theme.headers["Cache-Control"] == feed_caching.SETTINGS
