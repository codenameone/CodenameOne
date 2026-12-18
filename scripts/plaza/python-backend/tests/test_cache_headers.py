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
"""``CacheHeadersTest``: what a CDN is told about each read: who may keep it,
and for how long."""
import time

import api
from plaza.account import demo_accounts
from plaza.network import presets
from plaza.pages import feed_caching as fc


def header(client, path, name, who=None):
    return signed_in(client, path, who).headers.get(name) if who else client.get(path).headers.get(name)


def cache(client, path, who=None):
    return header(client, path, "Cache-Control", who)


def signed_in(client, path, who):
    """The request as a signed-in app sends it, with a real bearer token."""
    token = api.token(client, who, api.PASSWORD)
    return client.get(path, headers={"Host": api.HOST, "Authorization": "Bearer " + token})


def publish(client, who, text):
    return api.ok(api.post(client, "/api/posts", who, {"type": "post", "text": text}))["id"]


def id_at(millis):
    """An id made at ``millis``, in the shape ``ids`` makes them."""
    return ("%012x" % millis) + "0000" + "0123456789abcdef"


def now():
    return int(time.time() * 1000)


def test_every_read_gets_the_policy_of_what_it_depends_on(client):
    api.ok(api.post(client, "/api/admin/network", demo_accounts.ADMIN, presets.named("microblog")))
    who = api.member("cache-writer")
    first = publish(client, who, "one")
    second = publish(client, who, "two")
    assert cache(client, "/api/feed/latest") == fc.HEAD
    assert cache(client, "/api/feed/latest", who) == fc.HEAD
    assert cache(client, "/api/feed/latest?before=" + id_at(now() - 120000)) == fc.NEVER_CHANGES
    assert cache(client, "/api/feed/latest?before=" + id_at(now() - 1000)) == fc.HEAD
    assert cache(client, "/api/feed/user/" + who) == fc.HEAD
    assert cache(client, "/api/feed/user/" + who, who) == fc.PERSONAL
    assert cache(client, "/api/feed/group/nothing", who) == fc.PERSONAL
    assert cache(client, "/api/feed/ranked?page=0") == fc.RANKED
    assert cache(client, "/api/feed/home", who) == fc.MINE
    assert cache(client, "/api/feed/saved", who) == fc.MINE
    assert cache(client, "/api/posts/mine", who) == fc.MINE
    ids = first + "," + second
    assert cache(client, "/api/posts?ids=" + ids) == fc.BODIES
    assert header(client, "/api/posts?ids=" + ids, "Surrogate-Key") == "post-" + first + " post-" + second
    assert header(client, "/api/posts?ids=" + ids, "Cache-Tag") == "post-" + first + ",post-" + second
    assert cache(client, "/api/posts?ids=" + ids, who) == fc.PERSONAL
    assert cache(client, "/api/posts/counts?ids=" + ids) == fc.COUNTS
    assert cache(client, "/api/network") == fc.SETTINGS


def test_writes_and_errors_are_left_alone(client):
    who = api.member("cache-quiet")
    written = api.post(client, "/api/posts", who, {"type": "post", "text": "quiet"}).headers.get("Cache-Control")
    assert written is None or not written.startswith("public"), written
    missing = "/api/feed/user/nobody-" + str(time.monotonic_ns())
    status = client.get(missing).status_code
    assert status == 404 or status == 200, status
    if status == 404:
        assert client.get(missing).headers.get("Surrogate-Key") is None
        error = client.get(missing).headers.get("Cache-Control")
        assert error is None or not error.startswith("public"), error
