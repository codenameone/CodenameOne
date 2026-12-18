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
"""``Community``: course questions and answers, live sessions and their
seats, purchases (courses, seats, Pro and tips) and the wallet.

Payments are simulated, as in the Java server: ``method`` ``declined``
answers 402 the way a refused card would, anything else is taken. A creator
keeps ``CREATOR_SHARE`` percent of a sale and all of a tip.
"""
from sqlalchemy import func, select

from lingo import clock, ids
from lingo.domain import Comment, Course, LiveSession, Profile, Receipt, Seat
from lingo.learn import learning
from lingo.text import required
from lingo.web import Status

CREATOR_SHARE = 70
PRO_CENTS = 999
WEEK = 7 * 24 * 60 * 60 * 1000
MAX_THREAD = 500


def comments(s, course_id):
    c = _published(s, course_id)
    newest = s.scalars(select(Comment).where(Comment.course_id == c.id)
                       .order_by(Comment.created_at.desc(), Comment.id.desc()).limit(MAX_THREAD)).all()
    return [_comment_dto(s, newest[i], c) for i in range(len(newest) - 1, -1, -1)]


def comment(s, username, course_id, draft):
    c = _published(s, course_id)
    text = required(None if draft is None else draft.get("text"), 2000, "A comment")
    parent = draft.get("parentId") or ""
    if len(parent) > 0:
        above = s.get(Comment, parent)
        if above is None or above.course_id != c.id:
            raise Status(404, "No such question")
        if len(above.parent_id) > 0:
            parent = above.parent_id
    row = Comment(id=ids.next_id(), course_id=c.id, parent_id=parent, author=username, text=text,
                  created_at=clock.wall())
    s.add(row)
    s.flush()
    return _comment_dto(s, row, c)


def _comment_dto(s, row, c):
    # CommentDto(id, courseId, parentId, author, authorName, text, createdAt, creator)
    return {"id": row.id, "courseId": row.course_id, "parentId": row.parent_id, "author": row.author,
            "authorName": _name(s, row.author), "text": row.text, "createdAt": row.created_at,
            "creator": row.author == c.creator}


def _published(s, course_id):
    c = None if course_id is None else s.get(Course, course_id)
    if c is None or not c.published:
        raise Status(404, "No such course")
    return c


def sessions(s, username):
    rows = s.scalars(select(LiveSession).where(LiveSession.state != "ended")
                     .order_by(LiveSession.starts_at.asc())).all()
    return [dto(s, row, username) for row in rows]


def join(s, username, session_id):
    live = session(s, session_id)
    if live.state == "ended":
        raise Status(409, "That session has ended")
    if live.host == username or seated(s, session_id, username):
        return dto(s, live, username)
    if live.price_cents > 0 and not _bought(s, username, "live", session_id):
        raise Status(402, "Buy a seat to join")
    if _seats_taken(s, session_id) >= live.seats:
        raise Status(409, "That session is full")
    s.add(Seat(id=ids.sha256(session_id + "|" + username), session_id=session_id, username=username,
               joined_at=clock.wall()))
    s.flush()
    return dto(s, live, username)


def session(s, session_id):
    live = None if session_id is None else s.get(LiveSession, session_id)
    if live is None:
        raise Status(404, "No such session")
    return live


def _seats(s, session_id):
    return s.scalars(select(Seat).where(Seat.session_id == session_id)).all()


def _seats_taken(s, session_id):
    return int(s.scalar(select(func.count(Seat.id)).where(Seat.session_id == session_id)) or 0)


def seated(s, session_id, username):
    for seat in _seats(s, session_id):
        if seat.username == username:
            return True
    return False


def members(s, session_id):
    out = []
    live = None if not session_id else s.get(LiveSession, session_id)
    if live is None:
        return out
    out.append(live.host)
    for seat in _seats(s, session_id):
        out.append(seat.username)
    return out


def dto(s, live, username):
    # LiveSessionDto(id, title, language, level, host, hostName, startsAt, minutes, priceCents, seats, booked,
    # state, joined, mine)
    return {"id": live.id, "title": live.title, "language": live.language, "level": live.level, "host": live.host,
            "hostName": _name(s, live.host), "startsAt": live.starts_at, "minutes": live.minutes,
            "priceCents": live.price_cents, "seats": live.seats, "booked": _seats_taken(s, live.id),
            "state": live.state, "joined": seated(s, live.id, username), "mine": live.host == username}


def _bought(s, username, kind, target):
    return s.scalar(select(Receipt.id).where(Receipt.username == username, Receipt.kind == kind,
                                             Receipt.target_id == target).limit(1)) is not None


def purchase(s, username, wanted):
    if wanted is None or wanted.get("kind") is None:
        raise Status(400, "Say what to buy")
    if wanted.get("method") == "declined":
        raise Status(402, "The card was declined")
    kind = wanted.get("kind")
    target = wanted.get("targetId") or ""
    if kind == "course":
        c = _published(s, target)
        if learning.owns(s, username, c):
            raise Status(409, "You already have this course")
        amount = c.price_cents
        creator = c.creator
        description = c.title
    elif kind == "live":
        live = session(s, target)
        if live.host == username or _bought(s, username, kind, target):
            raise Status(409, "You already have a seat")
        amount = live.price_cents
        creator = live.host
        description = "Live: " + live.title
    elif kind == "pro":
        mine = learning.stats_row(s, username, True)
        if mine.pro:
            raise Status(409, "You already have Pro")
        mine.pro = 1
        amount = PRO_CENTS
        creator = ""
        description = "Lingo Pro"
    elif kind == "tip":
        c = _published(s, target)
        if len(c.creator) == 0 or c.creator == username:
            raise Status(400, "This course takes no tips")
        given = wanted.get("amountCents")
        amount = int(given) if isinstance(given, (int, float)) and not isinstance(given, bool) else 0
        if amount < 100 or amount > 10000:
            raise Status(400, "A tip is between 1 and 100")
        creator = c.creator
        description = "Tip for " + _name(s, creator)
    else:
        raise Status(400, "Nothing to buy called " + str(kind))
    if amount <= 0:
        raise Status(400, "That is free")
    share = 0 if len(creator) == 0 else amount if kind == "tip" else amount * CREATOR_SHARE // 100
    row = Receipt(id=ids.next_id(), username=username, kind=kind, target_id=target, description=description,
                  amount_cents=amount, creator=creator, creator_share_cents=share, created_at=clock.wall())
    s.add(row)
    s.flush()
    learning.unlock(s, username, learning.stats_row(s, username, True))
    return receipt_dto(row)


def wallet(s, username):
    bought = [receipt_dto(r) for r in s.scalars(select(Receipt).where(Receipt.username == username)
                                                .order_by(Receipt.created_at.desc())).all()]
    sold = []
    earned = 0
    pending = 0
    week_ago = clock.wall() - WEEK
    for r in s.scalars(select(Receipt).where(Receipt.creator == username).order_by(Receipt.created_at.desc())).all():
        sold.append(receipt_dto(r))
        earned += r.creator_share_cents
        if r.created_at > week_ago:
            pending += r.creator_share_cents
    # WalletDto(pro, earningsCents, pendingCents, receipts, sales)
    return {"pro": bool(learning.current_stats(s, username).pro), "earningsCents": earned, "pendingCents": pending,
            "receipts": bought, "sales": sold}


def receipt_dto(r):
    # ReceiptDto(id, kind, description, amountCents, creatorShareCents, createdAt)
    return {"id": r.id, "kind": r.kind, "description": r.description, "amountCents": r.amount_cents,
            "creatorShareCents": r.creator_share_cents, "createdAt": r.created_at}


def _name(s, username):
    p = None if username is None else s.get(Profile, username)
    return "Lingo" if p is None else p.display_name
