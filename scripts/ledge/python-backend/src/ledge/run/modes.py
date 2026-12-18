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
"""``Modes``: the level and board-period names a request may carry."""
from ledge import levels
from ledge.web import Status

DAILY = "daily"
ALL = "ALL"
WEEK = "WEEK"
TODAY = "TODAY"
FRIENDS = "FRIENDS"


def level(value):
    i = -1 if value is None else levels.index_of(value)
    if i < 0:
        raise Status(400, "No such level")
    return i


def period(value):
    if not value:
        return ALL
    for p in (ALL, WEEK, TODAY, FRIENDS):
        if p.lower() == value.lower():
            return p
    raise Status(400, "Period is ALL, WEEK, TODAY or FRIENDS")
