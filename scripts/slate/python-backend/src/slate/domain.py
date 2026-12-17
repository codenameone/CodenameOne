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
"""The tables: ``domain`` and ``db/migration`` of the Java server (V2 to V5), as
SQLAlchemy models.

The columns are the Java schema's, so either server opens the other's
database: times are epoch milliseconds in BIGINT and flags are SMALLINT 0 or
1. Every column is NOT NULL there, so every one has a default here.

The migrations' secondary indexes are not declared: Codename One's
SQLAlchemy creates none (``index=True`` and ``Index`` are not emitted by
``create_all``), so declaring them would make the two runtimes' schemas
differ.

``Account``, ``SignIn``, ``AuthCode`` and ``RefreshToken`` are this server's
own: the Java one keeps sign-ins in Spring Security's tables, which a
Python server has no reason to imitate.
"""
from sqlalchemy import BigInteger, Integer, SmallInteger, String
from sqlalchemy.orm import DeclarativeBase, Mapped, mapped_column


class Base(DeclarativeBase):
    pass


class Profile(Base):
    __tablename__ = "profile"
    username: Mapped[str] = mapped_column(String(190), primary_key=True)
    display_name: Mapped[str] = mapped_column(String(120), default="")
    phone: Mapped[str] = mapped_column(String(32), default="")
    phone_verified: Mapped[int] = mapped_column(SmallInteger, default=0)
    created_at: Mapped[int] = mapped_column(BigInteger, default=0)
    language: Mapped[str] = mapped_column(String(8), default="")
    flagged: Mapped[int] = mapped_column(SmallInteger, default=0)
    flag_reason: Mapped[str] = mapped_column(String(255), default="")

class Preference(Base):
    __tablename__ = "preference"
    username: Mapped[str] = mapped_column(String(190), primary_key=True)
    theme: Mapped[str] = mapped_column(String(8), default="")
    units: Mapped[str] = mapped_column(String(4), default="")
    notify_bookings: Mapped[int] = mapped_column(SmallInteger, default=0)
    notify_receipts: Mapped[int] = mapped_column(SmallInteger, default=0)
    notify_promotions: Mapped[int] = mapped_column(SmallInteger, default=0)
    quiet_from: Mapped[int] = mapped_column(Integer, default=0)
    quiet_to: Mapped[int] = mapped_column(Integer, default=0)

class ClosedAccount(Base):
    __tablename__ = "closed_account"
    username_hash: Mapped[str] = mapped_column(String(64), primary_key=True)
    closed_at: Mapped[int] = mapped_column(BigInteger, default=0)

class PhoneCode(Base):
    __tablename__ = "phone_code"
    username: Mapped[str] = mapped_column(String(190), primary_key=True)
    code_hash: Mapped[str] = mapped_column(String(64), default="")
    expires_at: Mapped[int] = mapped_column(BigInteger, default=0)
    attempts: Mapped[int] = mapped_column(Integer, default=0)
    sent_at: Mapped[int] = mapped_column(BigInteger, default=0)
    previous_hash: Mapped[str] = mapped_column(String(64), default="")
    previous_expires_at: Mapped[int] = mapped_column(BigInteger, default=0)
    previous_attempts: Mapped[int] = mapped_column(Integer, default=0)

class LiveTicket(Base):
    __tablename__ = "live_ticket"
    ticket_hash: Mapped[str] = mapped_column(String(64), primary_key=True)
    username: Mapped[str] = mapped_column(String(190), default="")
    expires_at: Mapped[int] = mapped_column(BigInteger, default=0)

class ModerationEvent(Base):
    __tablename__ = "moderation_event"
    id: Mapped[str] = mapped_column(String(32), primary_key=True)
    username: Mapped[str] = mapped_column(String(190), default="")
    created_at: Mapped[int] = mapped_column(BigInteger, default=0)
    actor: Mapped[str] = mapped_column(String(190), default="")
    action: Mapped[str] = mapped_column(String(16), default="")
    reason: Mapped[str] = mapped_column(String(255), default="")

class Business(Base):
    __tablename__ = "business"
    id: Mapped[str] = mapped_column(String(32), primary_key=True)
    name: Mapped[str] = mapped_column(String(120), default="")
    vertical: Mapped[str] = mapped_column(String(16), default="")
    about: Mapped[str] = mapped_column(String(1000), default="")
    time_zone: Mapped[str] = mapped_column(String(64), default="")
    currency: Mapped[str] = mapped_column(String(3), default="")
    step_minutes: Mapped[int] = mapped_column(Integer, default=0)
    min_notice_minutes: Mapped[int] = mapped_column(Integer, default=0)
    horizon_days: Mapped[int] = mapped_column(Integer, default=0)
    hold_minutes: Mapped[int] = mapped_column(Integer, default=0)
    cancel_hours: Mapped[int] = mapped_column(Integer, default=0)
    reschedule_hours: Mapped[int] = mapped_column(Integer, default=0)
    deposit_percent: Mapped[int] = mapped_column(Integer, default=0)
    no_show_fee_percent: Mapped[int] = mapped_column(Integer, default=0)
    client_gap_minutes: Mapped[int] = mapped_column(Integer, default=0)
    client_per_day: Mapped[int] = mapped_column(Integer, default=0)
    min_usable_gap_minutes: Mapped[int] = mapped_column(Integer, default=0)
    packing: Mapped[str] = mapped_column(String(16), default="")
    reminder_hours: Mapped[int] = mapped_column(Integer, default=0)
    updated_at: Mapped[int] = mapped_column(BigInteger, default=0)

class Location(Base):
    __tablename__ = "location"
    id: Mapped[str] = mapped_column(String(32), primary_key=True)
    name: Mapped[str] = mapped_column(String(120), default="")
    address: Mapped[str] = mapped_column(String(255), default="")
    time_zone: Mapped[str] = mapped_column(String(64), default="")
    active: Mapped[int] = mapped_column(SmallInteger, default=0)

class TravelTime(Base):
    __tablename__ = "travel_time"
    id: Mapped[str] = mapped_column(String(80), primary_key=True)
    from_location: Mapped[str] = mapped_column(String(32), default="")
    to_location: Mapped[str] = mapped_column(String(32), default="")
    minutes: Mapped[int] = mapped_column(Integer, default=0)

class Provider(Base):
    __tablename__ = "provider"
    username: Mapped[str] = mapped_column(String(190), primary_key=True)
    display_name: Mapped[str] = mapped_column(String(120), default="")
    title: Mapped[str] = mapped_column(String(80), default="")
    bio: Mapped[str] = mapped_column(String(1000), default="")
    color: Mapped[str] = mapped_column(String(8), default="")
    default_location: Mapped[str] = mapped_column(String(32), default="")
    max_per_day: Mapped[int] = mapped_column(Integer, default=0)
    max_continuous_minutes: Mapped[int] = mapped_column(Integer, default=0)
    break_minutes: Mapped[int] = mapped_column(Integer, default=0)
    feed_token: Mapped[str] = mapped_column(String(32), default="")
    active: Mapped[int] = mapped_column(SmallInteger, default=0)
    created_at: Mapped[int] = mapped_column(BigInteger, default=0)

class Service(Base):
    __tablename__ = "service"
    id: Mapped[str] = mapped_column(String(32), primary_key=True)
    name: Mapped[str] = mapped_column(String(80), default="")
    description: Mapped[str] = mapped_column(String(1000), default="")
    category: Mapped[str] = mapped_column(String(40), default="")
    minutes: Mapped[int] = mapped_column(Integer, default=0)
    price_cents: Mapped[int] = mapped_column(BigInteger, default=0)
    buffer_before: Mapped[int] = mapped_column(Integer, default=0)
    buffer_after: Mapped[int] = mapped_column(Integer, default=0)
    capacity: Mapped[int] = mapped_column(Integer, default=0)
    providers_needed: Mapped[int] = mapped_column(Integer, default=0)
    resource_kind: Mapped[str] = mapped_column(String(40), default="")
    online: Mapped[int] = mapped_column(SmallInteger, default=0)
    min_notice_minutes: Mapped[int] = mapped_column(Integer, default=0)
    deposit_percent: Mapped[int] = mapped_column(Integer, default=0)
    color: Mapped[str] = mapped_column(String(8), default="")
    intake_prompt: Mapped[str] = mapped_column(String(255), default="")
    active: Mapped[int] = mapped_column(SmallInteger, default=0)
    sort_order: Mapped[int] = mapped_column(Integer, default=0)

class ProviderService(Base):
    __tablename__ = "provider_service"
    id: Mapped[str] = mapped_column(String(240), primary_key=True)
    username: Mapped[str] = mapped_column(String(190), default="")
    service_id: Mapped[str] = mapped_column(String(32), default="")

class Resource(Base):
    __tablename__ = "resource"
    id: Mapped[str] = mapped_column(String(32), primary_key=True)
    location_id: Mapped[str] = mapped_column(String(32), default="")
    kind: Mapped[str] = mapped_column(String(40), default="")
    name: Mapped[str] = mapped_column(String(80), default="")
    active: Mapped[int] = mapped_column(SmallInteger, default=0)

class WorkingHours(Base):
    __tablename__ = "working_hours"
    id: Mapped[str] = mapped_column(String(32), primary_key=True)
    username: Mapped[str] = mapped_column(String(190), default="")
    location_id: Mapped[str] = mapped_column(String(32), default="")
    weekday: Mapped[int] = mapped_column(Integer, default=0)
    start_minute: Mapped[int] = mapped_column(Integer, default=0)
    end_minute: Mapped[int] = mapped_column(Integer, default=0)

class TimeOff(Base):
    __tablename__ = "time_off"
    id: Mapped[str] = mapped_column(String(32), primary_key=True)
    username: Mapped[str] = mapped_column(String(190), default="")
    starts_at: Mapped[int] = mapped_column(BigInteger, default=0)
    ends_at: Mapped[int] = mapped_column(BigInteger, default=0)
    reason: Mapped[str] = mapped_column(String(255), default="")
    created_at: Mapped[int] = mapped_column(BigInteger, default=0)

class CalendarLink(Base):
    __tablename__ = "calendar_link"
    id: Mapped[str] = mapped_column(String(32), primary_key=True)
    username: Mapped[str] = mapped_column(String(190), default="")
    kind: Mapped[str] = mapped_column(String(16), default="")
    label: Mapped[str] = mapped_column(String(120), default="")
    calendars: Mapped[str] = mapped_column(String(1000), default="")
    write_calendar: Mapped[str] = mapped_column(String(255), default="")
    credential: Mapped[str] = mapped_column(String(2000), default="")
    last_synced_at: Mapped[int] = mapped_column(BigInteger, default=0)
    last_error: Mapped[str] = mapped_column(String(255), default="")
    created_at: Mapped[int] = mapped_column(BigInteger, default=0)

class BusyBlock(Base):
    __tablename__ = "busy_block"
    id: Mapped[str] = mapped_column(String(32), primary_key=True)
    username: Mapped[str] = mapped_column(String(190), default="")
    link_id: Mapped[str] = mapped_column(String(32), default="")
    starts_at: Mapped[int] = mapped_column(BigInteger, default=0)
    ends_at: Mapped[int] = mapped_column(BigInteger, default=0)
    updated_at: Mapped[int] = mapped_column(BigInteger, default=0)

class Appointment(Base):
    __tablename__ = "appointment"
    id: Mapped[str] = mapped_column(String(32), primary_key=True)
    service_id: Mapped[str] = mapped_column(String(32), default="")
    location_id: Mapped[str] = mapped_column(String(32), default="")
    client: Mapped[str] = mapped_column(String(190), default="")
    client_name: Mapped[str] = mapped_column(String(120), default="")
    starts_at: Mapped[int] = mapped_column(BigInteger, default=0)
    ends_at: Mapped[int] = mapped_column(BigInteger, default=0)
    block_start: Mapped[int] = mapped_column(BigInteger, default=0)
    block_end: Mapped[int] = mapped_column(BigInteger, default=0)
    state: Mapped[str] = mapped_column(String(16), default="")
    hold_expires_at: Mapped[int] = mapped_column(BigInteger, default=0)
    price_cents: Mapped[int] = mapped_column(BigInteger, default=0)
    deposit_cents: Mapped[int] = mapped_column(BigInteger, default=0)
    currency: Mapped[str] = mapped_column(String(3), default="")
    method_id: Mapped[str] = mapped_column(String(32), default="")
    payment_ref: Mapped[str] = mapped_column(String(64), default="")
    payment_state: Mapped[str] = mapped_column(String(16), default="")
    note: Mapped[str] = mapped_column(String(1000), default="")
    group_key: Mapped[str] = mapped_column(String(120), default="")
    online: Mapped[int] = mapped_column(SmallInteger, default=0)
    meeting_url: Mapped[str] = mapped_column(String(255), default="")
    share_token: Mapped[str] = mapped_column(String(32), default="")
    reminded_at: Mapped[int] = mapped_column(BigInteger, default=0)
    rescheduled_from: Mapped[str] = mapped_column(String(32), default="")
    cancel_reason: Mapped[str] = mapped_column(String(255), default="")
    created_at: Mapped[int] = mapped_column(BigInteger, default=0)
    updated_at: Mapped[int] = mapped_column(BigInteger, default=0)

class AppointmentParty(Base):
    __tablename__ = "appointment_party"
    id: Mapped[str] = mapped_column(String(32), primary_key=True)
    appointment_id: Mapped[str] = mapped_column(String(32), default="")
    kind: Mapped[str] = mapped_column(String(12), default="")
    ref: Mapped[str] = mapped_column(String(190), default="")
    name: Mapped[str] = mapped_column(String(120), default="")

class SlotClaim(Base):
    __tablename__ = "slot_claim"
    id: Mapped[str] = mapped_column(String(240), primary_key=True)
    appointment_id: Mapped[str] = mapped_column(String(32), default="")
    ref: Mapped[str] = mapped_column(String(190), default="")
    cell: Mapped[int] = mapped_column(BigInteger, default=0)

class GroupSlot(Base):
    __tablename__ = "group_slot"
    id: Mapped[str] = mapped_column(String(120), primary_key=True)
    appointment_id: Mapped[str] = mapped_column(String(32), default="")
    seats: Mapped[int] = mapped_column(Integer, default=0)
    capacity: Mapped[int] = mapped_column(Integer, default=0)

class Waitlist(Base):
    __tablename__ = "waitlist"
    id: Mapped[str] = mapped_column(String(32), primary_key=True)
    service_id: Mapped[str] = mapped_column(String(32), default="")
    provider: Mapped[str] = mapped_column(String(190), default="")
    client: Mapped[str] = mapped_column(String(190), default="")
    from_day: Mapped[int] = mapped_column(BigInteger, default=0)
    to_day: Mapped[int] = mapped_column(BigInteger, default=0)
    from_minute: Mapped[int] = mapped_column(Integer, default=0)
    to_minute: Mapped[int] = mapped_column(Integer, default=0)
    state: Mapped[str] = mapped_column(String(12), default="")
    offered: Mapped[str] = mapped_column(String(32), default="")
    created_at: Mapped[int] = mapped_column(BigInteger, default=0)
    updated_at: Mapped[int] = mapped_column(BigInteger, default=0)

class PaymentCustomer(Base):
    __tablename__ = "payment_customer"
    username: Mapped[str] = mapped_column(String(190), primary_key=True)
    reference: Mapped[str] = mapped_column(String(64), default="")

class PaymentMethod(Base):
    __tablename__ = "payment_method"
    id: Mapped[str] = mapped_column(String(32), primary_key=True)
    username: Mapped[str] = mapped_column(String(190), default="")
    brand: Mapped[str] = mapped_column(String(24), default="")
    last4: Mapped[str] = mapped_column(String(4), default="")
    exp_month: Mapped[int] = mapped_column(Integer, default=0)
    exp_year: Mapped[int] = mapped_column(Integer, default=0)
    token: Mapped[str] = mapped_column(String(64), default="")
    preferred: Mapped[int] = mapped_column(SmallInteger, default=0)
    created_at: Mapped[int] = mapped_column(BigInteger, default=0)

class PaymentSetup(Base):
    __tablename__ = "payment_setup"
    id: Mapped[str] = mapped_column(String(32), primary_key=True)
    username: Mapped[str] = mapped_column(String(190), default="")
    reference: Mapped[str] = mapped_column(String(255), default="")
    created_at: Mapped[int] = mapped_column(BigInteger, default=0)
    completed: Mapped[int] = mapped_column(SmallInteger, default=0)

class PushDevice(Base):
    __tablename__ = "push_device"
    id: Mapped[str] = mapped_column(String(64), primary_key=True)
    username: Mapped[str] = mapped_column(String(190), default="")
    provider: Mapped[str] = mapped_column(String(16), default="")
    token: Mapped[str] = mapped_column(String(1024), default="")
    platform: Mapped[str] = mapped_column(String(32), default="")
    updated_at: Mapped[int] = mapped_column(BigInteger, default=0)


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
