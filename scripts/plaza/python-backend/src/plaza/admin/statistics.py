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
"""``Statistics``: what the admin dashboard shows."""
from sqlalchemy import func, select

from plaza import clock, days
from plaza.account import accounts, moderation
from plaza.domain import ContentReport, Post, PostComment, Profile, Reaction

DEFAULT_DAYS = 14
MAX_DAYS = 90


def _since(s, column, at):
    return list(s.scalars(select(column).where(column >= at)))


def dashboard(s):
    today = days.start(clock.wall())
    return {"users": s.scalar(select(func.count()).select_from(Profile)),
            "postsToday": len(_since(s, Post.created_at, today)),
            "postsTotal": s.scalar(select(func.count()).select_from(Post)),
            "reactionsToday": len(_since(s, Reaction.created_at, today)),
            "openReports": s.scalar(select(func.count()).select_from(ContentReport)
                                    .where(ContentReport.state == "OPEN")),
            "flaggedUsers": _flagged(s)}


def _flagged(s):
    return s.scalar(select(func.count()).select_from(Profile).where(Profile.flagged == 1))


def _per_day(times, since, span):
    out = [0] * span
    for t in times:
        index = (t - since) // days.MILLIS
        if 0 <= index < span:
            out[index] += 1
    return out


def series(s, count):
    span = DEFAULT_DAYS if count < 1 else min(count, MAX_DAYS)
    today = days.start(clock.wall())
    since = today - (span - 1) * days.MILLIS
    new_users = _per_day(_since(s, Profile.created_at, since), since, span)
    written = _since(s, Post.created_at, since)
    posts = _per_day(written, since, span)
    reactions = _per_day(_since(s, Reaction.created_at, since), since, span)
    comments = _per_day(_since(s, PostComment.created_at, since), since, span)
    out = []
    for i in range(span):
        out.append({"date": days.iso(since + i * days.MILLIS), "posts": posts[i], "reactions": reactions[i],
                    "comments": comments[i], "newUsers": new_users[i]})
    hours = [0] * 24
    for ms in written:
        hours[((ms - days.start(ms)) // 3600000) % 24] += 1
    return {"days": out, "byHour": hours, "flaggedUsers": _flagged(s)}


def user(s, username):
    return {"user": accounts.describe(s, username), "posts": 0, "reports": 0, "followers": 0, "following": 0,
            "events": moderation.events(s, username)}
