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
"""The tables: ``domain`` and ``db/migration`` of the Java server (V1 to V4), as
SQLAlchemy models.

The columns are the Java schema's, so either server opens the other's
database: times are epoch milliseconds in BIGINT and flags are SMALLINT 0 or
1. Every column is NOT NULL there, so every one has a default here. The
secondary indexes are the migrations' own.

``Account``, ``SignIn``, ``AuthCode`` and ``RefreshToken`` are this server's
own: the Java one keeps sign-ins in Spring Security's tables, which a
Python server has no reason to imitate.
"""
from sqlalchemy import BigInteger, Index, Integer, LargeBinary, SmallInteger, String, Text
from sqlalchemy.dialects.mysql import LONGTEXT
from sqlalchemy.orm import DeclarativeBase, Mapped, mapped_column

# What an envelope's ciphertext or an attachment may hold: past MySQL's
# MEDIUMBLOB, so it is a LONGBLOB there, as in the Java migration.
BLOB = 1 << 25
# A call's offer and candidates are SDP: LONGTEXT on MySQL, as in the migration.
LONG_TEXT = Text().with_variant(LONGTEXT(), "mysql", "mariadb")


class Base(DeclarativeBase):
    pass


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
    __table_args__ = (Index("moderation_event_user", "username", "created_at"),)


class PushDevice(Base):
    __tablename__ = "push_device"
    id: Mapped[str] = mapped_column(String(64), primary_key=True)
    username: Mapped[str] = mapped_column(String(190), default="")
    provider: Mapped[str] = mapped_column(String(16), default="")
    token: Mapped[str] = mapped_column(String(1024), default="")
    platform: Mapped[str] = mapped_column(String(32), default="")
    updated_at: Mapped[int] = mapped_column(BigInteger, default=0)
    __table_args__ = (Index("push_device_username", "username"),)


class Profile(Base):
    __tablename__ = "profile"
    username: Mapped[str] = mapped_column(String(190), primary_key=True)
    display_name: Mapped[str] = mapped_column(String(120), default="")
    phone: Mapped[str] = mapped_column(String(32), default="")
    phone_verified: Mapped[int] = mapped_column(SmallInteger, default=0)
    about: Mapped[str] = mapped_column(String(255), default="")
    has_photo: Mapped[int] = mapped_column(SmallInteger, default=0)
    created_at: Mapped[int] = mapped_column(BigInteger, default=0)
    last_seen_at: Mapped[int] = mapped_column(BigInteger, default=0)
    language: Mapped[str] = mapped_column(String(8), default="")
    flagged: Mapped[int] = mapped_column(SmallInteger, default=0)
    flag_reason: Mapped[str] = mapped_column(String(255), default="")


class Preference(Base):
    __tablename__ = "preference"
    username: Mapped[str] = mapped_column(String(190), primary_key=True)
    theme: Mapped[str] = mapped_column(String(8), default="")
    notify_messages: Mapped[int] = mapped_column(SmallInteger, default=0)
    notify_groups: Mapped[int] = mapped_column(SmallInteger, default=0)
    notify_calls: Mapped[int] = mapped_column(SmallInteger, default=0)
    read_receipts: Mapped[int] = mapped_column(SmallInteger, default=0)
    typing_indicators: Mapped[int] = mapped_column(SmallInteger, default=0)
    last_seen: Mapped[str] = mapped_column(String(16), default="")
    profile_photo: Mapped[str] = mapped_column(String(16), default="")
    disappearing_seconds: Mapped[int] = mapped_column(Integer, default=0)
    screen_security: Mapped[int] = mapped_column(SmallInteger, default=0)
    app_lock: Mapped[int] = mapped_column(SmallInteger, default=0)


class Device(Base):
    __tablename__ = "device"
    id: Mapped[str] = mapped_column(String(32), primary_key=True)
    username: Mapped[str] = mapped_column(String(190), default="")
    name: Mapped[str] = mapped_column(String(120), default="")
    platform: Mapped[str] = mapped_column(String(16), default="")
    identity_key: Mapped[str] = mapped_column(String(200), default="")
    signed_pre_key_id: Mapped[int] = mapped_column(Integer, default=0)
    signed_pre_key: Mapped[str] = mapped_column(String(200), default="")
    signed_pre_key_signature: Mapped[str] = mapped_column(String(200), default="")
    created_at: Mapped[int] = mapped_column(BigInteger, default=0)
    last_seen_at: Mapped[int] = mapped_column(BigInteger, default=0)
    __table_args__ = (Index("device_username", "username"),)


class OneTimePreKey(Base):
    __tablename__ = "one_time_pre_key"
    id: Mapped[str] = mapped_column(String(64), primary_key=True)
    device_id: Mapped[str] = mapped_column(String(32), default="")
    key_id: Mapped[int] = mapped_column(Integer, default=0)
    public_key: Mapped[str] = mapped_column(String(200), default="")
    __table_args__ = (Index("one_time_pre_key_device_id", "device_id"),)


class Conversation(Base):
    __tablename__ = "conversation"
    id: Mapped[str] = mapped_column(String(32), primary_key=True)
    kind: Mapped[str] = mapped_column(String(16), default="")
    title: Mapped[str] = mapped_column(String(120), default="")
    about: Mapped[str] = mapped_column(String(255), default="")
    disappearing_seconds: Mapped[int] = mapped_column(Integer, default=0)
    admins_only: Mapped[int] = mapped_column(SmallInteger, default=0)
    has_photo: Mapped[int] = mapped_column(SmallInteger, default=0)
    created_by: Mapped[str] = mapped_column(String(190), default="")
    created_at: Mapped[int] = mapped_column(BigInteger, default=0)
    last_activity_at: Mapped[int] = mapped_column(BigInteger, default=0)
    direct_key: Mapped[str] = mapped_column(String(400), default="")
    __table_args__ = (Index("conversation_direct_key", "direct_key", unique=True),)


class Membership(Base):
    __tablename__ = "membership"
    id: Mapped[str] = mapped_column(String(64), primary_key=True)
    conversation_id: Mapped[str] = mapped_column(String(32), default="")
    username: Mapped[str] = mapped_column(String(190), default="")
    role: Mapped[str] = mapped_column(String(8), default="")
    muted: Mapped[int] = mapped_column(SmallInteger, default=0)
    archived: Mapped[int] = mapped_column(SmallInteger, default=0)
    pinned: Mapped[int] = mapped_column(SmallInteger, default=0)
    joined_at: Mapped[int] = mapped_column(BigInteger, default=0)
    __table_args__ = (Index("membership_conversation_id", "conversation_id"),
                      Index("membership_username", "username"),)


class InviteLink(Base):
    __tablename__ = "invite_link"
    code: Mapped[str] = mapped_column(String(32), primary_key=True)
    conversation_id: Mapped[str] = mapped_column(String(32), default="")
    created_by: Mapped[str] = mapped_column(String(190), default="")
    created_at: Mapped[int] = mapped_column(BigInteger, default=0)
    expires_at: Mapped[int] = mapped_column(BigInteger, default=0)
    __table_args__ = (Index("invite_link_conversation_id", "conversation_id"),)


class MessageLog(Base):
    __tablename__ = "message_log"
    id: Mapped[str] = mapped_column(String(64), primary_key=True)
    message_id: Mapped[str] = mapped_column(String(32), default="")
    conversation_id: Mapped[str] = mapped_column(String(32), default="")
    sender: Mapped[str] = mapped_column(String(190), default="")
    kind: Mapped[str] = mapped_column(String(16), default="")
    sent_at: Mapped[int] = mapped_column(BigInteger, default=0)
    __table_args__ = (Index("message_log_sent_at", "sent_at"),
                      Index("message_log_sender", "sender"),)


class ContactBlock(Base):
    __tablename__ = "contact_block"
    id: Mapped[str] = mapped_column(String(64), primary_key=True)
    blocker: Mapped[str] = mapped_column(String(190), default="")
    blocked: Mapped[str] = mapped_column(String(190), default="")
    created_at: Mapped[int] = mapped_column(BigInteger, default=0)
    __table_args__ = (Index("contact_block_blocker", "blocker"),
                      Index("contact_block_blocked", "blocked"),)


class Report(Base):
    __tablename__ = "report"
    id: Mapped[str] = mapped_column(String(32), primary_key=True)
    reporter: Mapped[str] = mapped_column(String(190), default="")
    subject: Mapped[str] = mapped_column(String(190), default="")
    conversation_id: Mapped[str] = mapped_column(String(32), default="")
    reason: Mapped[str] = mapped_column(String(255), default="")
    evidence: Mapped[str] = mapped_column(String(4000), default="")
    created_at: Mapped[int] = mapped_column(BigInteger, default=0)
    status: Mapped[str] = mapped_column(String(16), default="")
    resolved_by: Mapped[str] = mapped_column(String(190), default="")
    outcome: Mapped[str] = mapped_column(String(255), default="")
    __table_args__ = (Index("report_status", "status"),
                      Index("report_subject", "subject"),)


class CallRecord(Base):
    __tablename__ = "call_record"
    id: Mapped[str] = mapped_column(String(32), primary_key=True)
    conversation_id: Mapped[str] = mapped_column(String(32), default="")
    caller: Mapped[str] = mapped_column(String(190), default="")
    caller_device: Mapped[str] = mapped_column(String(32), default="")
    callee: Mapped[str] = mapped_column(String(190), default="")
    callee_device: Mapped[str] = mapped_column(String(32), default="")
    video: Mapped[int] = mapped_column(SmallInteger, default=0)
    state: Mapped[str] = mapped_column(String(16), default="")
    started_at: Mapped[int] = mapped_column(BigInteger, default=0)
    answered_at: Mapped[int] = mapped_column(BigInteger, default=0)
    ended_at: Mapped[int] = mapped_column(BigInteger, default=0)
    __table_args__ = (Index("call_record_caller", "caller"),
                      Index("call_record_callee", "callee"),)


class CallLine(Base):
    __tablename__ = "call_line"
    id: Mapped[str] = mapped_column(String(190), primary_key=True)
    call_id: Mapped[str] = mapped_column(String(32), default="")
    __table_args__ = (Index("call_line_call_id", "call_id"),)


class BridgeLink(Base):
    __tablename__ = "bridge_link"
    id: Mapped[str] = mapped_column(String(32), primary_key=True)
    conversation_id: Mapped[str] = mapped_column(String(32), default="")
    network: Mapped[str] = mapped_column(String(16), default="")
    external_chat: Mapped[str] = mapped_column(String(190), default="")
    label: Mapped[str] = mapped_column(String(120), default="")
    created_by: Mapped[str] = mapped_column(String(190), default="")
    created_at: Mapped[int] = mapped_column(BigInteger, default=0)
    __table_args__ = (Index("bridge_link_conversation_id", "conversation_id", unique=True),
                      Index("bridge_link_external_chat", "network", "external_chat", unique=True),)


class BridgeEvent(Base):
    __tablename__ = "bridge_event"
    id: Mapped[str] = mapped_column(String(240), primary_key=True)
    received_at: Mapped[int] = mapped_column(BigInteger, default=0)
    __table_args__ = (Index("bridge_event_received_at", "received_at"),)


class Envelope(Base):
    __tablename__ = "envelope"
    id: Mapped[str] = mapped_column(String(32), primary_key=True)
    message_id: Mapped[str] = mapped_column(String(32), default="")
    conversation_id: Mapped[str] = mapped_column(String(32), default="")
    sender: Mapped[str] = mapped_column(String(190), default="")
    sender_device: Mapped[str] = mapped_column(String(32), default="")
    recipient: Mapped[str] = mapped_column(String(190), default="")
    recipient_device: Mapped[str] = mapped_column(String(32), default="")
    kind: Mapped[str] = mapped_column(String(16), default="")
    header: Mapped[str] = mapped_column(String(2048), default="")
    payload: Mapped[bytes] = mapped_column(LargeBinary(BLOB))
    sent_at: Mapped[int] = mapped_column(BigInteger, default=0)
    expires_at: Mapped[int] = mapped_column(BigInteger, default=0)
    __table_args__ = (Index("envelope_recipient_device_sent_at", "recipient_device", "sent_at"),
                      Index("envelope_expires_at", "expires_at"),
                      Index("envelope_recipient", "recipient"),)


class MediaBlob(Base):
    __tablename__ = "media_blob"
    id: Mapped[str] = mapped_column(String(32), primary_key=True)
    owner: Mapped[str] = mapped_column(String(190), default="")
    size: Mapped[int] = mapped_column(Integer, default=0)
    created_at: Mapped[int] = mapped_column(BigInteger, default=0)
    data: Mapped[bytes] = mapped_column(LargeBinary(BLOB))
    __table_args__ = (Index("media_blob_created_at", "created_at"),)


class ProfilePhoto(Base):
    __tablename__ = "profile_photo"
    username: Mapped[str] = mapped_column(String(190), primary_key=True)
    content_type: Mapped[str] = mapped_column(String(32), default="")
    updated_at: Mapped[int] = mapped_column(BigInteger, default=0)
    data: Mapped[bytes] = mapped_column(LargeBinary(BLOB))


class ConversationPhoto(Base):
    __tablename__ = "conversation_photo"
    conversation_id: Mapped[str] = mapped_column(String(32), primary_key=True)
    content_type: Mapped[str] = mapped_column(String(32), default="")
    updated_at: Mapped[int] = mapped_column(BigInteger, default=0)
    data: Mapped[bytes] = mapped_column(LargeBinary(BLOB))


class CallSetup(Base):
    __tablename__ = "call_setup"
    id: Mapped[str] = mapped_column(String(32), primary_key=True)
    offer: Mapped[str] = mapped_column(LONG_TEXT, default="")
    candidates: Mapped[str] = mapped_column(LONG_TEXT, default="")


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
