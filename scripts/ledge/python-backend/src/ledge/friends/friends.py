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
"""``Friends``: the players someone follows, for the FRIENDS board. Found by
e-mail, or by player name when only one player uses it."""
from flask import Blueprint

from sqlalchemy import select

from ledge import clock, ids
from ledge.domain import Friend, Profile
from ledge.progress import progress
from ledge.text import required
from ledge.web import Status, body, caller, endpoint, string

bp = Blueprint("friends", __name__)


def list_of(s, username):
    out = []
    for f in s.scalars(select(Friend).where(Friend.username == username)
                       .order_by(Friend.created_at.asc(), Friend.id.asc())).all():
        p = s.get(Profile, f.friend)
        if p is not None:
            # FriendDto(username, displayName, stars, scarf)
            out.append({"username": p.username, "displayName": p.display_name,
                        "stars": progress.stars(p.progress), "scarf": p.scarf})
    return out


def add(s, username, name):
    other = _find(s, name)
    if other.username == username:
        raise Status(400, "You are always on your own board")
    key = _key(username, other.username)
    if s.get(Friend, key) is None:
        s.add(Friend(id=key, username=username, friend=other.username, created_at=clock.wall()))
        s.flush()
    return list_of(s, username)


def remove(s, username, name):
    f = s.get(Friend, _key(username, _find(s, name).username))
    if f is not None:
        s.delete(f)
        s.flush()
    return list_of(s, username)


def _find(s, name):
    text = required(name, 190, "a player name").strip()
    p = s.get(Profile, text)
    if p is not None:
        return p
    named = s.scalars(select(Profile).where(Profile.display_name == text)
                      .order_by(Profile.username.asc()).limit(2)).all()
    if len(named) == 0:
        raise Status(404, "Nobody plays by that name")
    if len(named) > 1:
        raise Status(409, "Several players use that name; use their e-mail")
    return named[0]


def _key(username, friend):
    return ids.sha256(username + "\n" + friend)


@bp.route("/api/friends", methods=["GET"])
@endpoint()
def friends_list(s):
    return list_of(s, caller())


@bp.route("/api/friends", methods=["POST"])
@endpoint()
def friends_add(s):
    return add(s, caller(), string(body(), "name"))


@bp.route("/api/friends/remove", methods=["POST"])
@endpoint()
def friends_remove(s):
    return remove(s, caller(), string(body(), "name"))
