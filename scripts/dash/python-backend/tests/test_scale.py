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
"""``ScaleTest``: the minute's suspension sweep reads the suspensions that
ran out, not every player: ten times the players leaves its statements and
rows where they were.

The Java test counts statements and rows with a tracing probe; here the
statements are counted on the engine and the rows as the ORM loads them.
"""
from sqlalchemy import delete, event, insert

import api
from dash import db
from dash.admin import moderation
from dash.domain import Profile


class _Probe:
    def __init__(self):
        self.statements = 0
        self.rows = 0

    def statement(self, *args):
        self.statements += 1

    def row(self, *args):
        self.rows += 1


def _measure(call):
    probe = _Probe()
    engine = db.engine()
    event.listen(engine, "before_cursor_execute", probe.statement)
    event.listen(Profile, "load", probe.row)
    s = db.session()
    try:
        call(s)
    finally:
        s.close()
        event.remove(engine, "before_cursor_execute", probe.statement)
        event.remove(Profile, "load", probe.row)
    return probe.statements, probe.rows


def _seed(me, tag, count):
    """``count`` players who are not suspended."""
    s = db.session()
    try:
        mine = s.get(Profile, me)
        row = {c.name: getattr(mine, c.name) for c in Profile.__table__.columns}
        rows = []
        for i in range(count):
            copy = dict(row)
            copy["username"] = "scl%s%d" % (tag, i)
            rows.append(copy)
        s.execute(insert(Profile), rows)
        s.commit()
    finally:
        s.close()


def _drop_seeds():
    s = db.session()
    try:
        s.execute(delete(Profile).where(Profile.username.like("scl%")))
        s.commit()
    finally:
        s.close()


def test_lift_does_not_grow_with_players(client):
    me = api.player("scaleplayer")
    try:
        _seed(me, "a", 200)

        def sweep(s):
            # One millisecond past the epoch: no suspension anywhere has run
            # out by then, so the sweep must find nothing however many
            # players exist.
            assert moderation.lift(s, 1) == 0

        first = _measure(sweep)
        assert first[0] > 0, "the probe saw no statements"
        _seed(me, "b", 2000)
        again = _measure(sweep)
        assert again[0] == first[0]
        assert again[1] <= first[1], "%d rows, was %d" % (again[1], first[1])
    finally:
        _drop_seeds()
