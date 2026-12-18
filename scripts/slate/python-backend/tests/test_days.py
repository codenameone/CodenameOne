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

"""``DaysTest``: a stretch of time cut at midnight."""
from slate import days

MIDNIGHT = 20513 * days.MILLIS


def test_a_stretch_across_midnight_is_credited_half_to_each_day():
    # 23:59:40 to 00:00:20: twenty seconds on each side. Credited whole to
    # the day it ended in, the new day had all forty.
    day = days.number(MIDNIGHT)
    assert days.split(MIDNIGHT - 20000, MIDNIGHT + 20000) == [day - 1, 20000, day, 20000]


def test_a_stretch_within_one_day_is_that_days():
    day = days.number(MIDNIGHT)
    assert days.split(MIDNIGHT + 1000, MIDNIGHT + 41000) == [day, 40000]
    # Ending exactly at midnight is all the old day's.
    assert days.split(MIDNIGHT - 40000, MIDNIGHT) == [day - 1, 40000]
    # Starting exactly at it is all the new one's.
    assert days.split(MIDNIGHT, MIDNIGHT + 40000) == [day, 40000]
    assert days.split(MIDNIGHT, MIDNIGHT) == []
