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
"""``DemoContent``: the people, posts, photos and chatter a development
server starts with."""
import base64

from sqlalchemy import func, select

from plaza import config
from plaza.account import accounts, preferences
from plaza.domain import Post
from plaza.feed import demo_photos, post_text, posts as post_service
from plaza.feed.demo_data import PEOPLE, PHOTOS, POSTS, REPLIES
from plaza.network import network
from plaza.social import social
from plaza.web import Status


def seed(s):
    if not config.is_development() or s.scalar(select(func.count()).select_from(Post)) > 0:
        return
    for row in PEOPLE:
        _person(s, row)
    _follows(s)
    _groups(s)
    ids = []
    type_ = network.current(s)["postTypes"][0]["id"]
    for row in POSTS:
        ids.append(_post(s, type_, row))
    _talk(s, ids)
    s.commit()


def _name(short):
    return short if short.find("@") > 0 else short + "@plaza.example"


def _person(s, row):
    username = _name(row[0])
    if accounts.exists(s, username):
        return
    accounts.register(s, {"email": username, "password": "plaza-demo", "displayName": row[1],
                          "phone": "+15550120"})
    accounts.mark_phone_verified(s, username)
    accounts.save_profile(s, username, {"name": row[1], "bio": row[2], "avatar": "", "website": ""})
    if row[0] == "elena":
        now = preferences.get(s, username)
        now["privateAccount"] = True
        preferences.save(s, username, now)


def _follows(s):
    pairs = [("member", "ava"), ("member", "ben"), ("member", "chloe"), ("member", "elena"),
             ("member2", "ava"), ("member2", "finn"), ("member2", "member"),
             ("ava", "chloe"), ("ava", "finn"), ("ben", "dev"), ("dev", "ben"), ("dev", "ava"),
             ("chloe", "ava"), ("finn", "member2"), ("finn", "ava"), ("moderator", "member"),
             ("admin", "ava"), ("admin", "ben"), ("admin", "chloe"), ("admin", "dev"),
             ("admin", "finn"), ("admin", "member"), ("admin", "member2")]
    for who, whom in pairs:
        social.follow(s, _name(who), _name(whom))
    social.follow(s, _name("ava"), _name("elena"))
    social.accept(s, _name("elena"), _name("ava"))


def _groups(s):
    riders = social.make_group(s, _name("ava"), "Weekend riders", "Routes, repairs and coffee stops.")
    social.enter(s, riders["id"], _name("member2"))
    social.enter(s, riders["id"], _name("finn"))
    shooters = social.make_group(s, _name("chloe"), "Photo walks", "Cameras out, phones welcome.")
    social.enter(s, shooters["id"], _name("member"))
    social.enter(s, shooters["id"], _name("ava"))


def _post(s, type_, row):
    tags = post_text.split(row[2])
    media = []
    if len(row[3]) > 0:
        media.append(_photo(s, _name(row[0]), row[3]))
    made = post_service.publish(s, _name(row[0]), {"type": type_, "title": "", "text": row[1], "link": "",
                                                   "tags": tags, "media": media, "group": "", "visibility": "",
                                                   "repostOf": ""})
    return made["id"]


def _photo(s, owner, file):
    size = None
    for p in PHOTOS:
        if p[0] == file:
            size = p
    if size is None:
        raise IOError("No demo photo " + file)
    data = demo_photos.photo(file)
    if data is None:
        raise IOError("Missing demo photo " + file)
    return post_service.upload(s, owner, {"contentType": "image/jpeg",
                                          "dataBase64": base64.b64encode(data).decode("ascii"),
                                          "width": int(size[1]), "height": int(size[2])})["id"]


def _talk(s, ids):
    likers = ["member", "member2", "ava", "ben", "chloe", "dev", "finn"]
    for i in range(0, len(ids), 2):
        for liker in range(0, i % 5 + 1):
            who = _name(likers[(i + liker) % len(likers)])
            if _name(POSTS[i][0]) != who:
                try:
                    post_service.react(s, who, ids[i], {"kind": "like", "on": True})
                except Status:
                    continue
    for i in range(len(ids)):
        if i % 4 == 3:
            continue
        post_tags = post_text.split(POSTS[i][2])
        tag = "" if not post_tags else post_tags[0]
        said = REPLIES[tag] if tag in REPLIES else REPLIES[""]
        count = 1 + (i * 7) % min(4, len(said))
        for line in range(count):
            who = _name(likers[(i + line * 3) % len(likers)])
            if _name(POSTS[i][0]) == who:
                who = _name(likers[(i + line * 3 + 1) % len(likers)])
            try:
                post_service.comment(s, who, ids[i], {"parentId": "", "text": said[(i + line) % len(said)]})
            except Status:
                break
