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
"""``Social``: following, requests, groups and notifications."""
from sqlalchemy import delete, func, or_, select, update

from plaza import clock, ids
from plaza.account import accounts
from plaza.domain import (Follow, GroupMember, InboxEntry, Notification, Post, Preference, Profile,
                          SocialGroup)
from plaza.feed import access
from plaza.network import network
from plaza.social import notices
from plaza.web import Status

PENDING = "PENDING"
LAST = "g"
BACKFILL = 20
MAX_LIST = 200
MAX_SEARCH = 20


def person(s, viewer, staff, username):
    profile = s.get(Profile, "" if username is None else username)
    if profile is None or (not staff and _suspended(s, username)):
        raise Status(404, "No such person")
    return _card(s, profile, viewer)


def follow(s, me, target):
    cfg = network.current(s)
    if cfg["relationship"] == "OPEN":
        raise Status(409, "This network has no following")
    if me == target:
        raise Status(400, "You cannot follow yourself")
    profile = s.get(Profile, target)
    if profile is None or _suspended(s, target):
        raise Status(404, "No such person")
    mine = s.get(Follow, follow_key(me, target))
    if mine is not None:
        return _card(s, profile, me)
    theirs = s.get(Follow, follow_key(target, me))
    friend = cfg["relationship"] == "FRIEND"
    if friend and theirs is not None and theirs.state == PENDING:
        accept(s, me, target)
        return _card(s, profile, me)
    is_open = not friend and not _private_account(s, target)
    s.add(Follow(id=follow_key(me, target), follower=me, followee=target,
                 state=access.ACCEPTED if is_open else PENDING, created_at=clock.wall()))
    s.flush()
    if is_open:
        _backfill(s, cfg, me, target)
        notices.add(s, target, "follow", me, "", "started following you")
    else:
        notices.add(s, target, "request", me, "", "asked to follow you")
    return _card(s, profile, me)


def follow_key(follower, followee):
    return follower + ":" + followee


def unfollow(s, me, target):
    cfg = network.current(s)
    profile = s.get(Profile, target)
    if profile is None:
        raise Status(404, "No such person")
    row = s.get(Follow, follow_key(me, target))
    if row is not None:
        s.delete(row)
        s.flush()
    s.execute(delete(InboxEntry).where(InboxEntry.username == me, InboxEntry.author == target))
    if cfg["relationship"] == "FRIEND":
        back = s.get(Follow, follow_key(target, me))
        if back is not None:
            s.delete(back)
            s.flush()
        s.execute(delete(InboxEntry).where(InboxEntry.username == target, InboxEntry.author == me))
    return _card(s, profile, me)


def accept(s, me, requester):
    cfg = network.current(s)
    asked = s.get(Follow, follow_key(requester, me))
    profile = s.get(Profile, requester)
    if asked is None or asked.state != PENDING or profile is None:
        raise Status(404, "No such request")
    asked.state = access.ACCEPTED
    s.flush()
    friend = cfg["relationship"] == "FRIEND"
    if friend:
        back = s.get(Follow, follow_key(me, requester))
        if back is None:
            s.add(Follow(id=follow_key(me, requester), follower=me, followee=requester,
                         state=access.ACCEPTED, created_at=clock.wall()))
            s.flush()
        elif back.state != access.ACCEPTED:
            back.state = access.ACCEPTED
            s.flush()
    _backfill(s, cfg, requester, me)
    if friend:
        _backfill(s, cfg, me, requester)
    notices.add(s, requester, "follow", me, "", "accepted your request")
    return _card(s, profile, me)


def decline(s, me, requester):
    asked = s.get(Follow, follow_key(requester, me))
    profile = s.get(Profile, requester)
    if asked is None or asked.state != PENDING or profile is None:
        raise Status(404, "No such request")
    s.delete(asked)
    s.flush()
    return _card(s, profile, me)


def requests(s, me):
    rows = list(s.scalars(select(Follow).where(Follow.followee == me, Follow.state == PENDING)))
    rows.sort(key=lambda r: r.created_at, reverse=True)
    names = [r.follower for r in rows[:MAX_LIST]]
    return _cards(s, names, me)


def followers(s, viewer, staff, username):
    if not _may_list(s, viewer, staff, username):
        return []
    rows = s.scalars(select(Follow).where(Follow.followee == username, Follow.state == access.ACCEPTED)
                     .order_by(Follow.created_at.desc()).limit(200))
    return _cards(s, [r.follower for r in rows], viewer)


def following(s, viewer, staff, username):
    if not _may_list(s, viewer, staff, username):
        return []
    rows = s.scalars(select(Follow).where(Follow.follower == username, Follow.state == access.ACCEPTED)
                     .order_by(Follow.created_at.desc()).limit(200))
    return _cards(s, [r.followee for r in rows], viewer)


def search(s, viewer, q):
    needle = _wildcard_free(text_fold("" if q is None else q.strip()))
    out = []
    if len(needle) == 0:
        return out
    prefix = needle + "%"
    found = s.scalars(select(Profile).where(or_(Profile.search_name.like(prefix), Profile.username.like(prefix)))
                      .order_by(Profile.username.asc()).limit(40))
    for profile in found:
        if len(out) >= MAX_SEARCH:
            break
        if not _suspended(s, profile.username):
            out.append(_card(s, profile, viewer))
    return out


def text_fold(value):
    return "".join(chr(ord(c) + 32) if "A" <= c <= "Z" else c for c in value)


def _wildcard_free(q):
    return "".join(c for c in q if c not in "%_![")


def _may_list(s, viewer, staff, username):
    if s.get(Profile, "" if username is None else username) is None:
        raise Status(404, "No such person")
    if staff or viewer == username or not _private_account(s, username):
        return True
    row = None if len(viewer) == 0 else s.get(Follow, follow_key(viewer, username))
    return row is not None and row.state == access.ACCEPTED


def _suspended(s, username):
    return not accounts.exists(s, username) or accounts.describe(s, username)["suspended"]


def _private_account(s, username):
    row = s.get(Preference, username)
    return row is not None and bool(row.private_account)


def _cards(s, names, viewer):
    out = []
    if not names:
        return out
    by_name = {p.username: p for p in s.scalars(select(Profile).where(Profile.username.in_(list(set(names)))))}
    for name in names:
        profile = by_name.get(name)
        if profile is not None:
            out.append(_card(s, profile, viewer))
    return out


def _card(s, p, viewer):
    name = p.username
    relation = "NONE"
    if viewer == name:
        relation = "SELF"
    elif len(viewer) > 0:
        mine = s.get(Follow, follow_key(viewer, name))
        theirs = s.get(Follow, follow_key(name, viewer))
        mine_ok = mine is not None and mine.state == access.ACCEPTED
        theirs_ok = theirs is not None and theirs.state == access.ACCEPTED
        if mine_ok and theirs_ok:
            relation = "FRIENDS"
        elif mine_ok:
            relation = "FOLLOWING"
        elif mine is not None:
            relation = "REQUESTED"
        elif theirs is not None and theirs.state == PENDING:
            relation = "INCOMING"
    return {"username": name, "displayName": p.display_name, "bio": p.bio, "avatar": p.avatar,
            "website": p.website,
            "posts": s.scalar(select(func.count()).select_from(Post).where(Post.author == name, Post.state == access.LIVE)),
            "followers": _count(s, Follow.followee == name),
            "following": _count(s, Follow.follower == name),
            "relation": relation, "privateAccount": _private_account(s, name)}


def _count(s, who):
    return s.scalar(select(func.count()).select_from(Follow).where(who, Follow.state == access.ACCEPTED))


def _backfill(s, cfg, follower, followee):
    if _count(s, Follow.followee == followee) > cfg["celebrityThreshold"]:
        return
    reader = access.reader(s, follower, False)
    rows = s.scalars(select(Post).where(Post.author == followee, Post.state == access.LIVE, Post.id < LAST)
                     .order_by(Post.id.desc()).limit(50))
    added = 0
    for post in list(rows):
        if added >= BACKFILL:
            break
        if len(post.group_id) > 0 or not reader.can_see(post):
            continue
        added += 1
        key = follower + ":" + post.id
        if s.get(InboxEntry, key) is None:
            s.add(InboxEntry(id=key, username=follower, post_id=post.id, author=followee, created_at=post.created_at))
            s.flush()


# -- groups

def _groups_on(s):
    if not network.current(s)["groups"]:
        raise Status(404, "This network has no groups")


def groups(s, viewer):
    _groups_on(s)
    rows = s.scalars(select(SocialGroup).where(SocialGroup.id < LAST).order_by(SocialGroup.id.desc()).limit(50))
    return [_group(s, r, viewer) for r in list(rows)]


def create_group(s, me, name, description):
    _groups_on(s)
    return make_group(s, me, name, description)


def make_group(s, me, name, description):
    title = "" if name is None else name.strip()
    about = "" if description is None else description.strip()
    if len(title) < 2 or len(title) > 100:
        raise Status(422, "A name of 2 to 100 characters")
    if len(about) > 500:
        raise Status(422, "A description of at most 500 characters")
    recent = s.scalars(select(SocialGroup).where(SocialGroup.id < LAST).order_by(SocialGroup.id.desc()).limit(50))
    for g in list(recent):
        if g.name.lower() == title.lower():
            raise Status(409, "A group with that name exists")
    row = SocialGroup(id=ids.next_id(), name=title, description=about, created_by=me, created_at=clock.wall(),
                      members=0)
    s.add(row)
    s.flush()
    enter(s, row.id, me)
    return _group(s, row, me)


def join(s, me, id_):
    _groups_on(s)
    row = _known(s, id_)
    enter(s, row.id, me)
    return _group(s, row, me)


def leave(s, me, id_):
    _groups_on(s)
    row = _known(s, id_)
    member = s.get(GroupMember, row.id + ":" + me)
    if member is not None:
        s.delete(member)
        s.flush()
        _add_members(s, row.id, -1)
    return _group(s, row, me)


def enter(s, group_id, username):
    key = group_id + ":" + username
    if s.get(GroupMember, key) is not None:
        return False
    s.add(GroupMember(id=key, group_id=group_id, username=username, created_at=clock.wall()))
    s.flush()
    _add_members(s, group_id, 1)
    return True


def _add_members(s, group_id, delta):
    s.execute(update(SocialGroup).where(SocialGroup.id == group_id).values(members=SocialGroup.members + delta))
    s.expire_all()


def _known(s, id_):
    row = s.get(SocialGroup, "" if id_ is None else id_)
    if row is None:
        raise Status(404, "No such group")
    return row


def _group(s, row, viewer):
    joined = len(viewer) > 0 and s.get(GroupMember, row.id + ":" + viewer) is not None
    members = s.scalar(select(func.count()).select_from(GroupMember).where(GroupMember.group_id == row.id))
    return {"id": row.id, "name": row.name, "description": row.description, "members": members, "joined": joined}


# -- notifications

def notifications(s, me):
    rows = list(s.scalars(select(Notification).where(Notification.username == me, Notification.id < LAST)
                          .order_by(Notification.id.desc()).limit(50)))
    actors = []
    for r in rows:
        if len(r.actor) > 0 and r.actor not in actors:
            actors.append(r.actor)
    names = {}
    if actors:
        for p in s.scalars(select(Profile).where(Profile.username.in_(actors))):
            names[p.username] = p.display_name
    out = []
    for n in rows:
        shown = names.get(n.actor)
        out.append({"id": n.id, "kind": n.kind, "actor": n.actor, "actorName": n.actor if shown is None else shown,
                    "postId": n.post_id, "text": n.body, "createdAt": n.created_at, "read": bool(n.seen)})
    return out


def mark_read(s, me):
    s.execute(update(Notification).where(Notification.username == me, Notification.seen == 0).values(seen=1))
    s.expire_all()
    return {"count": 0}
