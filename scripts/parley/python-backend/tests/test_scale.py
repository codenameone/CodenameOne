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

"""``ScaleTest``: contact search costs what it shows, not what the table
holds. Ten times the matching accounts leaves its statements where they
were, and the rows it loads no higher.

The Java test counts statements and rows with a tracing probe; here the
statements are counted on the engine and the rows as the ORM loads them.
"""
from sqlalchemy import delete, event, insert

import api
from parley import clock, db
from parley.contact import contacts
from parley.domain import Profile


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


def _seed(tag, count):
    now = clock.wall()
    s = db.session()
    try:
        s.execute(insert(Profile), [{"username": "scalq%s%d" % (tag, i), "display_name": "scalq%s%d" % (tag, i),
                                     "created_at": now} for i in range(1, count + 1)])
        s.commit()
    finally:
        s.close()


def test_contact_search_does_not_grow_with_matching_accounts(client):
    me = api.user("scaleviewer")
    api.user("scalqtarget")
    _seed("a", 200)
    first = _measure(lambda s: _twenty(s, me))
    assert first[0] > 0, "the probe saw no statements"
    _seed("b", 2000)
    again = _measure(lambda s: _twenty(s, me))
    assert again[0] == first[0]
    assert again[1] <= first[1], "%d rows, was %d" % (again[1], first[1])


def _twenty(s, me):
    assert len(contacts.search(s, me, "scalq")) == 20
