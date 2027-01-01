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
"""The tables, as SQLAlchemy models of the entities in the ``domain`` packages
of the Java server and of ``shared``.

Names and types are the Java schema's: times are epoch milliseconds in BIGINT,
flags are SMALLINT 0 or 1 and coordinates DOUBLE. Photos and signatures are
Base64 text of a few hundred kilobytes, more than MySQL's TEXT holds, so they
are LONGTEXT there and TEXT elsewhere.

Give this server a database of its own. The Java one also has what its app
needs to work offline: a version of each job, the clock's rules, the tables of
the sync, and references to files where this server has the photo itself.

``Account``, ``SignIn``, ``AuthCode`` and ``RefreshToken`` are this server's
own: the Java one keeps sign-ins in Spring Security's tables, which a
Python server has no reason to imitate.
"""
from sqlalchemy import BigInteger, Double, Integer, SmallInteger, String, Text
from sqlalchemy.dialects.mysql import LONGTEXT
from sqlalchemy.orm import DeclarativeBase, Mapped, mapped_column

LONG_TEXT = Text().with_variant(LONGTEXT(), "mysql", "mariadb")


class Base(DeclarativeBase):
    pass


class Profile(Base):
    __tablename__ = "profile"
    username: Mapped[str] = mapped_column(String(190), primary_key=True)
    display_name: Mapped[str] = mapped_column(String(120))
    phone: Mapped[str] = mapped_column(String(32), default="")
    language: Mapped[str] = mapped_column(String(8), default="en")
    created_at: Mapped[int] = mapped_column(BigInteger, default=0)


class Preference(Base):
    __tablename__ = "preference"
    username: Mapped[str] = mapped_column(String(190), primary_key=True)
    theme: Mapped[str] = mapped_column(String(8), default="system")
    notify_assignments: Mapped[int] = mapped_column(SmallInteger, default=1)
    notify_schedule_changes: Mapped[int] = mapped_column(SmallInteger, default=1)
    calendar_sync: Mapped[int] = mapped_column(SmallInteger, default=0)
    ai_assist: Mapped[int] = mapped_column(SmallInteger, default=1)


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


class Technician(Base):
    __tablename__ = "technician"
    id: Mapped[str] = mapped_column(String(40), primary_key=True)
    username: Mapped[str] = mapped_column(String(190), default="", index=True)
    name: Mapped[str] = mapped_column(String(120), default="")
    initials: Mapped[str] = mapped_column(String(4), default="")
    color: Mapped[int] = mapped_column(Integer, default=0)
    skills: Mapped[str] = mapped_column(String(255), default="")
    home_lat: Mapped[float] = mapped_column(Double, default=0.0)
    home_lng: Mapped[float] = mapped_column(Double, default=0.0)
    home_label: Mapped[str] = mapped_column(String(255), default="")
    lat: Mapped[float] = mapped_column(Double, default=0.0)
    lng: Mapped[float] = mapped_column(Double, default=0.0)
    seen_at: Mapped[int] = mapped_column(BigInteger, default=0)
    max_drive_minutes: Mapped[int] = mapped_column(Integer, default=0)
    regular_minutes_per_week: Mapped[int] = mapped_column(Integer, default=0)
    max_minutes_per_week: Mapped[int] = mapped_column(Integer, default=0)
    active: Mapped[int] = mapped_column(SmallInteger, default=1)
    certifications: Mapped[str] = mapped_column(String(500), default="")
    territories: Mapped[str] = mapped_column(String(120), default="")
    max_jobs_per_day: Mapped[int] = mapped_column(Integer, default=8)
    max_minutes_per_day: Mapped[int] = mapped_column(Integer, default=600)
    rate_id: Mapped[str] = mapped_column(String(40), default="")


class WorkWindow(Base):
    __tablename__ = "work_window"
    id: Mapped[str] = mapped_column(String(40), primary_key=True)
    tech_id: Mapped[str] = mapped_column(String(40), index=True)
    weekday: Mapped[int] = mapped_column(Integer, default=0)
    start_minute: Mapped[int] = mapped_column(Integer, default=0)
    end_minute: Mapped[int] = mapped_column(Integer, default=0)


class TimeOff(Base):
    __tablename__ = "time_off"
    id: Mapped[str] = mapped_column(String(40), primary_key=True)
    tech_id: Mapped[str] = mapped_column(String(40), index=True)
    start_at: Mapped[int] = mapped_column(BigInteger, default=0)
    end_at: Mapped[int] = mapped_column(BigInteger, default=0)
    reason: Mapped[str] = mapped_column(String(255), default="")
    status: Mapped[str] = mapped_column(String(16), default="", index=True)
    created_at: Mapped[int] = mapped_column(BigInteger, default=0)


class Site(Base):
    __tablename__ = "site"
    id: Mapped[str] = mapped_column(String(40), primary_key=True)
    name: Mapped[str] = mapped_column(String(160), default="")
    address: Mapped[str] = mapped_column(String(255), default="")
    lat: Mapped[float] = mapped_column(Double, default=0.0)
    lng: Mapped[float] = mapped_column(Double, default=0.0)
    customer: Mapped[str] = mapped_column(String(160), default="")
    contact_phone: Mapped[str] = mapped_column(String(32), default="")
    asset_type: Mapped[str] = mapped_column(String(64), default="")
    asset_model: Mapped[str] = mapped_column(String(120), default="")


class Job(Base):
    __tablename__ = "job"
    id: Mapped[str] = mapped_column(String(40), primary_key=True)
    title: Mapped[str] = mapped_column(String(160), default="")
    kind: Mapped[str] = mapped_column(String(16), default="")
    status: Mapped[str] = mapped_column(String(16), default="")
    priority: Mapped[int] = mapped_column(Integer, default=0)
    site_id: Mapped[str] = mapped_column(String(40), default="")
    description: Mapped[str] = mapped_column(String(1000), default="")
    duration_minutes: Mapped[int] = mapped_column(Integer, default=0)
    skills: Mapped[str] = mapped_column(String(255), default="")
    window_start: Mapped[int] = mapped_column(BigInteger, default=0)
    window_end: Mapped[int] = mapped_column(BigInteger, default=0, index=True)
    tech_id: Mapped[str] = mapped_column(String(40), default="", index=True)
    previous_tech_id: Mapped[str] = mapped_column(String(40), default="")
    planned_start: Mapped[int] = mapped_column(BigInteger, default=0)
    planned_end: Mapped[int] = mapped_column(BigInteger, default=0)
    travel_before: Mapped[int] = mapped_column(Integer, default=0)
    sequence: Mapped[int] = mapped_column(Integer, default=0)
    actual_start: Mapped[int] = mapped_column(BigInteger, default=0)
    actual_end: Mapped[int] = mapped_column(BigInteger, default=0)
    notes: Mapped[str] = mapped_column(String(2000), default="")
    created_at: Mapped[int] = mapped_column(BigInteger, default=0)
    updated_at: Mapped[int] = mapped_column(BigInteger, default=0)
    due_at: Mapped[int] = mapped_column(BigInteger, default=0)
    certifications: Mapped[str] = mapped_column(String(255), default="")
    excluded_techs: Mapped[str] = mapped_column(String(255), default="")
    after_job_id: Mapped[str] = mapped_column(String(40), default="")
    unassigned_reason: Mapped[str] = mapped_column(String(160), default="")


class JobCheck(Base):
    __tablename__ = "job_check"
    id: Mapped[str] = mapped_column(String(48), primary_key=True)
    job_id: Mapped[str] = mapped_column(String(40), index=True)
    ordinal: Mapped[int] = mapped_column(Integer, default=0)
    label: Mapped[str] = mapped_column(String(255), default="")
    result: Mapped[str] = mapped_column(String(8), default="")
    note: Mapped[str] = mapped_column(String(500), default="")


class ScheduleRun(Base):
    __tablename__ = "schedule_run"
    id: Mapped[str] = mapped_column(String(40), primary_key=True)
    ran_at: Mapped[int] = mapped_column(BigInteger, default=0, index=True)
    kind: Mapped[str] = mapped_column(String(16), default="")
    summary: Mapped[str] = mapped_column(String(500), default="")
    before_kpis: Mapped[str] = mapped_column(String(120), default="")
    after_kpis: Mapped[str] = mapped_column(String(120), default="")
    operators: Mapped[str] = mapped_column(String(500), default="")
    iterations: Mapped[int] = mapped_column(Integer, default=0)
    millis: Mapped[int] = mapped_column(BigInteger, default=0)
    actor: Mapped[str] = mapped_column(String(190), default="")


class ScheduleChange(Base):
    __tablename__ = "schedule_change"
    id: Mapped[str] = mapped_column(String(48), primary_key=True)
    run_id: Mapped[str] = mapped_column(String(40), index=True)
    job_id: Mapped[str] = mapped_column(String(40), default="")
    job_title: Mapped[str] = mapped_column(String(160), default="")
    from_tech: Mapped[str] = mapped_column(String(40), default="")
    to_tech: Mapped[str] = mapped_column(String(40), default="")
    from_start: Mapped[int] = mapped_column(BigInteger, default=0)
    to_start: Mapped[int] = mapped_column(BigInteger, default=0)
    reason: Mapped[str] = mapped_column(String(255), default="")


class ManualChunk(Base):
    __tablename__ = "manual_chunk"
    id: Mapped[str] = mapped_column(String(40), primary_key=True)
    asset_type: Mapped[str] = mapped_column(String(64), default="", index=True)
    title: Mapped[str] = mapped_column(String(160), default="")
    body: Mapped[str] = mapped_column(String(2000), default="")
    terms: Mapped[str] = mapped_column(String(2000), default="")


class JobPhoto(Base):
    __tablename__ = "job_photo"
    id: Mapped[str] = mapped_column(String(40), primary_key=True)
    job_id: Mapped[str] = mapped_column(String(40), index=True)
    taken_at: Mapped[int] = mapped_column(BigInteger, default=0)
    note: Mapped[str] = mapped_column(String(500), default="")
    mime: Mapped[str] = mapped_column(String(32), default="")
    data: Mapped[str] = mapped_column(LONG_TEXT, default="")
    diagnosis: Mapped[str] = mapped_column(LONG_TEXT, default="")


class Signature(Base):
    __tablename__ = "signature"
    job_id: Mapped[str] = mapped_column(String(40), primary_key=True)
    signer_name: Mapped[str] = mapped_column(String(120), default="")
    png: Mapped[str] = mapped_column(LONG_TEXT, default="")
    signed_at: Mapped[int] = mapped_column(BigInteger, default=0)
    lat: Mapped[float] = mapped_column(Double, default=0.0)
    lng: Mapped[float] = mapped_column(Double, default=0.0)
    report_hash: Mapped[str] = mapped_column(String(64), default="")


class PlannerPolicy(Base):
    __tablename__ = "planner_policy"
    id: Mapped[str] = mapped_column(String(40), primary_key=True)
    break_minutes: Mapped[int] = mapped_column(Integer, default=30)
    break_after_minutes: Mapped[int] = mapped_column(Integer, default=180)
    break_before_minutes: Mapped[int] = mapped_column(Integer, default=300)
    strict_territories: Mapped[int] = mapped_column(SmallInteger, default=0)
    travel_weight: Mapped[int] = mapped_column(Integer, default=10)
    overtime_weight: Mapped[int] = mapped_column(Integer, default=15)
    lateness_weight: Mapped[int] = mapped_column(Integer, default=30)
    continuity_weight: Mapped[int] = mapped_column(Integer, default=300)
    balance_weight: Mapped[int] = mapped_column(Integer, default=40)
    territory_weight: Mapped[int] = mapped_column(Integer, default=400)
    urgent_sla_hours: Mapped[int] = mapped_column(Integer, default=4)
    routine_sla_hours: Mapped[int] = mapped_column(Integer, default=72)
    updated_at: Mapped[int] = mapped_column(BigInteger, default=0)
    rush_am_from: Mapped[int] = mapped_column(Integer, default=420)
    rush_am_to: Mapped[int] = mapped_column(Integer, default=570)
    rush_pm_from: Mapped[int] = mapped_column(Integer, default=960)
    rush_pm_to: Mapped[int] = mapped_column(Integer, default=1110)
    rush_extra_pct: Mapped[int] = mapped_column(Integer, default=25)
    time_rounding_minutes: Mapped[int] = mapped_column(Integer, default=15)
    auto_clock_out_hours: Mapped[int] = mapped_column(Integer, default=12)


class LabourRate(Base):
    __tablename__ = "labour_rate"
    id: Mapped[str] = mapped_column(String(40), primary_key=True)
    name: Mapped[str] = mapped_column(String(80), default="")
    hourly_cents: Mapped[int] = mapped_column(Integer, default=0)
    overtime_pct: Mapped[int] = mapped_column(Integer, default=0)
    weekend_pct: Mapped[int] = mapped_column(Integer, default=0)
    callout_cents: Mapped[int] = mapped_column(Integer, default=0)


class TimeEntry(Base):
    __tablename__ = "time_entry"
    id: Mapped[str] = mapped_column(String(40), primary_key=True)
    tech_id: Mapped[str] = mapped_column(String(40), index=True)
    kind: Mapped[str] = mapped_column(String(16), default="")
    start_at: Mapped[int] = mapped_column(BigInteger, default=0)
    end_at: Mapped[int] = mapped_column(BigInteger, default=0)
    job_id: Mapped[str] = mapped_column(String(40), default="")


class PlannedBreak(Base):
    __tablename__ = "planned_break"
    id: Mapped[str] = mapped_column(String(40), primary_key=True)
    tech_id: Mapped[str] = mapped_column(String(40), index=True)
    start_at: Mapped[int] = mapped_column(BigInteger, default=0)
    end_at: Mapped[int] = mapped_column(BigInteger, default=0)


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
