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
"""``DailySeeds``: the seed of each day's challenge -- a digest of the date,
unless an admin picked one."""
from ledge import clock, ids
from ledge.domain import DailySeed

SEED_MASK = (1 << 52) - 1


def seed_of(s, millis):
    date = clock.date(millis)
    picked = s.get(DailySeed, date)
    return picked.seed if picked is not None else hashed(date)


def hashed(date):
    return int(ids.sha256("ledge-daily:" + date)[:13], 16)


def pick(s, admin, seed):
    date = clock.date(clock.now())
    row = s.get(DailySeed, date)
    if row is None:
        row = DailySeed(day=date)
        s.add(row)
    row.seed = seed
    row.set_by = admin
    row.created_at = clock.wall()
