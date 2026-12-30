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
"""``Horizon``: the days a plan covers, in the dispatch office's time zone,
and the conversion between epoch milliseconds and the scheduler's minutes
since the first midnight."""
import os
from datetime import date, datetime, timedelta, timezone

from fieldline import config

_EPOCH = datetime(1970, 1, 1, tzinfo=timezone.utc)
_MS = timedelta(milliseconds=1)
# The years 2 and 9998, a year from what a datetime of any zone can hold.
_FIRST = -62104060800000
_LAST = 253339228800000
# "EEE" in Locale.ENGLISH, Monday first; never the host's locale.
_DAYS = ["Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun"]
_zone = []


def _system_zone_name():
    tz = os.environ.get("TZ", "").strip().lstrip(":")
    if tz:
        return tz
    try:
        target = os.path.realpath("/etc/localtime")
        at = target.find("zoneinfo/")
        if at >= 0:
            return target[at + len("zoneinfo/"):]
    except Exception:
        pass
    return "UTC"


def zone():
    """``fieldline.zone``, else the host's zone (``ZoneId.systemDefault``)."""
    if not _zone:
        from zoneinfo import ZoneInfo
        name = config.get("fieldline.zone", "").strip()
        try:
            _zone.append(ZoneInfo(name if name else _system_zone_name()))
        except Exception:
            if name:
                raise
            _zone.append(timezone.utc)
    return _zone[0]


def to_millis(dt):
    return (dt - _EPOCH) // _MS


def local(millis, z=None):
    # Java's calendar goes on for longer than Python's, whose last year is 9999.
    millis = max(_FIRST, min(_LAST, millis))
    return (_EPOCH + timedelta(milliseconds=millis)).astimezone(z if z is not None else zone())


def start_of_day(day, z=None):
    """Epoch millis of the first moment of ``day`` (a date) in the zone."""
    z = z if z is not None else zone()
    return to_millis(datetime(day.year, day.month, day.day, tzinfo=z))


def parse_date(text):
    """``LocalDate.parse``: ValueError for anything but yyyy-mm-dd."""
    if text is None or len(text) != 10 or text[4] != "-" or text[7] != "-" \
            or any(c not in "0123456789" for c in text[0:4] + text[5:7] + text[8:10]):
        raise ValueError("not a date: %r" % (text,))
    return datetime(int(text[0:4]), int(text[5:7]), int(text[8:10])).date()


def end_of_day(day, z=None):
    """Epoch millis of the midnight that ends ``day`` (a date) in the zone."""
    if day == date.max:
        return start_of_day(day, z) + 86400000
    return start_of_day(day + timedelta(days=1), z)


# The days the scheduler can look ahead.
LONGEST = 14
# As far as any day is counted: a thousand years.
_FAR = 365000


class Horizon:
    def __init__(self, z, first, days):
        self._zone = z
        self.first = first
        self._days = days
        self._origin = start_of_day(first, z)

    @staticmethod
    def of(millis, days, z=None):
        z = z if z is not None else zone()
        day = local(millis, z).date()
        return Horizon(z, day, max(1, min(LONGEST, days)))

    def origin(self):
        return self._origin

    def end(self):
        return self.day_start(self._days)

    def days(self):
        return self._days

    def zone(self):
        return self._zone

    def minute(self, millis):
        m = millis - self._origin
        # Java's long division truncates toward zero.
        m = m // 60000 if m >= 0 else -((-m) // 60000)
        return max(-1000000, min(1000000, m))

    def millis(self, minute):
        return self._origin + minute * 60000

    def _date(self, d):
        # Java's calendar goes on for longer than Python's, see local().
        return self.first + timedelta(days=max(-_FAR, min(_FAR, d)))

    def day_start(self, d):
        return start_of_day(self._date(d), self._zone)

    def day(self, millis):
        """The day of the span ``millis`` falls in, the first or the last for a
        time outside it."""
        d = 0
        while d < self._days - 1 and millis >= self.day_start(d + 1):
            d += 1
        return d

    def weekday(self, d):
        return self._date(d).isoweekday()

    def at(self, d, minute_of_day):
        """When the clocks of day ``d`` show ``minute_of_day``; 1440 is the
        midnight that ends it. Not that many minutes after midnight, which is an
        hour off on the day the clocks change. A time the clocks skip is the
        moment they do."""
        day = self._date(d)
        shown = datetime(day.year, day.month, day.day) + timedelta(minutes=minute_of_day)
        skipped = 0
        while not self._is_shown(shown):
            shown -= timedelta(minutes=1)
            skipped = 1
        return self.minute(to_millis(shown.replace(tzinfo=self._zone))) + skipped

    def _is_shown(self, clocks):
        """Whether the clocks show this time at all."""
        there = local(to_millis(clocks.replace(tzinfo=self._zone)), self._zone)
        return there.replace(tzinfo=None, fold=0) == clocks

    def label(self, millis):
        t = local(millis, self._zone)
        return "%s %02d:%02d" % (_DAYS[t.weekday()], t.hour, t.minute)

    def time(self, millis):
        t = local(millis, self._zone)
        return "%02d:%02d" % (t.hour, t.minute)
