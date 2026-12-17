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
"""``Views``: rows turned into the records the API answers with."""
from sqlalchemy import select

from plaza.domain import Media, Profile, ReactionCount
from plaza.feed import access, counters, post_text


def _authors(s, names):
    if not names:
        return {}
    rows = s.scalars(select(Profile).where(Profile.username.in_(list(set(names)))))
    return {p.username: p for p in rows}


def posts(s, rows):
    names = []
    media_ids = set()
    for p in rows:
        names.append(p.author)
        if p.state == access.LIVE:
            media_ids.update(post_text.split(p.media))
    who = _authors(s, names)
    files = {}
    if media_ids:
        for m in s.scalars(select(Media).where(Media.id.in_(list(media_ids)))):
            files[m.id] = m
    return [_post(p, who, files) for p in rows]


def _post(p, who, files):
    profile = who.get(p.author)
    live = p.state == access.LIVE
    pictures = []
    tags = []
    if live:
        for id_ in post_text.split(p.media):
            m = files.get(id_)
            if m is not None:
                pictures.append(media(m))
        tags = post_text.split(p.tags)
    return {"id": p.id, "type": p.type, "author": p.author,
            "authorName": p.author if profile is None else profile.display_name,
            "authorAvatar": "" if profile is None else profile.avatar, "createdAt": p.created_at,
            "title": p.title if live else "", "text": p.body if live else "",
            "link": p.link if live else "", "tags": tags, "media": pictures, "group": p.group_id,
            "repostOf": p.repost_of, "visibility": p.visibility, "state": p.state}


def media(m):
    return {"id": m.id, "kind": m.kind, "contentType": m.content_type, "width": m.width, "height": m.height,
            "bytes": m.bytes, "url": "/api/media/" + m.id}


def comments(s, rows):
    who = _authors(s, [c.author for c in rows])
    out = []
    for c in rows:
        profile = who.get(c.author)
        live = c.state == access.LIVE
        out.append({"id": c.id, "postId": c.post_id, "parentId": c.parent_id, "author": c.author,
                    "authorName": c.author if profile is None else profile.display_name,
                    "authorAvatar": "" if profile is None else profile.avatar,
                    "text": c.body if live else "", "createdAt": c.created_at, "depth": c.depth,
                    "state": c.state})
    return out


def counts(s, rows, config):
    ids = [p.id for p in rows]
    by_post = {}
    if ids:
        for c in s.scalars(select(ReactionCount).where(ReactionCount.post_id.in_(ids))):
            by_post.setdefault(c.post_id, {})[c.kind] = c.total
    waiting = counters.pending_for(ids)
    return [count_of(p, by_post.get(p.id), waiting.get(p.id), config) for p in rows]


def count_of(p, stored, waiting, config):
    kinds = stored
    if waiting is not None and len(waiting.kinds) > 0:
        kinds = dict(stored) if stored is not None else {}
        for kind, delta in waiting.kinds.items():
            kinds[kind] = kinds.get(kind, 0) + delta
    named = []
    if kinds is not None:
        for name in config["reactions"]:
            total = kinds.get(name)
            if total is not None and total > 0:
                named.append({"name": name, "count": total})
    return {"id": p.id, "reactions": named, "score": p.score + (0 if waiting is None else waiting.score),
            "comments": p.comments + (0 if waiting is None else waiting.comments),
            "reposts": p.reposts + (0 if waiting is None else waiting.reposts)}
