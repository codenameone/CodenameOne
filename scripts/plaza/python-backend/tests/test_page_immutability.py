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
"""``PageImmutabilityTest``: the promise that lets an old feed page live in
a CDN for a year: a page below a cursor never changes, whatever is published
or taken down later."""
import api
from plaza.account import demo_accounts
from plaza.feed import cdn_purger
from plaza.network import presets


def text(client, url):
    return api.text(client.get(url))


def publish(client, who, body):
    return api.ok(api.post(client, "/api/posts", who, {"type": "post", "text": body}))["id"]


def test_a_page_below_a_cursor_is_the_same_after_publishing_and_removing(client):
    api.ok(api.post(client, "/api/admin/network", demo_accounts.ADMIN, presets.named("microblog")))
    # The network allows a member 30 posts an hour.
    writers = [api.member("page-writer-a"), api.member("page-writer-b"), api.member("page-writer-c")]
    for i in range(60):
        publish(client, writers[i % 3], "filler " + str(i))
    head = api.parse(client.get("/api/feed/latest"))["ids"]
    assert len(head) == 50
    cursor = head[10]
    url = "/api/feed/latest?before=" + cursor
    before = text(client, url)
    page = api.parse(client.get(url))["ids"]
    assert len(page) > 10, len(page)
    doomed = page[len(page) // 2]
    for i in range(5):
        publish(client, writers[1 + i % 2], "arrives later " + str(i))
    api.ok(api.post(client, "/api/posts/" + doomed + "/remove", demo_accounts.ADMIN))
    assert text(client, url) == before
    assert doomed in text(client, url)
    body = text(client, "/api/posts?ids=" + doomed)
    assert '"state":"deleted"' in body, body
    assert "filler" not in body, body


def test_taking_a_post_down_purges_its_key(client):
    api.ok(api.post(client, "/api/admin/network", demo_accounts.ADMIN, presets.named("microblog")))
    who = api.member("purge-writer")
    id_ = publish(client, who, "short lived")
    api.ok(api.post(client, "/api/posts/" + id_ + "/remove", who))
    purger = cdn_purger.purger()
    assert isinstance(purger, cdn_purger.LoggingCdnPurger)
    assert purger.last() == ["post-" + id_]
