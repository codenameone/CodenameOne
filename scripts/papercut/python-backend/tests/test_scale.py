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
"""``ScaleTest``, ported: the boards cost what they show, not what the
table holds. Ten times the runs of other players leaves the statements and
rows of a board and of a rank lookup where they were.

``Scale.java`` counts the backend's statement spans; here the engine's
``before_cursor_execute`` counts statements and the ORM's ``load`` event
counts the rows read into objects. The seeds are deleted afterwards, as
``Scale.cleanup`` does, since every test shares the one database.
"""
import pytest
from sqlalchemy import delete, event

import api
from papercut import clock, db
from papercut.domain import Profile, ScoreRun
from papercut.run import boards


def _measure(call):
    """What ``call(session)`` cost: ``[statements, rows]``."""
    counts = [0, 0]

    def statement(*_):
        counts[0] += 1

    def row(*_):
        counts[1] += 1

    engine = db.engine()
    event.listen(engine, "before_cursor_execute", statement)
    event.listen(ScoreRun, "load", row)
    event.listen(Profile, "load", row)
    s = db.session()
    try:
        call(s)
    finally:
        s.close()
        event.remove(engine, "before_cursor_execute", statement)
        event.remove(ScoreRun, "load", row)
        event.remove(Profile, "load", row)
    return counts


def _seed(me, tag, count):
    """``count`` runs of distinct players, each scoring below ``me``."""
    s = db.session()
    try:
        src = s.query(ScoreRun).filter(ScoreRun.username == me).first()
        for i in range(1, count + 1):
            s.add(ScoreRun(id="sc%s%d" % (tag, i), username="sc%s%d" % (tag, i), mode=src.mode,
                           score=src.score - 1000 - i, kills=src.kills, gates=src.gates, seconds=src.seconds,
                           peak_multiplier=src.peak_multiplier, day=src.day, created_at=src.created_at,
                           struck=0))
        s.commit()
    finally:
        s.close()


@pytest.fixture
def seeds():
    yield
    s = db.session()
    try:
        s.execute(delete(ScoreRun).where(ScoreRun.id.like("sc%")))
        s.commit()
    finally:
        s.close()


def test_board_and_rank_do_not_grow_with_other_players_runs(client, seeds):
    me = api.player("scaleme")
    api.accept(me, "CLASSIC", 9000000, 4060, 40, 3600, 20, clock.wall() - clock.DAY)
    _seed(me, "a", 200)

    def board(s):
        boards.leaderboard(s, me, "CLASSIC", "ALL")

    def rank(s):
        assert boards.rank(s, me, "CLASSIC") == 1

    shown = _measure(board)
    ranked = _measure(rank)
    assert shown[0] > 0, "the probe saw no statements"
    _seed(me, "b", 2000)
    again = _measure(board)
    assert again[0] == shown[0]
    assert again[1] <= shown[1]
    ranked2 = _measure(rank)
    assert ranked2[0] == ranked[0]
    assert ranked2[1] <= ranked[1]
