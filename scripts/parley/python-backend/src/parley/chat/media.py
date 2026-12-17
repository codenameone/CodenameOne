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

"""``Media``: attachments, stored encrypted by their senders and handed out
by id until they expire."""
from sqlalchemy import func, select

from parley import b64, clock, ids, web
from parley.domain import MediaBlob
from parley.web import Status

MAX_BYTES = 16 * 1024 * 1024
DAILY_BYTES = 256 * 1024 * 1024
DAY_MILLIS = 24 * 60 * 60 * 1000


def upload(s, username, media):
    given = None if media is None else web.string(media, "data")
    data = None if given is None else b64.decode(given)
    if data is None or len(data) == 0:
        raise Status(400, "Nothing to store")
    if len(data) > MAX_BYTES:
        raise Status(413, "That attachment is too large")
    # The request limit alone still lets one account store gigabytes an
    # hour, kept for the 30 days before unclaimed blobs are swept. A day's
    # bytes are capped as well, well past what anyone sharing photos and
    # voice notes uploads.
    now = clock.wall()
    stored = s.scalar(select(func.coalesce(func.sum(MediaBlob.size), 0))
                      .where(MediaBlob.owner == username).where(MediaBlob.created_at >= now - DAY_MILLIS))
    if int(stored or 0) + len(data) > DAILY_BYTES:
        raise Status(429, "You have uploaded too much today")
    row = MediaBlob(id=ids.next_id(), owner=username, size=len(data), created_at=now, data=data)
    s.add(row)
    s.flush()
    return {"id": row.id, "size": len(data)}


def download(s, id_):
    row = None if id_ is None else s.get(MediaBlob, id_)
    if row is None:
        raise Status(404, "That attachment has expired")
    return {"id": row.id, "data": b64.encode(row.data)}
