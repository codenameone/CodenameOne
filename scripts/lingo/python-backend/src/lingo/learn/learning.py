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
"""``Learning``: the catalogue as a learner sees it, lessons and attempts,
experience, streaks, achievements and the weekly leaderboard.

What a list costs does not grow with the number of learners: the catalogue
counts lessons, enrolments and completions with one grouped query each, and
the leaderboard has the database sum and cut the week (``ScaleTest``).
"""
import json
import time

from sqlalchemy import and_, func, or_, select

from lingo import clock, ids
from lingo.domain import (Certificate, Course, EarnedBadge, Enrollment, LearnerStats, Lesson, LessonResult, Profile,
                          Receipt, XpEvent)
from lingo.learn import badges
from lingo.web import Status

DAILY_GOAL = 50
PASS = 60
DAY = 24 * 60 * 60 * 1000
MAX_FREEZES = 2
BOARD = 20


def today():
    # The real day, as System.currentTimeMillis gives it to the Java server.
    return int(time.time() * 1000) // DAY


def new_stats(username):
    return LearnerStats(username=username, xp=0, streak=0, best_streak=0, last_day=0, freezes=0, lessons_done=0,
                        seconds=0, spoken=0, perfect=0, pro=0)


def courses(s, username):
    mine = _enrollments_of(s, username)
    rows = s.scalars(select(Course).where(Course.published == 1).order_by(Course.created_at.asc())).all()
    out = []
    if not rows:
        return out
    course_ids = [c.id for c in rows]
    creators = []
    for c in rows:
        if c.creator and c.creator not in creators:
            creators.append(c.creator)
    sizes = {}
    for r in s.execute(select(Lesson.course_id, func.count(Lesson.id), func.coalesce(func.sum(Lesson.minutes), 0))
                       .where(Lesson.course_id.in_(course_ids)).group_by(Lesson.course_id)).all():
        sizes[r[0]] = (int(r[1]), int(r[2]))
    enrolled = {}
    for r in s.execute(select(Enrollment.course_id, func.count(Enrollment.id))
                       .where(Enrollment.course_id.in_(course_ids)).group_by(Enrollment.course_id)).all():
        enrolled[r[0]] = int(r[1])
    done = {}
    for r in s.execute(select(LessonResult.course_id, func.count(LessonResult.id))
                       .where(LessonResult.username == username, LessonResult.completed_at > 0)
                       .group_by(LessonResult.course_id)).all():
        done[r[0]] = int(r[1])
    bought = set(_targets_of(s, username, "course"))
    names = {}
    if creators:
        for p in s.scalars(select(Profile).where(Profile.username.in_(creators))).all():
            names[p.username] = p.display_name
    for c in rows:
        size = sizes.get(c.id)
        enrollment = mine.get(c.id)
        name = "Lingo" if not c.creator else names.get(c.creator, "")
        owns_it = c.price_cents == 0 or c.creator == username or c.id in bought
        out.append(_course_dto(c, name, size[0] if size else 0, size[1] if size else 0, enrollment is not None,
                               owns_it, 0 if enrollment is None else done.get(c.id, 0), enrolled.get(c.id, 0)))
    return out


def _course_dto(c, name, lessons, minutes, enrolled, owns_it, completed, learners):
    # CourseDto(id, title, language, level, summary, kind, creator, creatorName, priceCents, lessons, minutes,
    # enrolled, owned, completedLessons, accent, published, learners)
    return {"id": c.id, "title": c.title, "language": c.language, "level": c.level, "summary": c.summary,
            "kind": c.kind, "creator": c.creator, "creatorName": name, "priceCents": c.price_cents,
            "lessons": lessons, "minutes": minutes, "enrolled": enrolled, "owned": owns_it,
            "completedLessons": completed, "accent": c.accent, "published": bool(c.published),
            "learners": learners}


def _targets_of(s, username, kind):
    return list(s.scalars(select(Receipt.target_id).where(Receipt.username == username, Receipt.kind == kind)).all())


def course(s, username, course_id):
    c = visible(s, username, course_id)
    enrollment = _enrollments_of(s, username).get(course_id)
    # CourseDetailDto(course, lessons)
    return {"course": dto(s, c, username, enrollment), "lessons": lessons_of(s, c, username)}


def enroll(s, username, course_id):
    c = visible(s, username, course_id)
    if not owns(s, username, c):
        raise Status(402, "Buy this course to join it")
    enrollment = _enrollments_of(s, username).get(course_id)
    if enrollment is None:
        enrollment = Enrollment(id=ids.sha256(username + "|" + course_id), username=username, course_id=course_id,
                                enrolled_at=clock.wall(), completed_at=0)
        s.add(enrollment)
        s.flush()
        unlock(s, username, stats_row(s, username, True))
    return dto(s, c, username, enrollment)


def visible(s, username, course_id):
    c = None if course_id is None else s.get(Course, course_id)
    if c is None or (not c.published and c.creator != username):
        raise Status(404, "No such course")
    return c


def owns(s, username, c):
    if c.price_cents == 0 or c.creator == username:
        return True
    return s.scalar(select(Receipt.id).where(Receipt.username == username, Receipt.kind == "course",
                                             Receipt.target_id == c.id).limit(1)) is not None


def _lessons(s, course_id):
    return s.scalars(select(Lesson).where(Lesson.course_id == course_id).order_by(Lesson.position.asc())).all()


def _results(s, username, course_id):
    return s.scalars(select(LessonResult).where(LessonResult.username == username,
                                                LessonResult.course_id == course_id)).all()


def dto(s, c, username, enrollment):
    rows = _lessons(s, c.id)
    minutes = 0
    for lesson in rows:
        minutes += lesson.minutes
    done = 0
    if enrollment is not None:
        for r in _results(s, username, c.id):
            if r.completed_at > 0:
                done += 1
    learners = s.scalar(select(func.count(Enrollment.id)).where(Enrollment.course_id == c.id))
    return _course_dto(c, name_of(s, c.creator), len(rows), minutes, enrollment is not None, owns(s, username, c),
                       done, int(learners or 0))


def lessons_of(s, c, username):
    mine = {}
    for r in _results(s, username, c.id):
        mine[r.lesson_id] = r
    out = []
    opened = True
    for lesson in _lessons(s, c.id):
        r = mine.get(lesson.id)
        completed = r is not None and r.completed_at > 0
        out.append(lesson_dto(lesson, completed, 0 if r is None else r.best_score, not opened))
        opened = completed
    return out


def lesson_dto(lesson, completed, best, locked):
    # LessonDto(id, courseId, position, title, kind, summary, phrases, scenario, videoUrl, minutes, xp,
    # completed, bestScore, locked)
    return {"id": lesson.id, "courseId": lesson.course_id, "position": lesson.position, "title": lesson.title,
            "kind": lesson.kind, "summary": lesson.summary, "phrases": phrases(lesson.phrases),
            "scenario": lesson.scenario, "videoUrl": lesson.video_url, "minutes": lesson.minutes, "xp": lesson.xp,
            "completed": completed, "bestScore": best, "locked": locked}


def phrases(text):
    out = []
    if not text:
        return out
    try:
        tree = json.loads(text)
    except ValueError:
        return out
    if isinstance(tree, list):
        for item in tree:
            if isinstance(item, dict):
                # PhraseDto(text, translation, hint)
                out.append({"text": _text(item.get("text")), "translation": _text(item.get("translation")),
                            "hint": _text(item.get("hint"))})
    return out


def phrases_json(rows):
    out = []
    for p in rows or []:
        out.append({"text": p.get("text") or "", "translation": p.get("translation") or "",
                    "hint": p.get("hint") or ""})
    return json.dumps(out, separators=(",", ":"), ensure_ascii=False)


def _text(value):
    return value if isinstance(value, str) else ""


def _int(b, name):
    v = None if b is None else b.get(name)
    if isinstance(v, bool) or not isinstance(v, (int, float)):
        return 0
    return int(v)


def attempt(s, username, lesson_id, body):
    lesson = None if lesson_id is None else s.get(Lesson, lesson_id)
    if lesson is None or body is None:
        raise Status(404, "No such lesson")
    c = visible(s, username, lesson.course_id)
    enrollment = _enrollments_of(s, username).get(c.id)
    if enrollment is None:
        raise Status(409, "Join the course first")
    for step in lessons_of(s, c, username):
        if step["id"] == lesson_id and step["locked"]:
            raise Status(409, "Finish the lesson before this one first")
    score = max(0, min(100, _int(body, "score")))
    seconds = max(0, min(3600, _int(body, "seconds")))
    spoken = max(0, min(100, _int(body, "spoken")))
    now = clock.wall()
    result = None
    for r in _results(s, username, c.id):
        if r.lesson_id == lesson_id:
            result = r
    first = result is None or result.completed_at == 0
    if result is None:
        result = LessonResult(id=ids.sha256(username + "|" + lesson_id), username=username, lesson_id=lesson_id,
                              course_id=c.id, best_score=0, attempts=0, completed_at=0)
        s.add(result)
    result.attempts = result.attempts + 1
    result.best_score = max(result.best_score, score)
    passed = score >= PASS
    if passed and result.completed_at == 0:
        result.completed_at = now
    if not passed:
        xp = 2
    elif first:
        xp = lesson.xp * score // 100 + (5 if score == 100 else 0)
    else:
        xp = max(1, lesson.xp // 5)
    stats = stats_row(s, username, True)
    day = today()
    practised(stats, day)
    stats.xp += xp
    stats.seconds += seconds
    stats.spoken += spoken
    if passed and first:
        stats.lessons_done += 1
    if score == 100:
        stats.perfect += 1
    _record(s, username, lesson_id, xp, seconds, day, now)
    s.flush()
    completed = False
    certificate_id = ""
    from lingo.cert import certificates
    if passed and enrollment.completed_at == 0 and _all_done(s, username, c):
        enrollment.completed_at = now
        completed = True
        certificate_id = certificates.issue(s, username, c, _lesson_minutes(s, c)).id
    elif enrollment.completed_at != 0:
        certificate_id = certificates.issue(s, username, c, _lesson_minutes(s, c)).id
    s.flush()
    unlocked = unlock(s, username, stats)
    earned_xp = xp
    for b in unlocked:
        earned_xp += b["xp"]
    # ProgressDto(xpEarned, stats, unlocked, courseCompleted, certificateId)
    return {"xpEarned": earned_xp, "stats": describe(s, username, stats), "unlocked": unlocked,
            "courseCompleted": completed, "certificateId": certificate_id}


def practised(stats, day):
    last = stats.last_day
    if last == day:
        return
    if last == day - 1:
        stats.streak += 1
    elif last == day - 2 and stats.freezes > 0 and stats.streak > 0:
        stats.freezes -= 1
        stats.streak += 1
    else:
        stats.streak = 1
    if stats.streak % 7 == 0 and stats.freezes < MAX_FREEZES:
        stats.freezes += 1
    stats.best_streak = max(stats.best_streak, stats.streak)
    stats.last_day = day


def _record(s, username, lesson_id, xp, seconds, day, now):
    s.add(XpEvent(id=ids.next_id(), username=username, lesson_id=lesson_id or "", xp=xp, day=day, seconds=seconds,
                  created_at=now))


def _all_done(s, username, c):
    rows = _lessons(s, c.id)
    if not rows:
        return False
    done = 0
    for r in _results(s, username, c.id):
        if r.completed_at > 0:
            done += 1
    return done >= len(rows)


def _lesson_minutes(s, c):
    minutes = 0
    for lesson in _lessons(s, c.id):
        minutes += lesson.minutes
    return minutes


def current_stats(s, username):
    st = s.get(LearnerStats, username)
    return new_stats(username) if st is None else st


def stats_row(s, username, create):
    st = s.get(LearnerStats, username)
    if st is None:
        st = new_stats(username)
        if create:
            s.add(st)
            s.flush()
    return st


def stats(s, username):
    return describe(s, username, current_stats(s, username))


def describe(s, username, st):
    day = today()
    week = [0] * 7
    for e in s.scalars(select(XpEvent).where(XpEvent.username == username, XpEvent.day >= day - 6)).all():
        at = e.day - (day - 6)
        if 0 <= at < 7:
            week[at] += e.xp
    lvl = level(st.xp)
    streak = st.streak
    if st.last_day < day - 1 and not (st.last_day == day - 2 and st.freezes > 0):
        streak = 0
    # StatsDto(xp, level, levelXp, nextLevelXp, streak, bestStreak, todayXp, dailyGoal, lessonsDone, minutes,
    # freezes, pro, week)
    return {"xp": st.xp, "level": lvl, "levelXp": st.xp - level_start(lvl),
            "nextLevelXp": level_start(lvl + 1) - level_start(lvl), "streak": streak, "bestStreak": st.best_streak,
            "todayXp": week[6], "dailyGoal": DAILY_GOAL, "lessonsDone": st.lessons_done, "minutes": st.seconds // 60,
            "freezes": st.freezes, "pro": bool(st.pro), "week": week}


def level_start(n):
    return 50 * n * (n - 1)


def level(xp):
    n = 1
    while level_start(n + 1) <= xp:
        n += 1
    return n


def achievements(s, username):
    held = {}
    for b in s.scalars(select(EarnedBadge).where(EarnedBadge.username == username)).all():
        held[b.achievement_id] = b.unlocked_at
    counts = _counts(s, username, current_stats(s, username))
    return [b.dto(counts.value(b.metric), held.get(b.id, 0)) for b in badges.ALL]


def unlock(s, username, st):
    held = [b.achievement_id for b in s.scalars(select(EarnedBadge).where(EarnedBadge.username == username)).all()]
    out = []
    now = clock.wall()
    counts = _counts(s, username, st)
    for b in badges.earned(counts, held):
        s.add(EarnedBadge(id=ids.sha256(username + "|" + b.id), username=username, achievement_id=b.id,
                          unlocked_at=now))
        st.xp += b.xp
        out.append(b.dto(counts.value(b.metric), now))
    if out:
        total = 0
        for b in out:
            total += b["xp"]
        _record(s, username, "", total, 0, today(), now)
        s.flush()
    return out


def _counts(s, username, st):
    languages = []
    for e in s.scalars(select(Enrollment).where(Enrollment.username == username)).all():
        c = s.get(Course, e.course_id)
        if c is not None and prefix(c.language) not in languages:
            languages.append(prefix(c.language))
    tips = s.scalar(select(func.count(Receipt.id)).where(Receipt.username == username, Receipt.kind == "tip"))
    certs = s.scalar(select(func.count(Certificate.id)).where(Certificate.username == username))
    return badges.Counts(st, int(certs or 0), len(languages), int(tips or 0))


def prefix(tag):
    dash = tag.find("-")
    return tag if dash < 0 else tag[:dash]


def leaderboard(s, username):
    day = today()
    monday = day - ((day + 3) % 7)
    total = func.sum(XpEvent.xp)
    names = []
    xp = []
    for r in s.execute(select(XpEvent.username, total).where(XpEvent.day >= monday).group_by(XpEvent.username)
                       .order_by(total.desc(), XpEvent.username.asc()).limit(BOARD)).all():
        names.append(r[0])
        xp.append(int(r[1] or 0))
    my_rank = names.index(username) + 1 if username in names else 0
    if my_rank == 0:
        mine = int(s.scalar(select(func.coalesce(func.sum(XpEvent.xp), 0))
                            .where(XpEvent.username == username, XpEvent.day >= monday)) or 0)
        ahead = (select(XpEvent.username).where(XpEvent.day >= monday).group_by(XpEvent.username)
                 .having(or_(func.sum(XpEvent.xp) > mine,
                             and_(func.sum(XpEvent.xp) == mine, XpEvent.username < username))).subquery())
        my_rank = int(s.scalar(select(func.count()).select_from(ahead)) or 0) + 1
        at = min(my_rank - 1, len(names))
        names.insert(at, username)
        xp.insert(at, mine)
    shown = {}
    for p in s.scalars(select(Profile).where(Profile.username.in_(names))).all():
        shown[p.username] = p
    out = []
    for i in range(len(names)):
        name = names[i]
        me = name == username
        if i >= BOARD and not me:
            continue
        p = shown.get(name)
        if p is None:
            continue
        st = current_stats(s, name)
        # LeaderEntryDto(rank, displayName, xp, streak, me)
        out.append({"rank": my_rank if me else i + 1, "displayName": p.display_name, "xp": xp[i],
                    "streak": st.streak, "me": me})
    return out


def _enrollments_of(s, username):
    out = {}
    for e in s.scalars(select(Enrollment).where(Enrollment.username == username)).all():
        out[e.course_id] = e
    return out


def name_of(s, username):
    if not username:
        return "Lingo"
    p = s.get(Profile, username)
    return "" if p is None else p.display_name
