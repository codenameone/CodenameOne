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
"""``ScaleTest``, ported: the boards cost what they show, not what the table
holds. Ten times the runs of other players leaves the statements of a board
and of a rank lookup where they were, and the rows they load no higher.

The Java test counts statements and rows with a tracing probe; here the
statements are counted on the engine and the rows as the ORM loads them.
"""
from sqlalchemy import delete, event, insert

import api
from tells import clock, db
from tells.domain import ScoreRun
from tells.run import boards, runs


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
    event.listen(ScoreRun, "load", probe.row)
    s = db.session()
    try:
        call(s)
    finally:
        s.close()
        event.remove(engine, "before_cursor_execute", probe.statement)
        event.remove(ScoreRun, "load", probe.row)
    return probe.statements, probe.rows


def _seed(me, tag, count, score):
    """``count`` runs of distinct players, each scoring below ``me``."""
    s = db.session()
    try:
        now = clock.wall() - clock.DAY
        s.execute(insert(ScoreRun), [
            {"id": "sc%s%d" % (tag, i), "username": "sc%s%d" % (tag, i), "mode": "SOLO",
             "score": score - 1000 - i, "hands": 4060, "wins": 40, "seconds": 3600, "face_score": 20,
             "day": clock.day_of(now), "created_at": now, "struck": 0} for i in range(count)])
        s.commit()
    finally:
        s.close()


def _drop_seeds():
    s = db.session()
    try:
        s.execute(delete(ScoreRun).where(ScoreRun.id.like("sc%")))
        s.commit()
    finally:
        s.close()


def test_board_and_rank_do_not_grow_with_other_players_runs(client):
    me = api.player("scaleme")
    s = db.session()
    try:
        runs.accept(s, me, "SOLO", {"token": None, "mode": "SOLO", "score": 5950, "hands": 4060, "wins": 40,
                                    "seconds": 3600, "faceScore": 20}, clock.wall() - clock.DAY)
        s.commit()
        # Other tests' players may outrank this one: hold the rank still.
        start = boards.rank(s, me, "SOLO")
    finally:
        s.close()

    def board(s):
        boards.leaderboard(s, me, "SOLO", "ALL")

    def rank(s):
        assert boards.rank(s, me, "SOLO") == start

    try:
        _seed(me, "a", 200, 5950)
        b1 = _measure(board)
        r1 = _measure(rank)
        assert b1[0] > 0, "the probe saw no statements"
        _seed(me, "b", 2000, 5950)
        b2 = _measure(board)
        r2 = _measure(rank)
        assert b2[0] == b1[0]
        assert b2[1] <= b1[1]
        assert r2[0] == r1[0]
        assert r2[1] <= r1[1]
    finally:
        _drop_seeds()
