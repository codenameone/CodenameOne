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
"""``ForgeTest``: drafts, publishing, sharing, files, and solo runs the
server checks by playing them again.

The moderators' routes are slice (c): the steps that need one go through
the service the route calls."""
import base64

import api
import runs
from api import get, ok, post

from java.com.codenameone.examples.dash.rules import Content
from java.com.codenameone.examples.dash.rules.forge import PackCodec, Samples

from dash.forge import forge


def _draft(pack):
    return {"content": str(PackCodec.write(pack))}


def _mine(id):
    p = Samples.official()
    p.id = id
    p.name = "Remix " + id
    return p


def test_the_official_campaign_is_published_on_startup(client):
    who = api.player("forge-reader")
    official = ok(get(client, "/api/forge/packs?scope=official", who))
    assert len(official) == 1
    summary = official[0]
    assert summary["id"] == str(Samples.OFFICIAL_ID)
    assert summary["official"] is True
    pack = ok(get(client, "/api/forge/packs/" + str(Samples.OFFICIAL_ID), who))
    read = PackCodec.read(pack["content"])
    assert summary["hash"] == str(read.hash())


def test_a_draft_is_private_until_published_and_the_id_belongs_to_its_owner(client):
    author = api.player("forge-author")
    friend = api.player("forge-friend")
    ok(post(client, "/api/forge/drafts", author, _draft(_mine("my-war"))))
    assert get(client, "/api/forge/drafts/my-war", friend).status_code == 404
    assert get(client, "/api/forge/packs/my-war", friend).status_code == 404
    # Someone else's id cannot be taken over by saving a draft under it.
    assert post(client, "/api/forge/drafts", friend, _draft(_mine("my-war"))).status_code == 409
    published = ok(post(client, "/api/forge/drafts/my-war/publish", author))
    assert published["version"] == 1
    assert published["status"] == "published"
    # The byline is the author's battle name, whatever the file said.
    assert published["author"] == "forge-author"
    shared = ok(get(client, "/api/forge/packs/my-war", friend))
    assert "Remix my-war" in shared["content"]
    # A remix is the friend's own draft, and remembers where it came from.
    fork = ok(post(client, "/api/forge/packs/my-war/fork", friend, {"newId": "friends-war"}))
    assert fork["status"] == "draft"
    assert fork["owner"] == friend


def test_an_invalid_pack_is_not_published(client):
    author = api.player("forge-sloppy")
    p = _mine("broken-war")
    p.levels.get(0).id = "Not A Slug!"
    ok(post(client, "/api/forge/drafts", author, _draft(p)))
    assert post(client, "/api/forge/drafts/broken-war/publish", author).status_code == 400
    assert post(client, "/api/forge/drafts", author, {"content": "{not json"}).status_code == 400


def test_reports_hide_a_pack_and_a_moderator_restores_it(client):
    author = api.player("forge-edgy")
    ok(post(client, "/api/forge/drafts", author, _draft(_mine("edgy-war"))))
    ok(post(client, "/api/forge/drafts/edgy-war/publish", author))
    last = None
    for i in range(forge.REPORTS_TO_HIDE):
        reporter = api.player("forge-reporter%d" % i)
        # The same player reporting twice counts once.
        ok(post(client, "/api/forge/report", reporter, {"packId": "edgy-war", "reason": "rude"}))
        last = ok(post(client, "/api/forge/report", reporter, {"packId": "edgy-war", "reason": "rude"}))
    assert last["status"] == "hidden"
    other = api.player("forge-passerby")
    assert get(client, "/api/forge/packs/edgy-war", other).status_code == 404
    assert api.service(lambda s: forge.queue(s))
    restored = api.service(lambda s: forge.pack_action(s, "forge-admin", "edgy-war", "restore", "fine"))
    assert restored["status"] == "published"


def test_an_uploaded_model_is_checked_and_waits_for_a_moderator(client):
    who = api.player("forge-modeller")
    junk = base64.b64encode(bytes(64)).decode()
    assert post(client, "/api/forge/assets", who,
                {"name": "x.glb", "kind": "model", "data": junk}).status_code == 400
    png = bytes([0x89, ord("P"), ord("N"), ord("G"), 13, 10, 26, 10, 0, 0])
    image = ok(post(client, "/api/forge/assets", who,
                    {"name": "banner.png", "kind": "image", "data": base64.b64encode(png).decode()}))
    assert image["status"] == "pending"
    approved = api.service(lambda s: forge.asset_action(s, "forge-curator", image["sha256"], "approve", "ok"))
    assert approved["status"] == "approved"


# tag::dash-forge-result-test[]
def test_a_run_pays_for_stars_the_server_saw_once_and_enters_the_board(client):
    who = api.player("forge-hero")
    replay = runs.bot(Content.tutorial(), Content.catalog(), 1, 99)
    first = ok(post(client, "/api/forge/results", who, {"replay": replay}))
    assert first["stars"] > 0
    assert first["rank"] == 1
    # The same stars again pay nothing more.
    again = ok(post(client, "/api/forge/results", who, {"replay": replay}))
    assert again["reward"]["coins"] == 0
    board = ok(get(client, "/api/scores?level=%s&board=all&limit=10" % Content.TUTORIAL, who))
    assert board[0]["score"] == first["score"]
    # A replay of content the server never published is refused.
    forged = replay.replace("|%s|" % Content.TUTORIAL,
                            "|%s@0000000000000000#%s|" % (Samples.OFFICIAL_ID, Content.TUTORIAL))
    assert post(client, "/api/forge/results", who, {"replay": forged}).status_code == 404
    # A run that was edited after the fact no longer replays to its claim.
    tampered = replay[:replay.rindex("|") + 1]
    assert post(client, "/api/forge/results", who, {"replay": tampered + "0,0,99"}).status_code == 400
# end::dash-forge-result-test[]
