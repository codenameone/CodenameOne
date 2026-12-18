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
"""``ContentFlowTest``: answer threading, uploads and what closing an account leaves behind."""
import base64

import api
from plaza.pages import feed_caching
from plaza.network import presets

# The signature of a PNG and a few bytes after it; the server stores what it is
# given and checks the declared type only.
PNG = bytes([0x89, ord("P"), ord("N"), ord("G"), 13, 10, 26, 10, 0, 0, 0, 13])


def network(client, preset):
    api.ok(api.post(client, "/api/admin/network", api.admin(api.unique("content-admin")), presets.named(preset)))


def reply(client, who, post_id, parent):
    return api.ok(api.post(client, "/api/posts/" + post_id + "/comments", who,
                           {"parentId": parent, "text": "an answer"}))["id"]


def test_answers_nest_to_the_configured_depth_and_no_further(client):
    network(client, "friends")
    who = api.member("cf-thread")
    id_ = api.ok(api.post(client, "/api/posts", who,
                          {"type": "status", "text": "discuss", "visibility": "PUBLIC"}))["id"]
    top = reply(client, who, id_, "")
    second = reply(client, who, id_, top)
    third = reply(client, who, id_, second)
    r = api.post(client, "/api/posts/" + id_ + "/comments", who, {"parentId": third, "text": "too deep"})
    assert r.status_code == 422
    everything = api.text(client.get("/api/posts/" + id_ + "/comments"))
    assert third in everything, everything
    assert "too deep" not in everything, everything


def test_an_upload_is_served_back_forever_from_its_address(client):
    network(client, "microblog")
    who = api.member("cf-uploader")
    made = api.ok(api.post(client, "/api/media", who, {
        "contentType": "image/png", "dataBase64": base64.b64encode(PNG).decode(), "width": 1, "height": 1}))
    url = made["url"]
    assert url.startswith("/api/media/"), url
    served = client.get(url)
    assert served.status_code == 200
    assert served.get_data() == PNG
    assert "s-maxage=31536000" in served.headers["Cache-Control"]
    assert served.headers["Surrogate-Key"] == feed_caching.media_key(url[len("/api/media/"):])
    assert served.content_type == "image/png"
    assert api.post(client, "/api/media", who, {"contentType": "text/html", "dataBase64": "AAAA"}).status_code == 415
    assert client.get("/api/media/0000").status_code == 404


def test_closing_an_account_leaves_its_posts_as_tombstones(client):
    network(client, "microblog")
    who = api.member("cf-leaver")
    id_ = api.ok(api.post(client, "/api/posts", who, {"type": "post", "text": "my last words"}))["id"]
    assert "my last words" in api.text(client.get("/api/posts?ids=" + id_))
    api.ok(api.post(client, "/api/account/delete", who, {"password": api.PASSWORD}))
    body = api.text(client.get("/api/posts?ids=" + id_))
    assert '"state":"deleted"' in body, body
    assert "my last words" not in body, body
    assert id_ in api.text(client.get("/api/feed/latest"))
