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
"""``ReportQueue``: what members reported, grouped by target, and what a
moderator does about it."""
from sqlalchemy import select, update

from plaza import web
from plaza.account import moderation
from plaza.domain import ContentReport, Post, PostComment
from plaza.feed import access, posts
from plaza.social import notices
from plaza.web import Status

OPEN = "OPEN"
CLOSED = "CLOSED"
LAST = "g"
PREVIEW = 140
MAX_REPORTS = 2000


def queue(s):
    open_rows = []
    before = LAST
    while len(open_rows) < MAX_REPORTS:
        page = list(s.scalars(select(ContentReport).where(ContentReport.state == OPEN, ContentReport.id < before)
                              .order_by(ContentReport.id.desc()).limit(50)))
        if not page:
            break
        open_rows.extend(page)
        before = page[-1].id
    grouped = {}
    for row in open_rows:
        grouped.setdefault(row.target_kind + ":" + row.target_id, []).append(row)
    out = []
    for group in grouped.values():
        it = _item(s, group, len(group))
        if it is not None:
            out.append(it)
    out.sort(key=lambda i: (-i["reports"], i["firstReported"]))
    return out


def act(s, moderator, kind, id_, wanted):
    action = None if wanted is None else web.string(wanted, "action")
    if wanted is None or action is None:
        raise Status(400, "No action")
    is_post = kind == "post"
    if not is_post and kind != "comment":
        raise Status(422, "A post or a comment")
    action = action.strip()
    if action not in ("hide", "restore", "dismiss"):
        raise Status(422, "Hide, restore or dismiss")
    reason = web.string(wanted, "reason")
    reason = "" if reason is None else reason.strip()
    if is_post:
        row = s.get(Post, id_)
        if row is None:
            raise Status(404, "No such post")
        author = row.author
        post_id = row.id
    else:
        row = s.get(PostComment, id_)
        if row is None:
            raise Status(404, "No such answer")
        author = row.author
        post_id = row.post_id
    if action == "hide":
        if is_post:
            posts.hide(s, id_)
        else:
            _set_comment(s, id_, access.LIVE, access.HIDDEN, -1)
    elif action == "restore":
        if is_post:
            posts.restore(s, id_)
        else:
            _set_comment(s, id_, access.HIDDEN, access.LIVE, 1)
    close = action != "hide"
    everything = list(s.scalars(select(ContentReport).where(ContentReport.target_kind == kind,
                                                            ContentReport.target_id == id_)))
    open_count = 0
    for r in everything:
        if r.state == OPEN:
            open_count += 1
            if close:
                r.state = CLOSED
    s.flush()
    moderation.record(s, author, moderator, action, reason)
    if action == "hide":
        notices.add(s, author, "moderation", "", post_id, "Your " + ("post" if is_post else "answer")
                    + " was hidden by a moderator" + (": " + reason if len(reason) > 0 else ""))
    it = None if not everything else _item(s, everything, open_count)
    if it is None:
        return {"targetKind": kind, "targetId": id_, "postId": post_id, "author": author,
                "preview": _preview(s, kind, id_), "reasons": [], "reports": 0, "firstReported": 0,
                "hidden": _is_hidden(s, kind, id_)}
    return it


def _set_comment(s, id_, from_, to, delta):
    row = s.get(PostComment, id_)
    if row is not None and row.state == from_:
        row.state = to
        s.flush()
        s.execute(update(Post).where(Post.id == row.post_id).values(comments=Post.comments + delta))
        s.expire_all()
        posts.answers_changed(row.post_id)


def _item(s, group, count):
    first = group[0]
    kind = first.target_kind
    id_ = first.target_id
    reasons = {}
    earliest = None
    for row in group:
        reasons[row.reason] = reasons.get(row.reason, 0) + 1
        earliest = row.created_at if earliest is None else min(earliest, row.created_at)
    post_id = first.post_id
    if kind == "post":
        post = s.get(Post, id_)
        if post is None:
            return None
        author = post.author
    else:
        c = s.get(PostComment, id_)
        if c is None:
            return None
        author = c.author
    named = [{"name": k, "count": v} for k, v in reasons.items()]
    named.sort(key=lambda n: -n["count"])
    return {"targetKind": kind, "targetId": id_, "postId": post_id, "author": author,
            "preview": _preview(s, kind, id_), "reasons": named, "reports": count, "firstReported": earliest,
            "hidden": _is_hidden(s, kind, id_)}


def _is_hidden(s, kind, id_):
    if kind == "post":
        post = s.get(Post, id_)
        return post is not None and post.state == access.HIDDEN
    c = s.get(PostComment, id_)
    return c is not None and c.state == access.HIDDEN


def _preview(s, kind, id_):
    if kind == "post":
        post = s.get(Post, id_)
        if post is None:
            return ""
        if len(post.title) > 0 and len(post.body) > 0:
            text = post.title + " - " + post.body
        elif len(post.title) > 0:
            text = post.title
        else:
            text = post.body
    else:
        c = s.get(PostComment, id_)
        text = "" if c is None else c.body
    return text[:PREVIEW] if len(text) > PREVIEW else text
