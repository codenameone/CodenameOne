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
"""``ScaleTest``: the leaderboard and the course list cost what they show,
not what the tables hold. Ten times the other learners leaves their
statements where they were, and the rows they load no higher.

The Java test counts statements and rows with a tracing probe; here the
statements are counted on the engine and the rows as the ORM loads them.
"""
from sqlalchemy import delete, event, insert

from api import learner

from lingo import db
from lingo.domain import Enrollment, Profile, XpEvent
from lingo.learn import learning


class _Probe:
    def __init__(self):
        self.statements = 0
        self.rows = 0

    def statement(self, *args):
        self.statements += 1

    def row(self, *args):
        self.rows += 1


_LOADED = (XpEvent, Profile, Enrollment)


def _measure(call):
    probe = _Probe()
    engine = db.engine()
    event.listen(engine, "before_cursor_execute", probe.statement)
    for model in _LOADED:
        event.listen(model, "load", probe.row)
    s = db.session()
    try:
        call(s)
    finally:
        s.close()
        event.remove(engine, "before_cursor_execute", probe.statement)
        for model in _LOADED:
            event.remove(model, "load", probe.row)
    return probe.statements, probe.rows


def _now():
    import time
    return int(time.time() * 1000)


def _seed(course_id, tag, count):
    """``count`` other learners, each behind the caller and enrolled in the
    caller's course."""
    now = _now()
    names = ["sc%s%d" % (tag, i) for i in range(count)]
    s = db.session()
    try:
        s.execute(insert(XpEvent), [{"id": n, "username": n, "lesson_id": "scale", "xp": 5000000 - 1000 - i,
                                     "day": now // 86400000, "seconds": 0, "created_at": now}
                                    for i, n in enumerate(names)])
        s.execute(insert(Profile), [{"username": n, "display_name": n, "phone": "", "language": "en",
                                     "target_language": "", "created_at": now} for n in names])
        s.execute(insert(Enrollment), [{"id": n, "username": n, "course_id": course_id, "enrolled_at": now,
                                        "completed_at": 0} for n in names])
        s.commit()
    finally:
        s.close()


def _count(model, clause):
    s = db.session()
    try:
        return s.query(model).filter(clause).count()
    finally:
        s.close()


def _drop_seeds():
    s = db.session()
    try:
        for model, column in ((XpEvent, XpEvent.id), (Profile, Profile.username), (Enrollment, Enrollment.id)):
            s.execute(delete(model).where(column.like("sc%")))
        s.commit()
    finally:
        s.close()


def test_leaderboard_and_courses_do_not_grow_with_other_learners(client):
    me = learner("scalelearner")
    now = _now()
    s = db.session()
    try:
        s.add(XpEvent(id="scale-" + me, username=me, lesson_id="scale", xp=5000000, day=now // 86400000, seconds=0,
                      created_at=now))
        course_id = next(c["id"] for c in learning.courses(s, me) if c["priceCents"] == 0)
        learning.enroll(s, me, course_id)
        s.commit()
        shown = len(learning.courses(s, me))
    finally:
        s.close()

    def board(s):
        assert len(learning.leaderboard(s, me)) == 20

    def listing(s):
        assert len(learning.courses(s, me)) == shown

    try:
        _seed(course_id, "a", 200)
        b1 = _measure(board)
        l1 = _measure(listing)
        assert b1[0] > 0 and l1[0] > 0, "the probe saw no statements"
        _seed(course_id, "b", 2000)
        assert _count(XpEvent, XpEvent.username.like("scb%")) == 2000, "XP seed missing"
        assert _count(Enrollment, Enrollment.course_id == course_id) > 2200, "enrollment seed missing"
        b2 = _measure(board)
        l2 = _measure(listing)
        assert b2[0] == b1[0]
        assert b2[1] <= b1[1], (b2, b1)
        assert l2[0] == l1[0]
        assert l2[1] <= l1[1], (l2, l1)
    finally:
        _drop_seeds()
