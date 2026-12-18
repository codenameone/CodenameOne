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
"""``CommunityTest``: purchases, tips, questions, the studio and live
sessions."""
import base64

from api import CREATOR, LEARNER, creator, get, learner, ok, post


def test_a_paid_course_is_bought_once_and_the_creator_earns_their_share(client):
    who = learner("buyer")
    assert post(client, "/api/courses/rolling-r/enroll", who).status_code == 402
    buy = {"kind": "course", "targetId": "rolling-r", "amountCents": 499, "method": "card"}
    declined = dict(buy)
    declined["method"] = "declined"
    assert post(client, "/api/purchases", who, declined).status_code == 402
    before = ok(get(client, "/api/studio", CREATOR))
    bought = ok(post(client, "/api/purchases", who, buy))
    assert bought["amountCents"] == 499 and bought["creatorShareCents"] == 349
    assert post(client, "/api/purchases", who, buy).status_code == 409
    assert post(client, "/api/courses/rolling-r/enroll", who).status_code == 200
    after = ok(get(client, "/api/studio", CREATOR))
    assert after["earningsCents"] == before["earningsCents"] + 349
    # A tip goes to the creator whole, and earns the patron badge.
    tip = ok(post(client, "/api/purchases", who, {"kind": "tip", "targetId": "madrid-cafe", "amountCents": 300,
                                                  "method": "card"}))
    assert tip["creatorShareCents"] == 300
    assert post(client, "/api/purchases", who, {"kind": "tip", "targetId": "spanish-travel", "amountCents": 300,
                                                "method": "card"}).status_code == 400
    assert len(ok(get(client, "/api/wallet", who))["receipts"]) == 2
    badges = ok(get(client, "/api/achievements", who))
    assert any(b["id"] == "patron" and b["unlocked"] is True for b in badges)


def test_questions_are_answered_one_level_deep(client):
    who = learner("asker")
    q = ok(post(client, "/api/courses/madrid-cafe/comments", who, {"text": "Is a cortado stronger than a latte?"}))
    a = ok(post(client, "/api/courses/madrid-cafe/comments", CREATOR,
                {"text": "Yes, much less milk.", "parentId": q["id"]}))
    assert a["creator"] is True
    # A reply to the answer joins the same thread, under the question.
    reply = ok(post(client, "/api/courses/madrid-cafe/comments", who, {"text": "Thanks!", "parentId": a["id"]}))
    assert reply["parentId"] == q["id"]
    assert post(client, "/api/courses/madrid-cafe/comments", who,
                {"text": "Hm", "parentId": "nonexistent"}).status_code == 404
    assert post(client, "/api/courses/madrid-cafe/comments", who, {"text": ""}).status_code == 400
    assert len(ok(get(client, "/api/courses/madrid-cafe/comments", who))) >= 2


def test_a_creator_writes_records_publishes_and_hosts(client):
    # A creator of its own: the demo creator's studio is what other tests
    # count.
    author = creator("author")
    course = ok(post(client, "/api/studio/courses", author, {
        "title": "Italian for food lovers", "language": "it-IT", "level": "A1", "summary": "Menus and markets",
        "priceCents": 0, "accent": "teal"}))
    cid = course["id"]
    assert post(client, "/api/studio/courses/" + cid + "/publish", author).status_code == 409
    clip = bytes([0, 0, 0, 24]) + b"ftypmp42"
    uploaded = ok(post(client, "/api/studio/uploads", author, {
        "name": "intro.mp4", "mime": "video/mp4", "data": base64.b64encode(clip).decode("ascii")}))
    url = uploaded["url"]
    assert url.startswith("/media/")
    assert post(client, "/api/studio/uploads", author, {
        "name": "x.exe", "mime": "application/octet-stream", "data": "AA=="}).status_code == 415
    # The recording plays from its address, a range at a time.
    part = client.get(url, headers={"Range": "bytes=4-7"})
    assert part.status_code == 206
    assert part.headers["Content-Range"] == "bytes 4-7/12"
    first = ok(post(client, "/api/studio/courses/" + cid + "/lessons", author,
                    {"title": "Welcome", "kind": "video", "videoUrl": url, "minutes": 2}))
    assert first["position"] == 1
    second = ok(post(client, "/api/studio/courses/" + cid + "/lessons", author, {
        "title": "Ordering", "kind": "phrases", "minutes": 3,
        "phrases": [{"text": "Un caffe, per favore", "translation": "A coffee, please", "hint": ""}]}))
    assert second["position"] == 2
    assert ok(post(client, "/api/studio/courses/" + cid + "/publish", author))["published"] is True
    # Somebody else's course is not theirs to change.
    rival = creator("rival")
    assert post(client, "/api/studio/courses/" + cid + "/publish", rival).status_code == 404
    live = ok(post(client, "/api/studio/live", author, {
        "title": "Market words", "language": "it-IT", "level": "A1", "startsAt": 0, "minutes": 30,
        "priceCents": 0, "seats": 3}))
    session = live["id"]
    attendee = learner("attendee")
    assert ok(post(client, "/api/live/" + session + "/join", attendee))["joined"] is True
    assert ok(post(client, "/api/studio/live/" + session + "/start", author))["state"] == "live"
    assert ok(post(client, "/api/studio/live/" + session + "/end", author))["state"] == "ended"
    assert post(client, "/api/live/" + session + "/join", learner("late")).status_code == 409


def test_a_paid_seat_must_be_bought(client):
    sessions = ok(get(client, "/api/live", LEARNER))
    paid = None
    for s in sessions:
        if s["priceCents"] > 0:
            paid = s
    who = learner("seatless")
    assert post(client, "/api/live/" + paid["id"] + "/join", who).status_code == 402
    assert post(client, "/api/purchases", who, {"kind": "live", "targetId": paid["id"],
                                                "amountCents": paid["priceCents"],
                                                "method": "card"}).status_code == 200
    assert post(client, "/api/live/" + paid["id"] + "/join", who).status_code == 200
