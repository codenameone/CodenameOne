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

"""``Days``: days counted in UTC.

The tables hold milliseconds since the epoch, and a day has to mean the
same on SQLite, PostgreSQL and MySQL, so the arithmetic is done here.
"""
MILLIS = 86400000


def number(millis):
    """The number of the day ``millis`` falls in: whole days since the epoch."""
    return millis // MILLIS


def start(millis):
    """The first millisecond of the day ``millis`` falls in."""
    return millis - millis % MILLIS


def split(from_millis, to_millis):
    """The stretch of time from ``from_millis`` to ``to_millis`` cut at each
    midnight: ``[day number, milliseconds in that day, ...]``. Empty when
    ``to_millis`` is not after ``from_millis``."""
    if to_millis <= from_millis:
        return []
    out = []
    at = from_millis
    while at < to_millis:
        end = min(to_millis, start(at) + MILLIS)
        out.append(number(at))
        out.append(end - at)
        at = end
    return out


def iso(millis):
    """The day ``millis`` falls in, as ``yyyy-MM-dd``."""
    # Days since the epoch to a civil date by era arithmetic: the year
    # starts in March so the leap day is its last day.
    z = number(millis) + 719468
    era = z // 146097
    day_of_era = z - era * 146097
    year_of_era = (day_of_era - day_of_era // 1460 + day_of_era // 36524 - day_of_era // 146096) // 365
    day_of_year = day_of_era - (365 * year_of_era + year_of_era // 4 - year_of_era // 100)
    shifted = (5 * day_of_year + 2) // 153
    day = day_of_year - (153 * shifted + 2) // 5 + 1
    month = shifted + 3 if shifted < 10 else shifted - 9
    year = year_of_era + era * 400 + (1 if month <= 2 else 0)
    return "%04d-%02d-%02d" % (year, month, day)


def is_iso(text):
    """Whether ``text`` is a date written ``yyyy-MM-dd``, with a month and a
    day that could exist."""
    if text is None or len(text) != 10 or text[4] != "-" or text[7] != "-":
        return False
    for i in range(10):
        c = text[i]
        if i != 4 and i != 7 and (c < "0" or c > "9"):
            return False
    year = int(text[0:4])
    month = int(text[5:7])
    day = int(text[8:10])
    return 1 <= month <= 12 and 1 <= day <= _length(year, month)


def _length(year, month):
    if month == 2:
        leap = year % 4 == 0 and (year % 100 != 0 or year % 400 == 0)
        return 29 if leap else 28
    return 30 if month in (4, 6, 9, 11) else 31
