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
"""``Crews``: small groups of friends with their own leaderboard. A crew is
joined by its code, which is also its share link."""
import secrets

from sqlalchemy import select

from dash import clock
from dash.domain import Crew, CrewMember, Profile
from dash.push import game_pushes
from dash.web import Status

MAX_MEMBERS = 30
MAX_CREWS = 5


def _members(s, code, limit):
    return list(s.scalars(select(CrewMember).where(CrewMember.code == code)
                          .order_by(CrewMember.joined_at.asc()).limit(limit)).all())


def crews_of(s, username, limit):
    """``CrewMemberRepository.crewsOf``: the memberships of a player, oldest
    first."""
    return list(s.scalars(select(CrewMember).where(CrewMember.username == username)
                          .order_by(CrewMember.joined_at.asc()).limit(limit)).all())


def members_of(s, code, limit):
    return _members(s, code, limit)


def call_to_race(s, host, host_name, code, party):
    """The host opened a party for their crew: every other member hears
    about it. Only a member may call their crew, so a crew code alone cannot
    be used to push strangers."""
    c = s.get(Crew, code) if code else None
    if c is None or s.get(CrewMember, code + "|" + host) is None:
        return
    for m in _members(s, code, MAX_MEMBERS):
        if m.username != host:
            game_pushes.crew_racing(s, m.username, host_name, c.name, party)


def of(s, username):
    out = []
    for m in crews_of(s, username, MAX_CREWS):
        c = s.get(Crew, m.code)
        if c is not None:
            out.append(_view(s, c))
    return out


def create(s, username, name):
    n = "" if name is None else name.strip()
    if len(n) < 2 or len(n) > 40:
        raise Status(400, "A crew name is 2 to 40 characters")
    if len(crews_of(s, username, MAX_CREWS)) >= MAX_CREWS:
        raise Status(409, "You are in %d crews already" % MAX_CREWS)
    c = Crew(code=secrets.token_hex(4).upper(), name=n, owner=username, members=0, created_at=clock.wall())
    s.add(c)
    s.flush()
    return join(s, username, c.code)


def join(s, username, code):
    c = s.get(Crew, code) if code else None
    if c is None:
        raise Status(404, "No crew has that code")
    id = code + "|" + username
    if s.get(CrewMember, id) is None:
        if c.members >= MAX_MEMBERS:
            raise Status(409, "That crew is full")
        if len(crews_of(s, username, MAX_CREWS)) >= MAX_CREWS:
            raise Status(409, "You are in %d crews already" % MAX_CREWS)
        s.add(CrewMember(id=id, code=code, username=username, joined_at=clock.wall()))
        c.members = c.members + 1
        s.flush()
    return _view(s, c)


def leave(s, username, code):
    c = s.get(Crew, code) if code else None
    m = s.get(CrewMember, code + "|" + username) if c is not None else None
    if m is None:
        raise Status(404, "You are not in that crew")
    s.delete(m)
    c.members = max(0, c.members - 1)
    s.flush()
    return _view(s, c)


def _view(s, c):
    """``CrewDto``."""
    usernames = []
    names = []
    for m in _members(s, c.code, MAX_MEMBERS):
        p = s.get(Profile, m.username)
        usernames.append(m.username)
        names.append(m.username if p is None else p.display_name)
    return {"code": c.code, "name": c.name, "owner": c.owner, "members": usernames, "names": names}
