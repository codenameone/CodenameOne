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
"""``Catalogue``: the courses a new server starts with (``seed_files``, the
Java server's ``seed/courses.json`` and videos), the demo live sessions and
the demo learners' progress."""
import base64
import json

from sqlalchemy import select

from lingo import clock, ids
from lingo.domain import Course, Enrollment, LearnerStats, Lesson, LessonResult, LiveSession, Upload, XpEvent
from lingo.learn import learning, seed_files

HOUR = 60 * 60 * 1000


def seed(s, creator):
    root = json.loads(seed_files.COURSES)
    now = clock.wall()
    order = 0
    for c in root["courses"]:
        community = c.get("community") is True
        course_id = c["id"]
        order += 1
        if (community and creator is None) or s.get(Course, course_id) is not None:
            continue
        course = Course(id=course_id, title=c["title"], language=c["language"], level=c["level"],
                        summary=c["summary"], accent=c["accent"], kind="community" if community else "ai",
                        creator=creator if community else "", price_cents=int(c["price"]), published=1,
                        created_at=now - 100000 + order * 1000)
        s.add(course)
        position = 0
        for item in c["lessons"]:
            position += 1
            s.add(_lesson(s, course, item, position, creator))
    s.flush()


def _lesson(s, course, item, position, creator):
    rows = []
    if isinstance(item.get("phrases"), list):
        for p in item["phrases"]:
            rows.append({"text": p[0], "translation": p[1], "hint": p[2]})
    scenario = item.get("scenario")
    lesson = Lesson(id=course.id + "-" + str(position), course_id=course.id, position=position, title=item["title"],
                    kind=item["kind"], summary=item["summary"], phrases=learning.phrases_json(rows),
                    scenario=scenario if isinstance(scenario, str) else "", video_url="")
    video = item.get("video")
    if isinstance(video, str):
        upload = Upload(id=ids.next_id(), username="" if creator is None else creator, mime="video/mp4",
                        data=base64.b64decode("".join(seed_files.VIDEOS[video])), created_at=clock.wall())
        s.add(upload)
        lesson.video_url = "/media/" + upload.id
    minutes = int(item["minutes"])
    lesson.minutes = minutes
    lesson.xp = 10 + minutes * 2
    return lesson


def seed_live(s, host):
    if s.scalar(select(LiveSession.id).where(LiveSession.host == host).limit(1)) is not None:
        return
    now = clock.wall()
    s.add(_live(host, "Pronunciation clinic: the Spanish R", "A2", now + HOUR // 4, 30, 0, 8))
    s.add(_live(host, "Mock DELE speaking exam", "B1", now + 26 * HOUR, 45, 1200, 4))
    s.add(_live(host, "Tapas vocabulary night", "A1", now + 50 * HOUR, 40, 500, 10))
    s.flush()


def _live(host, title, level, at, minutes, price, seats):
    return LiveSession(id=ids.next_id(), title=title, language="es-ES", level=level, host=host, starts_at=at,
                       minutes=minutes, price_cents=price, seats=seats, state="scheduled")


def seed_progress(s, username, done, xp, days):
    if s.get(LearnerStats, username) is not None:
        return
    now = clock.wall()
    today = learning.today()
    s.add(Enrollment(id=ids.sha256(username + "|spanish-travel"), username=username, course_id="spanish-travel",
                     enrolled_at=now - days * learning.DAY, completed_at=0))
    for i in range(1, done + 1):
        s.add(LessonResult(id=ids.sha256(username + "|spanish-travel-" + str(i)), username=username,
                           lesson_id="spanish-travel-" + str(i), course_id="spanish-travel", best_score=78 + i * 4,
                           attempts=1, completed_at=now - (done - i) * learning.DAY))
    for day in range(days):
        s.add(XpEvent(id=ids.next_id(), username=username, lesson_id="", xp=xp // days, day=today - day,
                      seconds=300, created_at=now - day * learning.DAY))
    st = learning.new_stats(username)
    st.xp = xp // days * days
    st.streak = days
    st.best_streak = days
    st.last_day = today
    st.lessons_done = done
    st.seconds = days * 300
    st.spoken = done * 5
    s.add(st)
    s.flush()
