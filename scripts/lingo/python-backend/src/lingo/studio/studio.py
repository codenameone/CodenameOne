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
"""``Studio``: what a creator makes -- courses and their lessons, recorded
videos, live sessions -- and what it has earned."""
import base64
import binascii

from sqlalchemy import func, select

from lingo import clock, ids
from lingo.community import community
from lingo.domain import Course, Enrollment, Lesson, LiveSession, Receipt, Upload
from lingo.learn import learning
from lingo.live import live_hub
from lingo.text import one_of, optional, required
from lingo.web import Status

LEVELS = ["A1", "A2", "B1", "B2", "C1", "C2"]
KINDS = ["phrases", "conversation", "video"]
LANGUAGES = ["es-ES", "fr-FR", "de-DE", "it-IT", "pt-BR", "ja-JP"]
ACCENTS = ["indigo", "coral", "teal", "amber", "rose", "sky"]
MAX_UPLOAD = 8 * 1024 * 1024


def _int(b, name):
    v = b.get(name)
    if isinstance(v, bool) or not isinstance(v, (int, float)):
        return 0
    return int(v)


def studio(s, username):
    mine = []
    learners = 0
    for c in s.scalars(select(Course).where(Course.creator == username).order_by(Course.created_at.asc())).all():
        mine.append(learning.dto(s, c, username, None))
        learners += int(s.scalar(select(func.count(Enrollment.id)).where(Enrollment.course_id == c.id)) or 0)
    hosted = [community.dto(s, live, username) for live in
              s.scalars(select(LiveSession).where(LiveSession.host == username)
                        .order_by(LiveSession.starts_at.asc())).all()]
    earned = 0
    for r in s.scalars(select(Receipt).where(Receipt.creator == username)).all():
        earned += r.creator_share_cents
    # StudioDto(courses, sessions, earningsCents, learners)
    return {"courses": mine, "sessions": hosted, "earningsCents": earned, "learners": learners}


def _price(draft):
    price = _int(draft, "priceCents")
    if price < 0 or price > 20000:
        raise Status(400, "A price is between 0 and 200")
    return price


def create_course(s, username, draft):
    if draft is None:
        raise Status(400, "A course needs a title")
    c = Course(id=ids.next_id(), title=required(draft.get("title"), 160, "A title"),
               language=one_of(draft.get("language"), LANGUAGES, "es-ES", "A language"),
               level=one_of(draft.get("level"), LEVELS, "A1", "A level"),
               summary=optional(draft.get("summary"), 1000, "A summary"), kind="community", creator=username,
               published=0, created_at=0)
    c.price_cents = _price(draft)
    c.accent = one_of(draft.get("accent"), ACCENTS, "indigo", "A colour")
    c.created_at = clock.wall()
    s.add(c)
    s.flush()
    return learning.dto(s, c, username, None)


def add_lesson(s, username, course_id, draft):
    c = _own(s, username, course_id)
    if draft is None:
        raise Status(400, "A lesson needs a title")
    count = int(s.scalar(select(func.count(Lesson.id)).where(Lesson.course_id == c.id)) or 0)
    lesson = Lesson(id=ids.next_id(), course_id=c.id, position=count + 1,
                    title=required(draft.get("title"), 160, "A title"),
                    kind=one_of(draft.get("kind"), KINDS, "phrases", "A kind of lesson"),
                    summary=optional(draft.get("summary"), 1000, "A summary"))
    rows = draft.get("phrases") if isinstance(draft.get("phrases"), list) else []
    if len(rows) > 30:
        raise Status(400, "A lesson has at most 30 phrases")
    phrases = []
    for p in rows:
        p = p if isinstance(p, dict) else {}
        required(p.get("text"), 200, "A phrase")
        phrases.append(p)
    if lesson.kind == "phrases" and not phrases:
        raise Status(400, "Add a phrase to say")
    lesson.phrases = learning.phrases_json(phrases)
    lesson.scenario = optional(draft.get("scenario"), 1000, "A scenario")
    video = optional(draft.get("videoUrl"), 500, "A video")
    if lesson.kind == "video" and len(video) == 0:
        raise Status(400, "Record or link the video first")
    lesson.video_url = video
    lesson.minutes = max(1, min(60, _int(draft, "minutes")))
    lesson.xp = 10 + lesson.minutes * 2
    s.add(lesson)
    s.flush()
    return learning.lesson_dto(lesson, False, 0, False)


def publish(s, username, course_id):
    c = _own(s, username, course_id)
    if int(s.scalar(select(func.count(Lesson.id)).where(Lesson.course_id == c.id)) or 0) == 0:
        raise Status(409, "Add a lesson before publishing")
    c.published = 1
    s.flush()
    return learning.dto(s, c, username, None)


def upload(s, username, wanted):
    if wanted is None or not isinstance(wanted.get("data"), str):
        raise Status(400, "Nothing to upload")
    mime = wanted.get("mime") if isinstance(wanted.get("mime"), str) else ""
    if not mime.startswith("video/") and not mime.startswith("audio/"):
        raise Status(415, "Upload a video or a recording")
    text = wanted["data"]
    if len(text) > MAX_UPLOAD // 3 * 4 + 4:
        raise Status(413, "A recording is at most 8 MB")
    try:
        data = base64.b64decode(text.encode("ascii"), validate=True)
    except (ValueError, binascii.Error):
        raise Status(400, "That is not base 64")
    row = Upload(id=ids.next_id(), username=username, mime=required(mime, 64, "A type"), data=data,
                 created_at=clock.wall())
    s.add(row)
    s.flush()
    # UploadedDto(url, bytes)
    return {"url": "/media/" + row.id, "bytes": len(data)}


def schedule(s, username, draft):
    if draft is None:
        raise Status(400, "A session needs a title")
    now = clock.wall()
    starts_at = _int(draft, "startsAt")
    live = LiveSession(id=ids.next_id(), title=required(draft.get("title"), 160, "A title"),
                       language=one_of(draft.get("language"), LANGUAGES, "es-ES", "A language"),
                       level=one_of(draft.get("level"), LEVELS, "A1", "A level"), host=username,
                       starts_at=now if starts_at < now else starts_at,
                       minutes=max(15, min(180, _int(draft, "minutes"))))
    live.price_cents = _price(draft)
    live.seats = max(1, min(12, _int(draft, "seats")))
    live.state = "scheduled"
    s.add(live)
    s.flush()
    return community.dto(s, live, username)


def start(s, username, session_id):
    return _move(s, username, session_id, "live")


def end(s, username, session_id):
    return _move(s, username, session_id, "ended")


def _move(s, username, session_id, state):
    live = community.session(s, session_id)
    if live.host != username:
        raise Status(404, "No such session")
    if live.state == "ended":
        raise Status(409, "That session has ended")
    live.state = state
    s.flush()
    # Sent before the commit, as the Java server sends it inside its
    # transaction; a member who reloads at once may still read the old state.
    live_hub.session_changed(live.id, state, community.members(s, live.id))
    return community.dto(s, live, username)


def _own(s, username, course_id):
    c = None if course_id is None else s.get(Course, course_id)
    if c is None or c.creator != username:
        raise Status(404, "No such course")
    return c
