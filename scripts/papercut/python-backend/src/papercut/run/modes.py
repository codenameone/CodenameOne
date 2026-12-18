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
"""``Modes``: the three ways to play, and the periods a board covers."""
from papercut.web import Status

CLASSIC = "CLASSIC"
FOLD = "FOLD"
DAILY = "DAILY"
ALL = "ALL"
WEEK = "WEEK"
TODAY = "TODAY"
FRIENDS = "FRIENDS"


def _same(a, b):
    # equalsIgnoreCase: ASCII names, compared without folding by locale.
    return b is not None and a.lower() == b.lower()


def mode(value):
    for m in (CLASSIC, FOLD, DAILY):
        if _same(m, value):
            return m
    raise Status(400, "Mode is CLASSIC, FOLD or DAILY")


def period(value):
    if not value:
        return ALL
    for p in (ALL, WEEK, TODAY, FRIENDS):
        if _same(p, value):
            return p
    raise Status(400, "Period is ALL, WEEK, TODAY or FRIENDS")
