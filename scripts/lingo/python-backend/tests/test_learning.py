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
"""``LearningTest``: lessons, experience, the leaderboard, achievements,
certificates and the tutor."""
import base64
import threading
import time

from api import LEARNER, SECOND_LEARNER, get, learner, ok, post

from java.com.codename1.pdf import PdfSignatureInfo

from lingo import db
from lingo.ai import claude_client
from lingo.domain import XpEvent


def _attempt(score):
    return {"score": score, "seconds": 120, "spoken": 5}


def _ids(achievements):
    return [a["id"] for a in achievements]


def test_a_course_ends_with_a_signed_certificate_anyone_can_check(client):
    who = learner("graduate")
    # Not joined yet: no lesson counts.
    assert post(client, "/api/lessons/french-essentials-1/attempt", who, _attempt(90)).status_code == 409
    assert ok(post(client, "/api/courses/french-essentials/enroll", who))["enrolled"] is True
    # Lessons open in order.
    assert post(client, "/api/lessons/french-essentials-3/attempt", who, _attempt(90)).status_code == 409
    first = ok(post(client, "/api/lessons/french-essentials-1/attempt", who, _attempt(100)))
    # The lesson's XP, five more for a perfect score, and each badge's.
    badges = sum(b["xp"] for b in first["unlocked"])
    assert first["xpEarned"] == 10 + 4 * 2 + 5 + badges
    assert "first-words" in _ids(first["unlocked"])
    assert "perfect-pitch" in _ids(first["unlocked"])
    assert first["stats"]["streak"] == 1
    # A failed try earns a little and opens nothing.
    assert ok(post(client, "/api/lessons/french-essentials-2/attempt", who, _attempt(30)))["xpEarned"] == 2
    assert post(client, "/api/lessons/french-essentials-3/attempt", who, _attempt(90)).status_code == 409
    last = None
    for lesson in range(2, 5):
        last = ok(post(client, "/api/lessons/french-essentials-%d/attempt" % lesson, who, _attempt(85)))
    assert last["courseCompleted"] is True
    assert "graduate" in _ids(last["unlocked"])
    cid = last["certificateId"]
    assert cid
    listed = ok(get(client, "/api/certificates", who))
    assert listed[0]["courseTitle"] == "French Essentials"
    assert listed[0]["learnerName"] == "graduate"
    pdf = base64.b64decode(ok(get(client, "/api/certificates/" + cid + "/pdf", who))["pdf"])
    signatures = PdfSignatureInfo.find(pdf)
    assert len(signatures) == 1
    assert signatures[0].isDigestValid()
    assert signatures[0].coversWholeDocument()
    # Anyone may check it, with no account.
    checked = ok(get(client, "/api/verify/" + cid))
    assert checked["found"] is True and checked["valid"] is True
    assert checked["courseTitle"] == "French Essentials"
    page = client.get("/verify/" + cid)
    assert page.status_code == 200
    assert "Genuine" in page.get_data(as_text=True)
    # Somebody else's certificate cannot be downloaded.
    other = learner("nosy")
    assert get(client, "/api/certificates/" + cid + "/pdf", other).status_code == 404
    # Completing again issues no second certificate.
    again = ok(post(client, "/api/lessons/french-essentials-4/attempt", who, _attempt(95)))
    assert again["certificateId"] == cid
    assert len(ok(get(client, "/api/certificates", who))) == 1


def test_the_leaderboard_ranks_this_week(client):
    board = ok(get(client, "/api/leaderboard", LEARNER))
    assert len(board) >= 6, board
    previous = None
    me = False
    for entry in board:
        assert previous is None or entry["xp"] <= previous
        previous = entry["xp"]
        me = me or entry["me"] is True
    assert me


def _earn(username, xp):
    now = int(time.time() * 1000)
    s = db.session()
    try:
        s.add(XpEvent(id="board-" + username, username=username, lesson_id="board", xp=xp, day=now // 86400000,
                      seconds=0, created_at=now))
        s.commit()
    finally:
        s.close()


def test_a_learner_outside_the_top_twenty_is_ranked_and_placed_last(client):
    # Twenty-one learners far ahead of anyone else this week, and the
    # caller just behind them, so the caller ranks exactly 22nd.
    for i in range(21):
        _earn(learner("sprinter%d" % i), 1000000 + i)
    me = learner("chaser")
    _earn(me, 999999)
    board = ok(get(client, "/api/leaderboard", me))
    assert len(board) == 21, board
    for i in range(20):
        assert board[i]["rank"] == i + 1
        assert board[i]["xp"] == 1000020 - i
        assert board[i]["me"] is False
    assert board[20]["me"] is True
    assert board[20]["rank"] == 22
    assert board[20]["xp"] == 999999


def test_achievements_show_progress_towards_each(client):
    every = ok(get(client, "/api/achievements", SECOND_LEARNER))
    assert len(every) == 10
    for a in every:
        assert a["progress"] <= a["goal"], a


def test_the_tutor_says_when_no_cloud_model_is_configured(client):
    who = learner("talker")
    answer = ok(post(client, "/api/tutor/reply", who, {"language": "es-ES", "level": "A1", "scenario": "a cafe",
                                                       "turns": [{"role": "user", "text": "Hola"}]}))
    assert answer["available"] is False


def test_others_are_served_while_the_tutor_thinks(app, client, monkeypatch):
    who = learner("patient")
    others = []

    class Model:
        def is_live(self):
            return True

        def message(self, body):
            other = threading.Thread(
                target=lambda: others.append(get(app.test_client(), "/api/achievements", SECOND_LEARNER).status_code))
            other.start()
            other.join(10)
            return {"content": [{"type": "text", "text": "Hola"}]}

    monkeypatch.setattr(claude_client, "client", Model)
    ok(post(client, "/api/tutor/reply", who, {"language": "es-ES", "level": "A1", "scenario": "a cafe",
                                              "turns": [{"role": "user", "text": "Hola"}]}))
    assert others == [200]
