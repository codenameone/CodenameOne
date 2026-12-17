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
"""The tables: ``domain`` and ``db/migration`` of the Java server, as
SQLAlchemy models.

The columns are the Java schema's, so either server opens the other's
database: times are epoch milliseconds in BIGINT and flags are SMALLINT 0
or 1. Files (certificates, uploads, the signing key) are sized for
megabytes, which MySQL's plain BLOB is not.

``Account``, ``SignIn``, ``AuthCode`` and ``RefreshToken`` are this server's
own: the Java one keeps sign-ins in Spring Security's tables, which a
Python server has no reason to imitate.
"""
from sqlalchemy import BigInteger, Integer, LargeBinary, SmallInteger, String, Text
from sqlalchemy.orm import DeclarativeBase, Mapped, mapped_column

FILE = 2 ** 32 - 1


class Base(DeclarativeBase):
    pass


class Profile(Base):
    __tablename__ = "profile"
    username: Mapped[str] = mapped_column(String(190), primary_key=True)
    display_name: Mapped[str] = mapped_column(String(120))
    phone: Mapped[str] = mapped_column(String(32), default="")
    language: Mapped[str] = mapped_column(String(8), default="en")
    target_language: Mapped[str] = mapped_column(String(16), default="")
    created_at: Mapped[int] = mapped_column(BigInteger, default=0)


class Preference(Base):
    __tablename__ = "preference"
    username: Mapped[str] = mapped_column(String(190), primary_key=True)
    theme: Mapped[str] = mapped_column(String(8), default="system")
    notify_reminders: Mapped[int] = mapped_column(SmallInteger, default=1)
    notify_live: Mapped[int] = mapped_column(SmallInteger, default=1)
    wifi_only_model: Mapped[int] = mapped_column(SmallInteger, default=0)
    cloud_tutor: Mapped[int] = mapped_column(SmallInteger, default=1)


class ClosedAccount(Base):
    __tablename__ = "closed_account"
    username_hash: Mapped[str] = mapped_column(String(64), primary_key=True)
    closed_at: Mapped[int] = mapped_column(BigInteger, default=0)


class LiveTicket(Base):
    __tablename__ = "live_ticket"
    ticket_hash: Mapped[str] = mapped_column(String(64), primary_key=True)
    username: Mapped[str] = mapped_column(String(190))
    expires_at: Mapped[int] = mapped_column(BigInteger, default=0)


class PushDevice(Base):
    __tablename__ = "push_device"
    id: Mapped[str] = mapped_column(String(64), primary_key=True)
    username: Mapped[str] = mapped_column(String(190), index=True)
    provider: Mapped[str] = mapped_column(String(16))
    token: Mapped[str] = mapped_column(String(1024))
    platform: Mapped[str] = mapped_column(String(32), default="")
    updated_at: Mapped[int] = mapped_column(BigInteger, default=0)


class Course(Base):
    __tablename__ = "course"
    id: Mapped[str] = mapped_column(String(64), primary_key=True)
    title: Mapped[str] = mapped_column(String(160))
    language: Mapped[str] = mapped_column(String(16))
    level: Mapped[str] = mapped_column(String(8))
    summary: Mapped[str] = mapped_column(String(1000), default="")
    kind: Mapped[str] = mapped_column(String(16))
    creator: Mapped[str] = mapped_column(String(190), default="")
    price_cents: Mapped[int] = mapped_column(Integer, default=0)
    accent: Mapped[str] = mapped_column(String(16), default="")
    published: Mapped[int] = mapped_column(SmallInteger, default=0)
    created_at: Mapped[int] = mapped_column(BigInteger, default=0)


class Lesson(Base):
    __tablename__ = "lesson"
    id: Mapped[str] = mapped_column(String(64), primary_key=True)
    course_id: Mapped[str] = mapped_column(String(64), index=True)
    position: Mapped[int] = mapped_column(Integer, default=0)
    title: Mapped[str] = mapped_column(String(160))
    kind: Mapped[str] = mapped_column(String(16))
    summary: Mapped[str] = mapped_column(String(1000), default="")
    phrases: Mapped[str] = mapped_column(Text, default="[]")
    scenario: Mapped[str] = mapped_column(String(1000), default="")
    video_url: Mapped[str] = mapped_column(String(500), default="")
    minutes: Mapped[int] = mapped_column(Integer, default=0)
    xp: Mapped[int] = mapped_column(Integer, default=0)


class Enrollment(Base):
    __tablename__ = "enrollment"
    id: Mapped[str] = mapped_column(String(64), primary_key=True)
    username: Mapped[str] = mapped_column(String(190), index=True)
    course_id: Mapped[str] = mapped_column(String(64), index=True)
    enrolled_at: Mapped[int] = mapped_column(BigInteger, default=0)
    completed_at: Mapped[int] = mapped_column(BigInteger, default=0)


class LessonResult(Base):
    __tablename__ = "lesson_result"
    id: Mapped[str] = mapped_column(String(64), primary_key=True)
    username: Mapped[str] = mapped_column(String(190), index=True)
    lesson_id: Mapped[str] = mapped_column(String(64))
    course_id: Mapped[str] = mapped_column(String(64))
    best_score: Mapped[int] = mapped_column(Integer, default=0)
    attempts: Mapped[int] = mapped_column(Integer, default=0)
    completed_at: Mapped[int] = mapped_column(BigInteger, default=0)


class XpEvent(Base):
    __tablename__ = "xp_event"
    id: Mapped[str] = mapped_column(String(64), primary_key=True)
    username: Mapped[str] = mapped_column(String(190), index=True)
    lesson_id: Mapped[str] = mapped_column(String(64), default="")
    xp: Mapped[int] = mapped_column(Integer, default=0)
    day: Mapped[int] = mapped_column(Integer, default=0, index=True)
    seconds: Mapped[int] = mapped_column(Integer, default=0)
    created_at: Mapped[int] = mapped_column(BigInteger, default=0)


class LearnerStats(Base):
    __tablename__ = "learner_stats"
    username: Mapped[str] = mapped_column(String(190), primary_key=True)
    xp: Mapped[int] = mapped_column(Integer, default=0)
    streak: Mapped[int] = mapped_column(Integer, default=0)
    best_streak: Mapped[int] = mapped_column(Integer, default=0)
    last_day: Mapped[int] = mapped_column(Integer, default=0)
    freezes: Mapped[int] = mapped_column(Integer, default=0)
    lessons_done: Mapped[int] = mapped_column(Integer, default=0)
    seconds: Mapped[int] = mapped_column(Integer, default=0)
    spoken: Mapped[int] = mapped_column(Integer, default=0)
    perfect: Mapped[int] = mapped_column(Integer, default=0)
    pro: Mapped[int] = mapped_column(SmallInteger, default=0)


class EarnedBadge(Base):
    __tablename__ = "earned_badge"
    id: Mapped[str] = mapped_column(String(64), primary_key=True)
    username: Mapped[str] = mapped_column(String(190), index=True)
    achievement_id: Mapped[str] = mapped_column(String(32))
    unlocked_at: Mapped[int] = mapped_column(BigInteger, default=0)


class Comment(Base):
    __tablename__ = "comment"
    id: Mapped[str] = mapped_column(String(64), primary_key=True)
    course_id: Mapped[str] = mapped_column(String(64), index=True)
    parent_id: Mapped[str] = mapped_column(String(64), default="")
    author: Mapped[str] = mapped_column(String(190))
    text: Mapped[str] = mapped_column(String(2000))
    created_at: Mapped[int] = mapped_column(BigInteger, default=0)


class LiveSession(Base):
    __tablename__ = "live_session"
    id: Mapped[str] = mapped_column(String(64), primary_key=True)
    title: Mapped[str] = mapped_column(String(160))
    language: Mapped[str] = mapped_column(String(16))
    level: Mapped[str] = mapped_column(String(8))
    host: Mapped[str] = mapped_column(String(190), index=True)
    starts_at: Mapped[int] = mapped_column(BigInteger, default=0)
    minutes: Mapped[int] = mapped_column(Integer, default=0)
    price_cents: Mapped[int] = mapped_column(Integer, default=0)
    seats: Mapped[int] = mapped_column(Integer, default=0)
    state: Mapped[str] = mapped_column(String(16), default="scheduled")


class Seat(Base):
    __tablename__ = "seat"
    id: Mapped[str] = mapped_column(String(64), primary_key=True)
    session_id: Mapped[str] = mapped_column(String(64), index=True)
    username: Mapped[str] = mapped_column(String(190), index=True)
    joined_at: Mapped[int] = mapped_column(BigInteger, default=0)


class Receipt(Base):
    __tablename__ = "receipt"
    id: Mapped[str] = mapped_column(String(64), primary_key=True)
    username: Mapped[str] = mapped_column(String(190), index=True)
    kind: Mapped[str] = mapped_column(String(16))
    target_id: Mapped[str] = mapped_column(String(64), default="")
    description: Mapped[str] = mapped_column(String(200), default="")
    amount_cents: Mapped[int] = mapped_column(Integer, default=0)
    creator: Mapped[str] = mapped_column(String(190), default="", index=True)
    creator_share_cents: Mapped[int] = mapped_column(Integer, default=0)
    created_at: Mapped[int] = mapped_column(BigInteger, default=0)


class Certificate(Base):
    __tablename__ = "certificate"
    id: Mapped[str] = mapped_column(String(64), primary_key=True)
    username: Mapped[str] = mapped_column(String(190), index=True)
    course_id: Mapped[str] = mapped_column(String(64))
    learner_name: Mapped[str] = mapped_column(String(120))
    course_title: Mapped[str] = mapped_column(String(160))
    language: Mapped[str] = mapped_column(String(16))
    issued_at: Mapped[int] = mapped_column(BigInteger, default=0)
    minutes: Mapped[int] = mapped_column(Integer, default=0)
    pdf: Mapped[bytes] = mapped_column(LargeBinary(FILE))


class Upload(Base):
    __tablename__ = "upload"
    id: Mapped[str] = mapped_column(String(64), primary_key=True)
    username: Mapped[str] = mapped_column(String(190), default="")
    mime: Mapped[str] = mapped_column(String(64))
    data: Mapped[bytes] = mapped_column(LargeBinary(FILE))
    created_at: Mapped[int] = mapped_column(BigInteger, default=0)


class SigningKey(Base):
    __tablename__ = "signing_key"
    id: Mapped[str] = mapped_column(String(64), primary_key=True)
    private_key: Mapped[bytes] = mapped_column(LargeBinary(FILE))
    certificate: Mapped[bytes] = mapped_column(LargeBinary(FILE))
    created_at: Mapped[int] = mapped_column(BigInteger, default=0)


class Account(Base):
    """A sign-in: the password hash, whether it may sign in, its roles."""
    __tablename__ = "account"
    username: Mapped[str] = mapped_column(String(190), primary_key=True)
    password: Mapped[str] = mapped_column(String(200))
    enabled: Mapped[int] = mapped_column(SmallInteger, default=1)
    roles: Mapped[str] = mapped_column(String(64), default="")


class SignIn(Base):
    """A browser-style session from ``POST /login``, keyed by the digest of
    its cookie."""
    __tablename__ = "sign_in"
    id: Mapped[str] = mapped_column(String(64), primary_key=True)
    username: Mapped[str] = mapped_column(String(190))
    expires_at: Mapped[int] = mapped_column(BigInteger, default=0)
    # When the password was checked, in seconds (an ID token's auth_time),
    # and the session's id as the ID tokens it leads to name it (sid).
    auth_time: Mapped[int] = mapped_column(BigInteger, default=0)
    sid: Mapped[str] = mapped_column(String(64), default="")


class AuthCode(Base):
    """An authorization code waiting to be exchanged, keyed by its digest."""
    __tablename__ = "auth_code"
    id: Mapped[str] = mapped_column(String(64), primary_key=True)
    username: Mapped[str] = mapped_column(String(190))
    redirect_uri: Mapped[str] = mapped_column(String(255))
    scope: Mapped[str] = mapped_column(String(255), default="")
    challenge: Mapped[str] = mapped_column(String(128))
    expires_at: Mapped[int] = mapped_column(BigInteger, default=0)
    grant: Mapped[str] = mapped_column(String(64), default="")
    nonce: Mapped[str] = mapped_column(String(255), nullable=True)
    auth_time: Mapped[int] = mapped_column(BigInteger, default=0)
    sid: Mapped[str] = mapped_column(String(64), default="")


class RefreshToken(Base):
    """A refresh token, keyed by its digest, and the grant it belongs to.
    It is replaced every time it is used; a replaced one is kept, marked,
    so that presenting it again is recognised -- and revokes the grant."""
    __tablename__ = "refresh_token"
    id: Mapped[str] = mapped_column(String(64), primary_key=True)
    username: Mapped[str] = mapped_column(String(190))
    scope: Mapped[str] = mapped_column(String(255), default="")
    expires_at: Mapped[int] = mapped_column(BigInteger, default=0)
    grant: Mapped[str] = mapped_column(String(64), default="", index=True)
    replaced: Mapped[int] = mapped_column(Integer, default=0)
    nonce: Mapped[str] = mapped_column(String(255), nullable=True)
    auth_time: Mapped[int] = mapped_column(BigInteger, default=0)
    sid: Mapped[str] = mapped_column(String(64), default="")
