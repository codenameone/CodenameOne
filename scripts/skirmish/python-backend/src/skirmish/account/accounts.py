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
"""``Accounts``: the sign-in record (``security``'s ``Account``) plus the
``Profile`` row that holds everything the game knows."""
from sqlalchemy import update

from skirmish import clock, ids, security
from skirmish import rules
from skirmish.account import lists
from skirmish.domain import Profile
from skirmish.shop import catalog
from skirmish.text import required
from skirmish.web import Status, string

START_COINS = 100
START_GEMS = 20


def register(s, body):
    """``POST /api/account/register``: the new player's PlayerDto."""
    if body is None:
        raise Status(400, "Nothing to register")
    username = email(string(body, "email"))
    secret = string(body, "password")
    password(secret)
    name = display_name(string(body, "displayName"))
    if security.user_exists(s, username):
        raise Status(409, "That e-mail already has an account")
    create(s, username, secret, name, False)
    s.flush()
    return describe(s, username)


def create(s, username, password_value, name, admin):
    security.create_user(s, username, password_value, [ids.PLAYER, ids.ADMIN] if admin else [ids.PLAYER])
    now = clock.wall()
    s.add(Profile(username=username, display_name=name, trophies=0, wins=0, losses=0, draws=0,
                  coins=START_COINS, gems=START_GEMS, deck=lists.join(rules.starter_deck()),
                  owned=catalog.DEFAULT_ARENA + "," + catalog.DEFAULT_EMOTES, arena=catalog.DEFAULT_ARENA,
                  flagged=0, muted=0, suspended_until=0, banned=0, created_at=now, last_seen=now, ad_day=0,
                  ad_count=0, left_streak=0))
    s.flush()


def exists(s, username):
    return security.user_exists(s, username)


def describe(s, username):
    p = s.get(Profile, username)
    if p is None or not security.user_exists(s, username):
        raise Status(404, "No such account")
    return to_dto(s, p)


def to_dto(s, p):
    """``PlayerDto``, its keys in the record's order."""
    return {"username": p.username, "displayName": p.display_name, "trophies": p.trophies, "wins": p.wins,
            "losses": p.losses, "draws": p.draws, "coins": p.coins, "gems": p.gems,
            "admin": is_admin(s, p.username), "suspended": not security.is_enabled(s, p.username),
            "muted": p.muted != 0, "flagged": p.flagged != 0, "deck": lists.split(p.deck),
            "owned": lists.split(p.owned), "arena": p.arena}


def rename(s, username, value):
    p = profile(s, username)
    p.display_name = display_name(value)
    return to_dto(s, p)


def set_enabled(s, username, enabled):
    """Enables or disables sign-in. A disabled account's tokens stop working
    on its next request."""
    security.set_enabled(s, username, enabled)


def is_enabled(s, username):
    return security.is_enabled(s, username)


def is_admin(s, username):
    return ids.ADMIN in security.roles_of(s, username)


def profile(s, username):
    p = s.get(Profile, username)
    if p is None:
        raise Status(404, "No such account")
    return p


def hold(s, username):
    """``ProfileRepository.hold``: locks the profile row for the rest of the
    transaction with an update that changes nothing, as the Java repository
    does; 404 when there is no such row."""
    done = s.execute(update(Profile).where(Profile.username == username)
                     .values(created_at=Profile.created_at))
    if done.rowcount == 0:
        raise Status(404, "No such account")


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


def display_name(value):
    """A player name: 3 to 20 characters, shown to opponents, so control
    characters and leading or trailing spaces are refused."""
    name = required(value, 20, "your player name").strip()
    if len(name) < 3:
        raise Status(400, "A player name needs at least 3 characters")
    for c in name:
        if c < " ":
            raise Status(400, "That name has characters we cannot show")
    return name
