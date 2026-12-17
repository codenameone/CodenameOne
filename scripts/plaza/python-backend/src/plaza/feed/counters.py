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
"""``Counters``: reaction, score, comment and repost totals, kept in memory
and written every two seconds (and when the server stops), so a post that
is reacted to a hundred times is one update, not a hundred. A read adds
what is still waiting."""
from sqlalchemy import update

from plaza import web
from plaza.domain import Post, ReactionCount

FLUSH_MILLIS = 2000


class Delta:
    def __init__(self):
        self.reactions = 0
        self.score = 0
        self.comments = 0
        self.reposts = 0
        self.kinds = {}

    def add(self, other):
        self.reactions += other.reactions
        self.score += other.score
        self.comments += other.comments
        self.reposts += other.reposts
        for kind, delta in other.kinds.items():
            self.add_kind(kind, delta)

    def add_kind(self, kind, delta):
        self.kinds[kind] = self.kinds.get(kind, 0) + delta


_pending = {}


def _of(post_id):
    d = _pending.get(post_id)
    if d is None:
        d = Delta()
        _pending[post_id] = d
    return d


def reset_for_tests():
    _pending.clear()


def reacted(post_id, kind, delta, score_delta):
    d = _of(post_id)
    d.reactions += delta
    d.score += score_delta
    d.add_kind(kind, delta)


def commented(post_id, delta):
    _of(post_id).comments += delta


def reposted(post_id, delta):
    _of(post_id).reposts += delta


def pending_for(ids):
    out = {}
    for post_id in ids:
        d = _pending.get(post_id)
        if d is not None:
            copy = Delta()
            copy.add(d)
            out[post_id] = copy
    return out


def flush(s):
    if not _pending:
        return
    batch = dict(_pending)
    _pending.clear()
    try:
        _write(s, batch)
    except Exception:
        for post_id, d in batch.items():
            _of(post_id).add(d)
        raise


def _write(s, batch):
    for post_id, d in batch.items():
        if d.reactions != 0:
            s.execute(update(Post).where(Post.id == post_id).values(reactions=Post.reactions + d.reactions))
        if d.score != 0:
            s.execute(update(Post).where(Post.id == post_id).values(score=Post.score + d.score))
        if d.comments != 0:
            s.execute(update(Post).where(Post.id == post_id).values(comments=Post.comments + d.comments))
        if d.reposts != 0:
            s.execute(update(Post).where(Post.id == post_id).values(reposts=Post.reposts + d.reposts))
        for kind, delta in d.kinds.items():
            if delta != 0:
                _bump(s, post_id, kind, delta)
    s.expire_all()


def _bump(s, post_id, kind, delta):
    key = post_id + ":" + kind
    row = s.get(ReactionCount, key)
    if row is None:
        s.add(ReactionCount(id=key, post_id=post_id, kind=kind, total=max(delta, 0)))
        s.flush()
    else:
        s.execute(update(ReactionCount).where(ReactionCount.id == key).values(total=ReactionCount.total + delta))


web.every(FLUSH_MILLIS, flush)
