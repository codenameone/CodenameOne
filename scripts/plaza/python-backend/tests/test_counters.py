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
"""``CountersTest``: counters are written in batches, and read as stored plus pending."""
import api
from plaza.feed import counters
from plaza.network import presets


def counts(client, id_):
    return api.parse(client.get("/api/posts/counts?ids=" + id_))[0]


def test_a_reaction_is_seen_at_once_and_survives_the_flush(client):
    admin = api.admin("counter-admin")
    api.ok(api.post(client, "/api/admin/network", admin, presets.named("forum")))
    author = api.member("counter-author")
    voter = api.member("counter-voter")
    made = api.ok(api.post(client, "/api/posts", author, {"type": "thread", "title": "t", "text": "counted"}))
    id_ = made["id"]
    api.within(counters.flush)
    assert counts(client, id_)["score"] == 0
    api.ok(api.post(client, "/api/posts/" + id_ + "/react", voter, {"kind": "up", "on": True}))
    # Not written yet, and read as if it were.
    assert counts(client, id_)["score"] == 1
    api.within(counters.flush)
    assert counts(client, id_)["score"] == 1
    api.within(counters.flush)
    assert counts(client, id_)["score"] == 1
