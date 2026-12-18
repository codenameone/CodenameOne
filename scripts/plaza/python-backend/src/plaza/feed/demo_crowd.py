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
"""``DemoCrowd``: a few demo accounts that like, answer and repost the posts
of whoever is online, on a development server."""
import sys

from sqlalchemy import select

from plaza import clock, config, web
from plaza.domain import Post, Reaction
from plaza.feed import access, posts
from plaza.live import live_hub
from plaza.network import network
from plaza.web import Status

CROWD = ["ava", "ben", "chloe", "dev", "finn"]

ANSWERS = [
    "This made my day!",
    "Wow, where is this?",
    "Saving this one.",
    "Okay, now I want to go.",
    "Following for more like this.",
    "You have to show me next time.",
    "Brilliant.",
    "How did you get that shot?",
]

ACTS = "LLCLRLCL"

_state = {"tick": 0}


def act(s):
    if not config.is_development():
        return
    online = live_hub.online()
    if not online:
        return
    tick = _state["tick"]
    target = online[tick % len(online)]
    theirs = list(s.scalars(select(Post).where(Post.author == target, Post.state == access.LIVE, Post.id < "g")
                            .order_by(Post.id.desc()).limit(50)))
    if not theirs:
        _state["tick"] = tick + 1
        return
    step = tick
    _state["tick"] = tick + 1
    post = theirs[(step // len(ACTS)) % min(3, len(theirs))]
    who = CROWD[step % len(CROWD)] + "@plaza.example"
    cfg = network.current(s)
    try:
        kind = ACTS[step % len(ACTS)]
        if kind == "C" and cfg["comments"] != "OFF":
            posts.comment(s, who, post.id, {"parentId": "", "text": ANSWERS[(step // 2) % len(ANSWERS)]})
        elif kind == "R" and cfg["reposts"] and len(post.repost_of) == 0 and post.reposts == 0:
            posts.publish(s, who, {"type": cfg["postTypes"][0]["id"], "title": "", "text": "", "link": "",
                                   "tags": [], "media": [], "group": "", "visibility": "", "repostOf": post.id})
        else:
            _like(s, theirs, cfg)
    except Status:
        s.rollback()


def _like(s, theirs, cfg):
    kinds = cfg["reactions"]
    kind = "like" if not kinds else kinds[0]
    tick = _state["tick"]
    for i in range(min(6, len(theirs))):
        id_ = theirs[i].id
        for person in range(len(CROWD)):
            who = CROWD[(tick + person) % len(CROWD)] + "@plaza.example"
            if s.get(Reaction, id_ + ":" + who + ":" + kind) is None:
                posts.react(s, who, id_, {"kind": kind, "on": True})
                return


_started = clock.wall()


def chore(s):
    # The first run waits eight seconds, as the Java job's initial delay.
    if clock.wall() - _started < 8000:
        return
    try:
        act(s)
    except Exception as failed:
        s.rollback()
        sys.stderr.write("demo crowd: %s\n" % failed)


web.every(2600, chore)
