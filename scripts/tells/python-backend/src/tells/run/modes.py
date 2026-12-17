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
"""``Modes``: the game modes and board periods a request may carry."""
from tells.web import Status

SOLO = "SOLO"
TRAINER = "TRAINER"
DAILY = "DAILY"
# The battle royale: dealt and recorded by the server, never submitted.
ROYALE = "ROYALE"
ALL = "ALL"
WEEK = "WEEK"
TODAY = "TODAY"
FRIENDS = "FRIENDS"


def _same(a, b):
    # equalsIgnoreCase: the names are ASCII, so no locale folding.
    return b is not None and a.lower() == b.lower()


def mode(value):
    for m in (SOLO, TRAINER, DAILY, ROYALE):
        if _same(m, value):
            return m
    raise Status(400, "Mode is SOLO, TRAINER, DAILY or ROYALE")


def playable(value):
    """A mode the app plays itself and may submit: not the royale, whose
    hands the server deals and records."""
    m = mode(value)
    if m == ROYALE:
        raise Status(400, "Royale games are dealt by the server")
    return m


def period(value):
    if not value:
        return ALL
    for p in (ALL, WEEK, TODAY, FRIENDS):
        if _same(p, value):
            return p
    raise Status(400, "Period is ALL, WEEK, TODAY or FRIENDS")
