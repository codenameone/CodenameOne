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

"""``Conversations``: direct chats, groups and channels, who is in them, and
what each member may do."""
from sqlalchemy import delete, func, select

from parley import b64, clock, db, ids, text, web
from parley.chat import fanout, photos
from parley.domain import (BridgeLink, Conversation, ConversationPhoto, InviteLink, Membership, Profile)
from parley.live import live_hub
from parley.web import Status

DIRECT = "DIRECT"
GROUP = "GROUP"
CHANNEL = "CHANNEL"
OWNER = "OWNER"
ADMIN = "ADMIN"
MEMBER = "MEMBER"
BOT = "bot@parley.example"
MAX_MEMBERS = 256
INVITE_LIFE = 7 * 24 * 3600 * 1000
TIMERS = [0, 30, 300, 3600, 86400, 604800]


def list_(s, username):
    rows = s.scalars(select(Membership).where(Membership.username == username)).all()
    by_id = {}
    if rows:
        for c in s.scalars(select(Conversation).where(Conversation.id.in_([r.conversation_id for r in rows]))).all():
            by_id[c.id] = c
    out = []
    for m in rows:
        c = by_id.get(m.conversation_id)
        if c is not None:
            out.append(describe(s, c, m))
    return out


def get(s, username, id_):
    m = member(s, id_, username)
    return describe(s, conversation(s, id_), m)


def devices(s, username, id_):
    member(s, id_, username)
    from parley.domain import Device
    names = usernames(s, id_)
    rows = s.scalars(select(Device).where(Device.username.in_(names)).order_by(Device.id.asc())).all() if names else []
    return [{"username": d.username, "deviceId": d.id} for d in rows]


def usernames(s, id_):
    return list(s.scalars(select(Membership.username).where(Membership.conversation_id == id_)
                          .order_by(Membership.joined_at.asc(), Membership.username.asc())).all())


def member(s, id_, username):
    row = None if id_ is None else s.get(Membership, _mid(id_, username))
    if row is None:
        raise Status(404, "No such conversation")
    return row


def conversation(s, id_):
    row = None if id_ is None else s.get(Conversation, id_)
    if row is None:
        raise Status(404, "No such conversation")
    return row


def bridge(s, id_):
    link = s.scalars(select(BridgeLink).where(BridgeLink.conversation_id == id_)
                     .order_by(BridgeLink.created_at.asc(), BridgeLink.id.asc())).first()
    if link is not None:
        return link.network
    if s.get(Membership, _mid(id_, BOT)) is not None:
        return "BOT"
    return ""


def create(s, username, req):
    if req is None:
        raise Status(400, "Nothing to create")
    kind = text.one_of(web.string(req, "kind"), [DIRECT, GROUP, CHANNEL], DIRECT, "the kind of chat")
    wanted = []
    for each in (web.strings(req, "members") or []):
        if each is not None and each != username and each not in wanted:
            wanted.append(each)
    for each in wanted:
        if s.get(Profile, each) is None:
            raise Status(404, "No account " + each)
    now = clock.wall()
    if kind == DIRECT:
        if len(wanted) != 1:
            raise Status(400, "A direct chat is with one other person")
        key = " ".join(sorted([username, wanted[0]]))
        found = s.scalars(select(Conversation).where(Conversation.direct_key == key)).first()
        if found is not None:
            return describe(s, found, s.get(Membership, _mid(found.id, username)))
        row = Conversation(id=ids.next_id(), kind=DIRECT, title="", about="", direct_key=key, created_at=now,
                           last_activity_at=now, admins_only=0, has_photo=0, disappearing_seconds=0)
        s.add(row)
        s.flush()
        mine = _join(s, row.id, username, MEMBER, now)
        _join(s, row.id, wanted[0], MEMBER, now)
        s.flush()
        return describe(s, row, mine)
    if len(wanted) + 1 > MAX_MEMBERS:
        raise Status(400, "A group has at most %d members" % MAX_MEMBERS)
    title = text.required(web.string(req, "title"), 120, "the group's name")
    id_ = ids.next_id()
    row = Conversation(id=id_, kind=kind, title=title, about="", direct_key="#" + id_, created_at=now,
                       last_activity_at=now, admins_only=1 if kind == CHANNEL else 0, has_photo=0,
                       disappearing_seconds=0)
    s.add(row)
    s.flush()
    mine = _join(s, id_, username, OWNER, now)
    for each in wanted:
        _join(s, id_, each, MEMBER, now)
    s.flush()
    everyone = usernames(s, id_)
    fanout.notice(s, id_, everyone, '%s created "%s"' % (_name(s, username), title), 0, True)
    changed(s, id_, everyone)
    return describe(s, row, mine)


def edit(s, username, id_, req):
    if req is None:
        raise Status(400, "Nothing to change")
    db.hold(s, Conversation, id_)
    mine = member(s, id_, username)
    row = conversation(s, id_)
    is_group = row.kind != DIRECT
    if is_group and mine.role not in (ADMIN, OWNER):
        raise Status(403, "Only admins change the group")
    timer = web.number(req, "disappearingSeconds")
    if timer not in TIMERS:
        raise Status(400, "That is not a disappearing-message timer")
    who = _name(s, username)
    notices = []
    if is_group:
        title = text.required(web.string(req, "title"), 120, "the group's name")
        about = text.optional(web.string(req, "about"), 255, "the description")
        admins_only = 1 if web.boolean(req, "adminsOnly") else 0
        if title != row.title:
            notices.append('%s renamed the group to "%s"' % (who, title))
        if admins_only != row.admins_only:
            notices.append("Only admins can send messages now" if admins_only else "Everyone can send messages now")
        row.title = title
        row.about = about
        row.admins_only = admins_only
    if timer != row.disappearing_seconds:
        if timer == 0:
            notices.append("%s turned off disappearing messages" % who)
        else:
            notices.append("%s set messages to disappear after %s" % (who, _span(timer)))
    row.disappearing_seconds = timer
    s.flush()
    everyone = usernames(s, id_)
    for each in notices:
        fanout.notice(s, id_, everyone, each, 0, True)
    changed(s, id_, everyone)
    return describe(s, row, mine)


def _span(seconds):
    for unit, size in (("week", 604800), ("day", 86400), ("hour", 3600), ("minute", 60)):
        if seconds % size == 0 and seconds >= size:
            n = seconds // size
            return "%d %s%s" % (n, unit, "" if n == 1 else "s")
    return "%d second%s" % (seconds, "" if seconds == 1 else "s")


def flags(s, username, id_, req):
    mine = member(s, id_, username)
    if req is not None:
        mine.muted = 1 if web.boolean(req, "muted") else 0
        mine.archived = 1 if web.boolean(req, "archived") else 0
        mine.pinned = 1 if web.boolean(req, "pinned") else 0
    s.flush()
    return describe(s, conversation(s, id_), mine)


def add_member(s, username, id_, req):
    db.hold(s, Conversation, id_)
    mine = member(s, id_, username)
    row = _group(s, id_)
    _admin(mine, "Only admins add members")
    other = None if req is None else web.string(req, "username")
    if other is None or s.get(Profile, other) is None:
        raise Status(404, "No such account")
    if s.get(Membership, _mid(id_, other)) is not None:
        return describe(s, row, mine)
    if int(s.scalar(select(func.count()).select_from(Membership).where(Membership.conversation_id == id_))) >= MAX_MEMBERS:
        raise Status(409, "The group is full")
    _join(s, id_, other, ADMIN if web.string(req, "role") == ADMIN else MEMBER, clock.wall())
    s.flush()
    everyone = usernames(s, id_)
    fanout.notice(s, id_, everyone, "%s added %s" % (_name(s, username), _name(s, other)), 0, True)
    changed(s, id_, everyone)
    return describe(s, row, mine)


def set_role(s, username, id_, other, req):
    db.hold(s, Conversation, id_)
    mine = member(s, id_, username)
    row = _group(s, id_)
    _admin(mine, "Only admins change roles")
    target = member(s, id_, other)
    if target.role == OWNER:
        raise Status(409, "The owner's role cannot be changed")
    role = text.one_of(None if req is None else web.string(req, "role"), [ADMIN, MEMBER], MEMBER, "the role")
    if role != target.role:
        target.role = role
        s.flush()
        everyone = usernames(s, id_)
        fanout.notice(s, id_, everyone, "%s is now an admin" % _name(s, other) if role == ADMIN
                      else "%s is no longer an admin" % _name(s, other), 0, True)
        changed(s, id_, everyone)
    return describe(s, row, mine)


def remove_member(s, username, id_, other):
    db.hold(s, Conversation, id_)
    mine = member(s, id_, username)
    row = _group(s, id_)
    _admin(mine, "Only admins remove members")
    target = member(s, id_, other)
    if target.role == OWNER:
        raise Status(409, "The owner cannot be removed")
    before = usernames(s, id_)
    s.delete(target)
    s.flush()
    fanout.notice(s, id_, usernames(s, id_), "%s removed %s" % (_name(s, username), _name(s, other)), 0, True)
    changed(s, id_, before)
    return describe(s, row, mine)


def leave(s, username, id_):
    db.hold(s, Conversation, id_)
    mine = member(s, id_, username)
    row = _group(s, id_)
    out = describe(s, row, mine)
    before = usernames(s, id_)
    depart(s, mine, row)
    changed(s, id_, before)
    return out


def depart(s, mine, row):
    id_ = row.id
    username = mine.username
    was_owner = mine.role == OWNER
    s.delete(mine)
    s.flush()
    rest = s.scalars(select(Membership).where(Membership.conversation_id == id_)).all()
    if not rest:
        erase(s, id_)
        return
    if row.kind == DIRECT:
        names = [m.username for m in rest]
        erase(s, id_)
        changed(s, id_, names)
        return
    names = [m.username for m in rest]
    if was_owner:
        ranked = sorted(rest, key=lambda m: (0 if m.role == ADMIN else 1, m.joined_at))
        heir = ranked[0]
        heir.role = OWNER
        s.flush()
        fanout.notice(s, id_, names, "%s left; %s is the owner now" % (_name(s, username), _name(s, heir.username)),
                      0, True)
    else:
        fanout.notice(s, id_, names, "%s left" % _name(s, username), 0, True)


def erase(s, id_):
    s.execute(delete(InviteLink).where(InviteLink.conversation_id == id_))
    s.execute(delete(BridgeLink).where(BridgeLink.conversation_id == id_))
    s.execute(delete(Membership).where(Membership.conversation_id == id_))
    s.execute(delete(ConversationPhoto).where(ConversationPhoto.conversation_id == id_))
    s.execute(delete(Conversation).where(Conversation.id == id_))
    s.flush()
    s.expire_all()


def remove_from_all(s, username):
    """Takes an account out of every chat it is in, as if it left each."""
    for m in s.scalars(select(Membership).where(Membership.username == username)).all():
        row = s.get(Conversation, m.conversation_id)
        if row is not None:
            depart(s, m, row)
    s.execute(delete(Membership).where(Membership.username == username))
    s.flush()


# ------------------------------------------------------------ invites

def invite(s, username, id_):
    mine = member(s, id_, username)
    _group(s, id_)
    _admin(mine, "Only admins make invite links")
    now = clock.wall()
    row = InviteLink(code=ids.next_id(), conversation_id=id_, created_by=username, created_at=now,
                     expires_at=now + INVITE_LIFE)
    s.add(row)
    s.flush()
    return _invite_dto(s, row)


def preview(s, code):
    return _invite_dto(s, _link(s, code))


def join(s, username, code):
    link = _link(s, code)
    id_ = link.conversation_id
    db.hold(s, Conversation, id_)
    row = conversation(s, id_)
    mine = s.get(Membership, _mid(id_, username))
    if mine is not None:
        return describe(s, row, mine)
    if int(s.scalar(select(func.count()).select_from(Membership).where(Membership.conversation_id == id_))) >= MAX_MEMBERS:
        raise Status(409, "The group is full")
    mine = _join(s, id_, username, MEMBER, clock.wall())
    s.flush()
    everyone = usernames(s, id_)
    fanout.notice(s, id_, everyone, "%s joined using an invite link" % _name(s, username), 0, True)
    changed(s, id_, everyone)
    return describe(s, row, mine)


def _link(s, code):
    row = None if code is None else s.get(InviteLink, code)
    if row is None or (row.expires_at > 0 and row.expires_at < clock.wall()):
        raise Status(404, "That invite link does not work any more")
    return row


def _invite_dto(s, link):
    row = conversation(s, link.conversation_id)
    count = int(s.scalar(select(func.count()).select_from(Membership)
                         .where(Membership.conversation_id == link.conversation_id)))
    return {"code": link.code, "conversationId": link.conversation_id, "title": row.title, "members": count,
            "expiresAt": link.expires_at}


# ------------------------------------------------------------ photos

def save_photo(s, username, id_, photo):
    mine = member(s, id_, username)
    _admin(mine, "Only admins change the photo")
    row = _group(s, id_)
    data = photos.image(photo)
    content_type = web.string(photo, "contentType")
    held = s.get(ConversationPhoto, id_)
    if held is None:
        s.add(ConversationPhoto(conversation_id=id_, content_type=content_type, updated_at=clock.wall(), data=data))
    else:
        held.content_type = content_type
        held.updated_at = clock.wall()
        held.data = data
    row.has_photo = 1
    s.flush()
    changed(s, id_, usernames(s, id_))
    return describe(s, row, mine)


def photo(s, username, id_):
    member(s, id_, username)
    row = s.get(ConversationPhoto, id_)
    if row is None:
        raise Status(404, "No photo")
    return {"contentType": row.content_type, "data": b64.encode(row.data)}


# ------------------------------------------------------------ helpers

def announce(s, id_, text_):
    names = usernames(s, id_)
    fanout.notice(s, id_, names, text_, 0, True)
    changed(s, id_, names)


def changed(s, id_, to):
    """Tells the connected devices of ``to`` that a conversation changed."""
    names = list(to)
    web.after_commit(s, lambda s2: live_hub.to_users(names, {"type": "conversation", "id": id_}))


def describe(s, row, mine):
    rows = s.scalars(select(Membership).where(Membership.conversation_id == row.id)
                     .order_by(Membership.joined_at.asc(), Membership.username.asc())).all()
    names = {}
    if rows:
        for p in s.scalars(select(Profile).where(Profile.username.in_([m.username for m in rows]))).all():
            names[p.username] = p.display_name
    members = [{"username": m.username, "displayName": names.get(m.username) or m.username, "role": m.role}
               for m in rows]
    title = row.title
    if row.kind == DIRECT:
        for m in members:
            if m["username"] != mine.username:
                title = m["displayName"]
                break
    return {"id": row.id, "kind": row.kind, "title": title, "about": row.about, "members": members,
            "myRole": mine.role, "muted": bool(mine.muted), "archived": bool(mine.archived),
            "pinned": bool(mine.pinned), "disappearingSeconds": row.disappearing_seconds,
            "adminsOnly": bool(row.admins_only), "bridge": bridge(s, row.id), "lastActivityAt": row.last_activity_at,
            "hasPhoto": bool(row.has_photo)}


def touched(s, id_, at):
    row = s.get(Conversation, id_)
    if row is not None and at > row.last_activity_at:
        row.last_activity_at = at


def _join(s, id_, username, role, now):
    row = Membership(id=_mid(id_, username), conversation_id=id_, username=username, role=role, muted=0, archived=0,
                     pinned=0, joined_at=now)
    s.add(row)
    return row


def _mid(id_, username):
    return ids.sha256(id_ + "/" + username)


def _admin(mine, message):
    if mine.role not in (ADMIN, OWNER):
        raise Status(403, message)


def _group(s, id_):
    row = conversation(s, id_)
    if row.kind == DIRECT:
        raise Status(400, "That is a direct chat, not a group")
    return row


def _name(s, username):
    p = s.get(Profile, username)
    return username if p is None else p.display_name
