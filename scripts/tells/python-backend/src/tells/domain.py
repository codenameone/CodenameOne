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
"""The tables: ``domain`` and ``db/migration/V1__game.sql`` of the Java
server, as SQLAlchemy models.

The columns are the Java schema's, so either server opens the other's
database: times are epoch milliseconds in BIGINT and flags are SMALLINT 0
or 1. The repositories' queries live with the services that ran them.

``Account`` and ``SignIn``, ``AuthCode`` and ``RefreshToken`` are this
server's own: the Java one keeps sign-ins in Spring Security's tables
(``users``, ``authorities``, ``oauth2_authorization``), which a Python server
has no reason to imitate.
"""
from sqlalchemy import BigInteger, Integer, SmallInteger, String
from sqlalchemy.orm import DeclarativeBase, Mapped, mapped_column


class Base(DeclarativeBase):
    pass


class Profile(Base):
    __tablename__ = "profile"
    username: Mapped[str] = mapped_column(String(190), primary_key=True)
    display_name: Mapped[str] = mapped_column(String(40))
    coins: Mapped[int] = mapped_column(Integer, default=0)
    rebuys: Mapped[int] = mapped_column(Integer, default=0)
    best_solo: Mapped[int] = mapped_column(BigInteger, default=0, index=True)
    best_trainer: Mapped[int] = mapped_column(BigInteger, default=0)
    best_daily: Mapped[int] = mapped_column(BigInteger, default=0)
    best_royale: Mapped[int] = mapped_column(BigInteger, default=0)
    runs: Mapped[int] = mapped_column(Integer, default=0)
    card_back: Mapped[str] = mapped_column(String(40), default="")
    owned: Mapped[str] = mapped_column(String(1000), default="")
    flagged: Mapped[int] = mapped_column(SmallInteger, default=0)
    suspended_until: Mapped[int] = mapped_column(BigInteger, default=0)
    banned: Mapped[int] = mapped_column(SmallInteger, default=0)
    created_at: Mapped[int] = mapped_column(BigInteger, default=0)
    last_seen: Mapped[int] = mapped_column(BigInteger, default=0)


class ScoreRun(Base):
    __tablename__ = "score_run"
    id: Mapped[str] = mapped_column(String(32), primary_key=True)
    username: Mapped[str] = mapped_column(String(190), index=True)
    mode: Mapped[str] = mapped_column(String(16))
    score: Mapped[int] = mapped_column(BigInteger, default=0)
    hands: Mapped[int] = mapped_column(Integer, default=0)
    wins: Mapped[int] = mapped_column(Integer, default=0)
    seconds: Mapped[int] = mapped_column(Integer, default=0)
    face_score: Mapped[int] = mapped_column(Integer, default=0)
    day: Mapped[int] = mapped_column(BigInteger, default=0)
    created_at: Mapped[int] = mapped_column(BigInteger, default=0)
    struck: Mapped[int] = mapped_column(SmallInteger, default=0)


class RunTicket(Base):
    __tablename__ = "run_ticket"
    token: Mapped[str] = mapped_column(String(64), primary_key=True)
    username: Mapped[str] = mapped_column(String(190))
    mode: Mapped[str] = mapped_column(String(16))
    seed: Mapped[int] = mapped_column(BigInteger, default=0)
    expires_at: Mapped[int] = mapped_column(BigInteger, default=0)
    used: Mapped[int] = mapped_column(SmallInteger, default=0)


class Flag(Base):
    __tablename__ = "flag"
    id: Mapped[str] = mapped_column(String(32), primary_key=True)
    username: Mapped[str] = mapped_column(String(190))
    run_id: Mapped[str] = mapped_column(String(32))
    mode: Mapped[str] = mapped_column(String(16))
    score: Mapped[int] = mapped_column(BigInteger, default=0)
    hands: Mapped[int] = mapped_column(Integer, default=0)
    seconds: Mapped[int] = mapped_column(Integer, default=0)
    reason: Mapped[str] = mapped_column(String(255), default="")
    created_at: Mapped[int] = mapped_column(BigInteger, default=0)
    pending: Mapped[int] = mapped_column(SmallInteger, default=1)
    resolved_by: Mapped[str] = mapped_column(String(190), default="")


class Friend(Base):
    __tablename__ = "friend"
    id: Mapped[str] = mapped_column(String(64), primary_key=True)
    username: Mapped[str] = mapped_column(String(190))
    friend: Mapped[str] = mapped_column(String(190))
    created_at: Mapped[int] = mapped_column(BigInteger, default=0)


class DailySeed(Base):
    __tablename__ = "daily_seed"
    day: Mapped[str] = mapped_column(String(10), primary_key=True)
    seed: Mapped[int] = mapped_column(BigInteger, default=0)
    set_by: Mapped[str] = mapped_column(String(190), default="")
    created_at: Mapped[int] = mapped_column(BigInteger, default=0)


class AdNonce(Base):
    __tablename__ = "ad_nonce"
    id: Mapped[str] = mapped_column(String(64), primary_key=True)
    username: Mapped[str] = mapped_column(String(190))
    created_at: Mapped[int] = mapped_column(BigInteger, default=0)


class Broadcast(Base):
    __tablename__ = "broadcast"
    id: Mapped[str] = mapped_column(String(32), primary_key=True)
    title: Mapped[str] = mapped_column(String(80))
    body: Mapped[str] = mapped_column(String(255))
    days: Mapped[int] = mapped_column(Integer, default=0)
    targets: Mapped[int] = mapped_column(Integer, default=0)
    created_at: Mapped[int] = mapped_column(BigInteger, default=0)


class PushDevice(Base):
    __tablename__ = "push_device"
    id: Mapped[str] = mapped_column(String(64), primary_key=True)
    username: Mapped[str] = mapped_column(String(190))
    provider: Mapped[str] = mapped_column(String(16))
    token: Mapped[str] = mapped_column(String(1024))
    platform: Mapped[str] = mapped_column(String(32), default="")
    updated_at: Mapped[int] = mapped_column(BigInteger, default=0)


class StorePurchase(Base):
    __tablename__ = "store_purchase"
    id: Mapped[str] = mapped_column(String(64), primary_key=True)
    username: Mapped[str] = mapped_column(String(190))
    store: Mapped[str] = mapped_column(String(16))
    sku: Mapped[str] = mapped_column(String(64))
    coins: Mapped[int] = mapped_column(Integer, default=0)
    created_at: Mapped[int] = mapped_column(BigInteger, default=0)


class AdminAction(Base):
    __tablename__ = "admin_action"
    id: Mapped[str] = mapped_column(String(32), primary_key=True)
    admin: Mapped[str] = mapped_column(String(190))
    username: Mapped[str] = mapped_column(String(190))
    action: Mapped[str] = mapped_column(String(24))
    reason: Mapped[str] = mapped_column(String(255), default="")
    created_at: Mapped[int] = mapped_column(BigInteger, default=0)


class TableTicket(Base):
    """A single-use ticket for the table socket, keyed by its digest."""
    __tablename__ = "table_ticket"
    ticket_hash: Mapped[str] = mapped_column(String(64), primary_key=True)
    username: Mapped[str] = mapped_column(String(190))
    expires_at: Mapped[int] = mapped_column(BigInteger, default=0, index=True)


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
