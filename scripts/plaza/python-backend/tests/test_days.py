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
"""``DaysTest``: the UTC day arithmetic the statistics and the demo data count in."""
from plaza import days

# 2026-03-01 00:00:00 UTC.
MIDNIGHT = 20513 * days.MILLIS


def test_a_moment_is_read_as_its_day():
    assert days.number(MIDNIGHT + 86399999) == 20513
    assert days.start(MIDNIGHT + 40000) == MIDNIGHT
    assert days.start(MIDNIGHT) == MIDNIGHT


def test_a_day_is_spelled_as_a_date():
    assert days.iso(MIDNIGHT) == "2026-03-01"
    assert days.iso(MIDNIGHT - 1) == "2026-02-28"
    assert days.iso(19782 * days.MILLIS) == "2024-02-29"
