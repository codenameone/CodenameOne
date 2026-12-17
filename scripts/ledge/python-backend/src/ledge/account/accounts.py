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
"""``Accounts``: registering, the profile the app shows, and its edits."""
from ledge import clock, security
from ledge.account import lists
from ledge.domain import Profile
from ledge.progress import progress
from ledge.shop import catalog
from ledge.text import required
from ledge.web import Status

START_COINS = 50


def register(s, email_value, password_value, display_name):
    """``POST /api/account/register``: the new player's PlayerDto."""
    username = email(email_value)
    password(password_value)
    name = display_name_of(display_name)
    if security.user_exists(s, username):
        raise Status(409, "That e-mail already has an account")
    create(s, username, password_value, name, False)
    s.flush()
    return describe(s, username)


def create(s, username, password_value, name, admin):
    security.create_user(s, username, password_value, admin)
    now = clock.wall()
    s.add(Profile(username=username, display_name=name, coins=START_COINS, progress=progress.EMPTY,
                  best_daily=0, runs=0, scarf=catalog.FREE_SCARF, owned=catalog.FREE_SCARF, flagged=0,
                  suspended_until=0, banned=0, created_at=now, last_seen=now))


def exists(s, username):
    return security.user_exists(s, username)


def grant(s, username, coins):
    p = s.get(Profile, username)
    if p is not None:
        p.coins = p.coins + coins


def me(s, username):
    p = profile(s, username)
    p.last_seen = clock.wall()
    return to_dto(s, p)


def describe(s, username):
    p = s.get(Profile, username)
    if p is None or not security.user_exists(s, username):
        raise Status(404, "No such account")
    return to_dto(s, p)


def to_dto(s, p):
    # PlayerDto(username, displayName, coins, progress, bestDaily, runs, admin,
    #           suspended, flagged, scarf, owned)
    return {"username": p.username, "displayName": p.display_name, "coins": p.coins,
            "progress": progress.of(p.progress), "bestDaily": p.best_daily, "runs": p.runs,
            "admin": security.is_admin(s, p.username),
            "suspended": not security.is_enabled(s, p.username) or is_benched(p),
            "flagged": bool(p.flagged), "scarf": p.scarf, "owned": lists.split(p.owned)}


def save_profile(s, username, body):
    """``POST /api/me/profile``: a new name and/or an owned scarf."""
    if body is None:
        raise Status(400, "Nothing to save")
    p = profile(s, username)
    name = body.get("displayName")
    if name is not None:
        p.display_name = display_name_of(name)
    scarf = body.get("scarf")
    if scarf:
        if not lists.contains(p.owned, scarf):
            raise Status(403, "You do not own that scarf")
        p.scarf = scarf
    return to_dto(s, p)


def is_benched(p):
    """Banned, or suspended until a moment still to come."""
    return bool(p.banned) or p.suspended_until > clock.wall()


def profile(s, username):
    p = s.get(Profile, username)
    if p is None:
        raise Status(404, "No such account")
    return p


def email(value):
    text = "" if value is None else value.strip()
    at = text.find("@")
    if at < 1 or at != text.rfind("@") or at > len(text) - 4 or text.find(".", at) < 0 or len(text) > 190:
        raise Status(400, "That is not an e-mail address")
    out = []
    for c in text:
        if c <= " " or c > "~":
            raise Status(400, "That is not an e-mail address")
        out.append(chr(ord(c) + 32) if "A" <= c <= "Z" else c)
    return "".join(out)


def password(value):
    if value is None or len(value) < 8:
        raise Status(400, "Choose a password of at least 8 characters")
    if len(value) > 200:
        raise Status(400, "That password is too long")


def display_name_of(value):
    name = required(value, 20, "your player name").strip()
    if len(name) < 3:
        raise Status(400, "A player name needs at least 3 characters")
    for c in name:
        if c < " ":
            raise Status(400, "That name has characters we cannot show")
    return name
