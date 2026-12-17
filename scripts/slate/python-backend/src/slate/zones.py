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

"""``java.time`` for the parts the server reads: a ``ZoneId``, a local date
as its epoch day, and the conversions between a local clock and an instant.

A date (``LocalDate``) is an ``int``: days since 1970-01-01. A time of day
is minutes after midnight. ``at`` and ``local`` are ``ZonedDateTime.of``
and ``Instant.atZone``: a wall time that does not exist (a spring-forward
gap) moves forward by the length of the gap, and one that exists twice
takes the earlier offset, as Java does.
"""
import re
from datetime import datetime, timedelta, timezone

from zoneinfo import ZoneInfo

DAY = 86400000
MINUTE = 60000
_EPOCH = datetime(1970, 1, 1, tzinfo=timezone.utc)
_FIXED = re.compile(r"^[+-](\d\d)(?::?(\d\d))?$")
_KEY = re.compile(r"^[A-Za-z][A-Za-z0-9_+\-/]*$")
_cache = {}


class DateTimeError(Exception):
    """``DateTimeException``."""


class Zone:
    """``ZoneId``: ``id`` is what ``getId()`` answers."""

    def __init__(self, zone_id, tz):
        self.id = zone_id
        self.tz = tz

    def offset_of_wall(self, y, m, d, h, mi):
        """The offset in force at a wall time, in milliseconds."""
        off = datetime(y, m, d, h, mi, tzinfo=self.tz).utcoffset()
        return off.days * DAY + off.seconds * 1000

    def offset_at(self, millis):
        """The offset in force at an instant, in milliseconds."""
        local = (_EPOCH + timedelta(milliseconds=millis)).astimezone(self.tz)
        off = local.utcoffset()
        return off.days * DAY + off.seconds * 1000

    def __eq__(self, other):
        return isinstance(other, Zone) and other.id == self.id

    def __hash__(self):
        return hash(self.id)


def zone_of(text):
    """``ZoneId.of``; ``DateTimeError`` for anything that is not one."""
    key = "" if text is None else text
    z = _cache.get(key)
    if z is not None:
        return z
    if key == "Z":
        z = Zone("Z", timezone.utc)
    else:
        m = _FIXED.match(key)
        if m is not None:
            hours, minutes = int(m.group(1)), int(m.group(2) or 0)
            if hours > 18 or minutes > 59:
                raise DateTimeError(key)
            delta = timedelta(hours=hours, minutes=minutes)
            z = Zone(key, timezone(-delta if key[0] == "-" else delta))
        elif _KEY.match(key) is not None and ".." not in key:
            try:
                tz = ZoneInfo(key)
            except Exception:
                raise DateTimeError(key)
            z = Zone(key, tz)
        else:
            raise DateTimeError(key)
    _cache[key] = z
    return z


# -- local dates, as epoch days

def epoch_day(y, m, d):
    """Days since 1970-01-01 of a civil date."""
    y -= 1 if m <= 2 else 0
    era = y // 400
    yoe = y - era * 400
    doy = (153 * (m + (-3 if m > 2 else 9)) + 2) // 5 + d - 1
    doe = yoe * 365 + yoe // 4 - yoe // 100 + doy
    return era * 146097 + doe - 719468


def civil(day):
    """``(year, month, day)`` of an epoch day."""
    z = day + 719468
    era = z // 146097
    doe = z - era * 146097
    yoe = (doe - doe // 1460 + doe // 36524 - doe // 146096) // 365
    y = yoe + era * 400
    doy = doe - (365 * yoe + yoe // 4 - yoe // 100)
    mp = (5 * doy + 2) // 153
    d = doy - (153 * mp + 2) // 5 + 1
    m = mp + 3 if mp < 10 else mp - 9
    if m <= 2:
        y += 1
    return y, m, d


def parse_day(text):
    """``LocalDate.parse``: ``yyyy-MM-dd`` only; ``DateTimeError`` otherwise."""
    from slate import days
    if text is None or not days.is_iso(text):
        raise DateTimeError(str(text))
    return epoch_day(int(text[0:4]), int(text[5:7]), int(text[8:10]))


def day_text(day):
    """``LocalDate.toString``."""
    y, m, d = civil(day)
    return "%04d-%02d-%02d" % (y, m, d)


def weekday(day):
    """``DayOfWeek.getValue``: 1 (Monday) to 7 (Sunday)."""
    return (day + 3) % 7 + 1


def today(zone):
    """``LocalDate.now(zone)``."""
    return local(zone, _now())[0]


def _now():
    from slate import clock
    return clock.wall()


# -- local time <-> instants

def at(day, minute, zone):
    """``ZonedDateTime.of(day, LocalTime.of(minute / 60, minute % 60),
    zone).toInstant()`` in epoch milliseconds; 1440 or more is the next
    midnight."""
    if minute >= 24 * 60:
        day += 1
        minute = 0
    y, m, d = civil(day)
    off = zone.offset_of_wall(y, m, d, minute // 60, minute % 60)
    return day * DAY + minute * MINUTE - off


def local(zone, millis):
    """``Instant.atZone(zone)``: ``(epoch day, minute of day)``."""
    wall = millis + zone.offset_at(millis)
    return wall // DAY, (wall % DAY) // MINUTE


def local_second(zone, millis):
    """The second of the local day, for a clock that shows seconds."""
    wall = millis + zone.offset_at(millis)
    return (wall % DAY) // 1000
