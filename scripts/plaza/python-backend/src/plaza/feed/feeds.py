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
"""``Feeds``: the lists of post ids each screen asks for, newest first, and
the posts, counts and comments those ids stand for."""
from sqlalchemy import func, select

from plaza import clock
from plaza.domain import Follow, InboxEntry, Post, PostComment, PostTag, Reaction, SavedPost
from plaza.feed import access, post_text, views
from plaza.network import network
from plaza.web import Status

FIRST = "g"
PAGE = 50
POOL = 1000
RANKED_MILLIS = 30000

_ranked = {"key": "", "at": 0, "ids": []}


def reset_for_tests():
    _ranked["key"] = ""
    _ranked["at"] = 0
    _ranked["ids"] = []


def _cursor(before):
    return FIRST if before is None or len(before.strip()) == 0 else before.strip()


def _page(ids, raw):
    return {"ids": ids, "next": ids[-1] if raw >= PAGE and ids else None}


def _visible_page(rows, reader):
    ids = [p.id for p in rows if reader.can_see(p)]
    return {"ids": ids, "next": rows[-1].id if len(rows) >= PAGE else None}


def latest(s, viewer, staff, before):
    rows = list(s.scalars(select(Post).where(Post.visibility == access.PUBLIC, Post.id < _cursor(before))
                          .order_by(Post.id.desc()).limit(PAGE)))
    return _visible_page(rows, access.reader(s, viewer, staff))


def ranked(s, page):
    cfg = network.current(s)
    all_ids = _ranked_list(s, cfg)
    start = max(0, page) * PAGE
    return {"ids": all_ids[start:start + PAGE], "next": None}


def _ranked_list(s, cfg):
    key = cfg["ordering"] + ":" + str(cfg["topWindowHours"]) + ":" + str(cfg["hotHalfLifeHours"])
    now = clock.wall()
    if key == _ranked["key"] and now - _ranked["at"] < RANKED_MILLIS:
        return _ranked["ids"]
    hot = cfg["ordering"] != "TOP"
    since = now - cfg["topWindowHours"] * 3600000
    pool = []
    before = FIRST
    while len(pool) < POOL:
        rows = list(s.scalars(select(Post).where(Post.visibility == access.PUBLIC, Post.state == access.LIVE,
                                                 Post.id < before).order_by(Post.id.desc()).limit(PAGE)))
        for p in rows:
            if hot or p.created_at >= since:
                pool.append(p)
        if len(rows) < PAGE or (not hot and rows[-1].created_at < since):
            break
        before = rows[-1].id
    weight = {}
    for p in pool:
        w = float(p.score)
        if hot:
            age_hours = (now - p.created_at) / 3600000.0
            w = (max(p.score, 0) + 1) / (2.0 ** (age_hours / max(1, cfg["hotHalfLifeHours"])))
        weight[p.id] = w
    pool.sort(key=lambda p: (weight[p.id], p.id), reverse=True)
    _ranked["ids"] = [p.id for p in pool]
    _ranked["key"] = key
    _ranked["at"] = now
    return _ranked["ids"]


def user(s, viewer, staff, username, before):
    reader = access.reader(s, viewer, staff)
    q = select(Post).where(Post.author == username, Post.id < _cursor(before))
    if reader.staff or (reader.signed_in() and reader.name == username):
        rows = list(s.scalars(q.order_by(Post.id.desc()).limit(PAGE)))
    else:
        allowed = reader.visibilities_of(username)
        if not allowed:
            return {"ids": [], "next": None}
        rows = list(s.scalars(q.where(Post.visibility.in_(allowed)).order_by(Post.id.desc()).limit(PAGE)))
    return _visible_page(rows, reader)


def group(s, viewer, staff, id_, before):
    rows = list(s.scalars(select(Post).where(Post.group_id == id_, Post.id < _cursor(before))
                          .order_by(Post.id.desc()).limit(PAGE)))
    return _visible_page(rows, access.reader(s, viewer, staff))


def tag(s, name, before):
    folded = post_text.tag(name)
    if len(folded) == 0:
        return {"ids": [], "next": None}
    rows = list(s.scalars(select(PostTag).where(PostTag.tag == folded, PostTag.visibility == access.PUBLIC,
                                                PostTag.post_id < _cursor(before))
                          .order_by(PostTag.post_id.desc()).limit(PAGE)))
    return _page([r.post_id for r in rows], len(rows))


def saved(s, username, before):
    rows = list(s.scalars(select(SavedPost).where(SavedPost.username == username,
                                                  SavedPost.post_id < _cursor(before))
                          .order_by(SavedPost.post_id.desc()).limit(PAGE)))
    return _page([r.post_id for r in rows], len(rows))


def home(s, username, before):
    cfg = network.current(s)
    start = _cursor(before)
    reader = access.reader(s, username, False)
    seen = set()
    ids = []
    mine = s.scalars(select(InboxEntry).where(InboxEntry.username == username, InboxEntry.post_id < start)
                     .order_by(InboxEntry.post_id.desc()).limit(PAGE))
    for entry in mine:
        if entry.post_id not in seen:
            seen.add(entry.post_id)
            ids.append(entry.post_id)
    followed = list(s.scalars(select(Follow).where(Follow.follower == username, Follow.state == access.ACCEPTED)
                              .order_by(Follow.created_at.desc()).limit(200)))
    for f in followed:
        author = f.followee
        count = s.scalar(select(func.count()).select_from(Follow)
                         .where(Follow.followee == author, Follow.state == access.ACCEPTED))
        if count <= cfg["celebrityThreshold"]:
            continue
        rows = s.scalars(select(Post).where(Post.author == author, Post.id < start)
                         .order_by(Post.id.desc()).limit(PAGE))
        for p in rows:
            if reader.can_see(p) and p.id not in seen:
                seen.add(p.id)
                ids.append(p.id)
    ids.sort(reverse=True)
    if len(ids) > PAGE:
        ids = ids[:PAGE]
    return {"ids": ids, "next": ids[-1] if len(ids) >= PAGE else None}


def _id_list(ids):
    out = []
    for part in post_text.split(ids):
        if len(out) >= 100:
            break
        if part not in out:
            out.append(part)
    return out


def _visible_in_order(s, ids, reader):
    asked = _id_list(ids)
    if not asked:
        return []
    by_id = {p.id: p for p in s.scalars(select(Post).where(Post.id.in_(asked)))}
    out = []
    for id_ in asked:
        p = by_id.get(id_)
        if p is not None and reader.can_see(p):
            out.append(p)
    return out


def posts(s, viewer, staff, ids):
    return views.posts(s, _visible_in_order(s, ids, access.reader(s, viewer, staff)))


def counts(s, viewer, staff, ids):
    return views.counts(s, _visible_in_order(s, ids, access.reader(s, viewer, staff)), network.current(s))


def mine(s, username, ids):
    asked = _id_list(ids)
    kinds = []
    keep = []
    if asked:
        for r in s.scalars(select(Reaction).where(Reaction.username == username, Reaction.post_id.in_(asked))):
            kinds.append(r.post_id + ":" + r.kind)
        for m in s.scalars(select(SavedPost).where(SavedPost.username == username, SavedPost.post_id.in_(asked))):
            keep.append(m.post_id)
    return {"reactions": kinds, "saved": keep}


def comments(s, viewer, staff, id_):
    post = s.get(Post, id_)
    if post is None or not access.reader(s, viewer, staff).can_see(post):
        raise Status(404, "No such post")
    all_rows = []
    for state in (access.LIVE, access.DELETED, access.HIDDEN):
        after = "0"
        while len(all_rows) < 5000:
            rows = list(s.scalars(select(PostComment).where(PostComment.post_id == id_, PostComment.state == state,
                                                            PostComment.id > after)
                                  .order_by(PostComment.id.asc()).limit(PAGE)))
            all_rows.extend(rows)
            if len(rows) < PAGE:
                break
            after = rows[-1].id
    all_rows.sort(key=lambda c: c.id)
    known = set(c.id for c in all_rows)
    children = {}
    for c in all_rows:
        parent = c.parent_id if c.parent_id in known else ""
        children.setdefault(parent, []).append(c)
    ordered = []
    _walk(children, "", ordered)
    return views.comments(s, ordered)


def _walk(children, parent, out):
    for c in children.get(parent, []):
        out.append(c)
        _walk(children, c.id, out)
