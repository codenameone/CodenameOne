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
"""``Clock``: the server's time in epoch milliseconds, which tests can move
forward, and the day and week a moment falls in (UTC)."""
import time

DAY = 24 * 60 * 60 * 1000

_offset = [0]


def wall():
    """The real time, never shifted: what the Java server reads from
    System.currentTimeMillis and Instant.now."""
    return int(time.time() * 1000)


def now():
    return wall() + _offset[0]


def shift_for_tests(millis):
    _offset[0] = millis


def day_of(millis):
    return millis - millis % DAY


def week_of(millis):
    """The Monday that starts the week of ``millis``."""
    day = day_of(millis) // DAY
    since_monday = ((day + 3) % 7 + 7) % 7
    return (day - since_monday) * DAY


def instant(millis):
    """``Instant.toString()`` of an epoch millisecond: ISO-8601 in UTC, the
    fraction only when there is one, in three digits."""
    d = date(day_of(millis))
    rest = millis - day_of(millis)
    s = rest // 1000
    out = "%sT%02d:%02d:%02d" % (d, s // 3600, s // 60 % 60, s % 60)
    if rest % 1000:
        out += ".%03d" % (rest % 1000)
    return out + "Z"


def date(millis):
    """``yyyy-mm-dd`` of the UTC day of ``millis``."""
    z = millis // DAY + 719468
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
    return "%d-%02d-%02d" % (y, m, d)
