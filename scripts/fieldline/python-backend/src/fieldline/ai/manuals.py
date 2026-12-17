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
"""``Manuals``: the equipment manual passages and a BM25 search over them,
for the assistant to cite. The index is rebuilt when a passage is added or
after five minutes."""
import math
import threading

from sqlalchemy import func, select

from fieldline import clock
from fieldline.ai import words as w
from fieldline.domain import ManualChunk

K1 = 1.2
B = 0.75
STOP = {"the", "a", "an", "and", "or", "of", "to", "in", "on", "for", "is", "it", "with", "at", "by", "be", "are",
        "this", "that", "from", "as", "if", "not", "what", "how", "do", "does", "i", "my", "can", "should", "when",
        "why", "there"}
INDEX_TTL = 5 * 60 * 1000

_lock = threading.Lock()
_cached = [None]


class Chunk:
    """A passage, detached from the session that read it."""

    def __init__(self, c):
        self.id = c.id
        self.asset_type = c.asset_type
        self.title = c.title
        self.body = c.body
        self.terms = c.terms


class Hit:
    def __init__(self, chunk, score):
        self.chunk = chunk
        self.score = score


class _Index:
    def __init__(self, loaded, max_id, built_at):
        self.all = [Chunk(c) for c in loaded]
        self.max_id = max_id
        self.built_at = built_at
        self.docs = []
        self.df = {}
        total = 0.0
        for c in self.all:
            ws = w.words(c.terms)
            self.docs.append(ws)
            total += len(ws)
            for t in set(ws):
                self.df[t] = self.df.get(t, 0) + 1
        self.avg = 0 if not self.all else total / len(self.all)


def invalidate():
    with _lock:
        _cached[0] = None


def _index(s):
    now = clock.wall()
    with _lock:
        current = _cached[0]
    max_id = s.scalar(select(func.max(ManualChunk.id)))
    if current is not None and now - current.built_at < INDEX_TTL and count(s) == len(current.all) \
            and max_id == current.max_id:
        return current
    fresh = _Index(s.scalars(select(ManualChunk).order_by(ManualChunk.id)).all(), max_id, now)
    with _lock:
        _cached[0] = fresh
    return fresh


def search(s, query, asset_type, limit):
    q = terms(query)
    index = _index(s)
    out = []
    if not q or not index.all:
        return out
    for d, c in enumerate(index.all):
        ws = index.docs[d]
        score = 0.0
        for term in q:
            tf = ws.count(term)
            if tf == 0:
                continue
            n = index.df[term]
            idf = math.log(1 + (len(index.all) - n + 0.5) / (n + 0.5))
            score += idf * tf * (K1 + 1) / (tf + K1 * (1 - B + B * len(ws) / index.avg))
        if score <= 0:
            continue
        if asset_type is not None and asset_type == c.asset_type:
            score *= 1.5
        out.append(Hit(c, score))
    if asset_type is not None:
        own = [h for h in out if h.chunk.asset_type == asset_type]
        if own:
            out = own
    # Stable, highest first: an insertion sort, as the Java server's.
    out.sort(key=lambda h: -h.score)
    return out[:limit]


def terms(text):
    out = []
    for t in w.words(w.fold(text)):
        if t not in STOP and t not in out:
            out.append(t)
    return out


def add(s, chunk_id, asset_type, title, body):
    if s.get(ManualChunk, chunk_id) is not None:
        return
    folded = w.fold(title + " " + asset_type + " " + body)
    s.add(ManualChunk(id=chunk_id, asset_type=asset_type, title=title, body=body[:2000], terms=folded[:2000]))
    s.flush()


def count(s):
    return s.scalar(select(func.count()).select_from(ManualChunk))
