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

"""``Statistics``: the counts and the day-by-day series the admin console
draws, and the picture of one account a moderator opens."""
from sqlalchemy import func, select

from parley import clock, days
from parley.account import accounts, moderation
from parley.chat import conversations
from parley.domain import BridgeLink, CallRecord, Conversation, Device, Membership, MessageLog, Profile, Report

DEFAULT_DAYS = 14
MAX_DAYS = 90
OPEN = "OPEN"


def _count(s, model, *where):
    q = select(func.count()).select_from(model)
    for w in where:
        q = q.where(w)
    return int(s.scalar(q))


def dashboard(s):
    today = days.start(clock.wall())
    return {"users": _count(s, Profile), "devices": _count(s, Device), "conversations": _count(s, Conversation),
            "groups": _count(s, Conversation, Conversation.kind == conversations.GROUP)
            + _count(s, Conversation, Conversation.kind == conversations.CHANNEL),
            "messagesToday": _count(s, MessageLog, MessageLog.sent_at >= today),
            "callsToday": _count(s, CallRecord, CallRecord.started_at >= today),
            "openReports": _count(s, Report, Report.status == OPEN), "bridges": _count(s, BridgeLink)}


def series(s, span_days):
    span = DEFAULT_DAYS if span_days < 1 else min(span_days, MAX_DAYS)
    today = days.start(clock.wall())
    since = today - (span - 1) * days.MILLIS
    day_messages = [0] * span
    day_calls = [0] * span
    day_users = [0] * span
    active = [set() for _ in range(span)]
    by_hour = [0] * 24
    for at, sender in s.execute(select(MessageLog.sent_at, MessageLog.sender)
                                .where(MessageLog.sent_at >= since).where(MessageLog.kind == "MESSAGE")).all():
        by_hour[int(at % days.MILLIS // 3600000)] += 1
        index = _index(at, since, span)
        if index >= 0:
            day_messages[index] += 1
            active[index].add(sender)
    for (at,) in s.execute(select(CallRecord.started_at).where(CallRecord.started_at >= since)).all():
        index = _index(at, since, span)
        if index >= 0:
            day_calls[index] += 1
    for (at,) in s.execute(select(Profile.created_at).where(Profile.created_at >= since)).all():
        index = _index(at, since, span)
        if index >= 0:
            day_users[index] += 1
    out = [{"date": days.iso(since + i * days.MILLIS), "messages": day_messages[i], "calls": day_calls[i],
            "newUsers": day_users[i], "activeUsers": len(active[i])} for i in range(span)]
    return {"days": out, "byHour": by_hour,
            "byKind": _named(s.execute(select(Conversation.kind, func.count()).group_by(Conversation.kind)
                                       .order_by(Conversation.kind.asc())).all()),
            "byPlatform": _named(s.execute(select(Device.platform, func.count()).group_by(Device.platform)
                                           .order_by(Device.platform.asc())).all()),
            "flaggedUsers": _count(s, Profile, Profile.flagged != 0), "openReports": _count(s, Report, Report.status == OPEN)}


def user(s, username):
    return {"user": accounts.describe(s, username), "devices": _count(s, Device, Device.username == username),
            "conversations": _count(s, Membership, Membership.username == username),
            "messagesSent": _count(s, MessageLog, MessageLog.sender == username),
            "reportsAgainst": _count(s, Report, Report.subject == username),
            "events": moderation.events(s, username)}


def _index(at, since, span):
    if at < since:
        return -1
    index = (at - since) // days.MILLIS
    return int(index) if index < span else -1


def _named(rows):
    return [{"name": name, "count": int(count)} for name, count in rows]
