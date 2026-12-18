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

"""``Contacts``: finding people, blocking them, reporting them, and what each
person lets others see of them."""
from sqlalchemy import select

from parley import b64, clock, ids, text, web
from parley.chat import messages, photos
from parley.domain import ContactBlock, Membership, Preference, Profile, ProfilePhoto, Report
from parley.live import live_hub
from parley.web import Status

EVERYONE = "everyone"
CONTACTS = "contacts"
NOBODY = "nobody"


def search(s, viewer, query):
    value = "" if query is None else query.strip()
    if len(value) < 3:
        return []
    if len(value) > 120 or "%" in value or "_" in value:
        raise Status(400, "Search for a name or an e-mail")
    prefix = value + "%"
    found = s.scalars(select(Profile).where((Profile.display_name.like(prefix)) | (Profile.username.like(prefix)))
                      .order_by(Profile.display_name.asc(), Profile.username.asc()).limit(21)).all()
    peers_ = _peers(s, viewer)
    out = []
    for each in found:
        if len(out) >= 20:
            break
        if each.username != viewer:
            out.append(_view(s, viewer, each, peers_))
    return out


def contact(s, viewer, username):
    profile = None if username is None else s.get(Profile, username)
    if profile is None:
        raise Status(404, "No such account")
    return _view(s, viewer, profile, _peers(s, viewer))


# ------------------------------------------------------------ blocks

def blocked(s, viewer):
    rows = s.scalars(select(ContactBlock).where(ContactBlock.blocker == viewer)).all()
    peers_ = _peers(s, viewer)
    out = []
    for row in rows:
        profile = s.get(Profile, row.blocked)
        if profile is not None:
            out.append(_view(s, viewer, profile, peers_))
    return out


def block(s, viewer, username):
    profile = None if username is None else s.get(Profile, username)
    if profile is None or username == viewer:
        raise Status(404, "No such account")
    id_ = messages.block_id(viewer, username)
    if s.get(ContactBlock, id_) is None:
        s.add(ContactBlock(id=id_, blocker=viewer, blocked=username, created_at=clock.wall()))
        s.flush()
    return _view(s, viewer, profile, _peers(s, viewer))


def unblock(s, viewer, username):
    profile = None if username is None else s.get(Profile, username)
    if profile is None:
        raise Status(404, "No such account")
    row = s.get(ContactBlock, messages.block_id(viewer, username))
    if row is not None:
        s.delete(row)
        s.flush()
    return _view(s, viewer, profile, _peers(s, viewer))


# ------------------------------------------------------------ reports

def report(s, reporter, ask):
    subject = None if ask is None else web.string(ask, "username")
    if subject is None or s.get(Profile, subject) is None:
        raise Status(404, "No such account")
    if subject == reporter:
        raise Status(400, "You cannot report yourself")
    row = Report(id=ids.next_id(), reporter=reporter, subject=subject,
                 conversation_id=text.optional(web.string(ask, "conversationId"), 32, "the conversation"),
                 reason=text.required(web.string(ask, "reason"), 255, "why you are reporting them"),
                 evidence=text.optional(web.string(ask, "evidence"), 4000, "the messages you attach"),
                 created_at=clock.wall(), status="OPEN", resolved_by="", outcome="")
    s.add(row)
    s.flush()
    live_hub.to_admins({"type": "admin", "what": "report"})
    return to_dto(row)


def to_dto(row):
    return {"id": row.id, "reporter": row.reporter, "subject": row.subject, "conversationId": row.conversation_id,
            "reason": row.reason, "evidence": row.evidence, "createdAt": row.created_at, "status": row.status}


def _peers(s, username):
    mine = select(Membership.conversation_id).where(Membership.username == username)
    return list(s.scalars(select(Membership.username).where(Membership.username != username)
                          .where(Membership.conversation_id.in_(mine)).distinct()).all())


# ------------------------------------------------------------ photos

def save_photo(s, username, photo):
    data = photos.image(photo)
    profile = s.get(Profile, username)
    if profile is None:
        raise Status(404, "No such account")
    content_type = web.string(photo, "contentType")
    row = s.get(ProfilePhoto, username)
    if row is None:
        s.add(ProfilePhoto(username=username, content_type=content_type, updated_at=clock.wall(), data=data))
    else:
        row.content_type = content_type
        row.updated_at = clock.wall()
        row.data = data
    profile.has_photo = 1
    s.flush()


def photo(s, viewer, username):
    profile = None if username is None else s.get(Profile, username)
    row = None if profile is None else s.get(ProfilePhoto, username)
    if row is None or (viewer != username and not _allowed(s, viewer, profile, _photo_setting(s, username),
                                                           _peers(s, viewer))):
        raise Status(404, "No photo")
    return {"contentType": row.content_type, "data": b64.encode(row.data)}


# ------------------------------------------------------------ privacy

def _view(s, viewer, profile, peers_):
    username = profile.username
    theirs = s.get(Preference, username)
    mine = s.get(Preference, viewer)
    last_seen = 0
    reciprocal = mine is None or mine.last_seen != NOBODY
    if reciprocal and _allowed(s, viewer, profile, EVERYONE if theirs is None else theirs.last_seen, peers_):
        last_seen = -1 if live_hub.online(username) else profile.last_seen_at
    shown = bool(profile.has_photo) and _allowed(s, viewer, profile, _photo_setting(s, username), peers_)
    return {"username": username, "displayName": profile.display_name, "about": profile.about, "hasPhoto": shown,
            "lastSeenAt": last_seen, "blocked": s.get(ContactBlock, messages.block_id(viewer, username)) is not None}


def _photo_setting(s, username):
    theirs = s.get(Preference, username)
    return EVERYONE if theirs is None else theirs.profile_photo


def _allowed(s, viewer, owner, setting, peers_):
    if s.get(ContactBlock, messages.block_id(owner.username, viewer)) is not None:
        return False
    if setting == NOBODY:
        return False
    return setting != CONTACTS or owner.username in peers_
