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
SQLAlchemy models, all of them -- the later slices of the port add services,
never tables.

The columns are the Java schema's (V1 to V7), so either server opens the
other's database: times are epoch milliseconds in BIGINT, flags are
SMALLINT 0 or 1, and a replay, a pack draft or a file is TEXT (LONGTEXT on
MySQL, as the Java migrations spell it). Every column is NOT NULL there, so
every one has a default here.

The migrations' secondary indexes are not declared: Codename One's
SQLAlchemy creates none (``index=True`` and ``Index`` are not emitted by
``create_all``), so declaring them would make the two runtimes' schemas
differ.

``Account``, ``SignIn``, ``AuthCode`` and ``RefreshToken`` are this server's
own: the Java one keeps sign-ins in Spring Security's tables, which a
Python server has no reason to imitate.
"""
from sqlalchemy import BigInteger, Integer, SmallInteger, String, Text
from sqlalchemy.dialects.mysql import LONGTEXT
from sqlalchemy.orm import DeclarativeBase, Mapped, mapped_column

LONG_TEXT = Text().with_variant(LONGTEXT(), "mysql", "mariadb")


class Base(DeclarativeBase):
    pass


class Profile(Base):
    __tablename__ = "profile"
    username: Mapped[str] = mapped_column(String(190), primary_key=True)
    display_name: Mapped[str] = mapped_column(String(40), default="")
    trophies: Mapped[int] = mapped_column(Integer, default=0)
    wins: Mapped[int] = mapped_column(Integer, default=0)
    losses: Mapped[int] = mapped_column(Integer, default=0)
    draws: Mapped[int] = mapped_column(Integer, default=0)
    coins: Mapped[int] = mapped_column(Integer, default=0)
    gems: Mapped[int] = mapped_column(Integer, default=0)
    runner: Mapped[str] = mapped_column(String(40), default="")
    owned: Mapped[str] = mapped_column(String(1000), default="")
    outfit: Mapped[str] = mapped_column(String(40), default="")
    flagged: Mapped[int] = mapped_column(SmallInteger, default=0)
    muted: Mapped[int] = mapped_column(SmallInteger, default=0)
    suspended_until: Mapped[int] = mapped_column(BigInteger, default=0)
    banned: Mapped[int] = mapped_column(SmallInteger, default=0)
    created_at: Mapped[int] = mapped_column(BigInteger, default=0)
    last_seen: Mapped[int] = mapped_column(BigInteger, default=0)
    ad_day: Mapped[int] = mapped_column(BigInteger, default=0)
    ad_count: Mapped[int] = mapped_column(Integer, default=0)
    left_streak: Mapped[int] = mapped_column(Integer, default=0)


class Flag(Base):
    __tablename__ = "flag"
    id: Mapped[str] = mapped_column(String(32), primary_key=True)
    username: Mapped[str] = mapped_column(String(190), default="")
    kind: Mapped[str] = mapped_column(String(16), default="")
    reason: Mapped[str] = mapped_column(String(255), default="")
    race_id: Mapped[str] = mapped_column(String(32), default="")
    reporter: Mapped[str] = mapped_column(String(190), default="")
    created_at: Mapped[int] = mapped_column(BigInteger, default=0)
    pending: Mapped[int] = mapped_column(SmallInteger, default=0)
    resolved_by: Mapped[str] = mapped_column(String(190), default="")


class AdminAction(Base):
    __tablename__ = "admin_action"
    id: Mapped[str] = mapped_column(String(32), primary_key=True)
    admin: Mapped[str] = mapped_column(String(190), default="")
    username: Mapped[str] = mapped_column(String(190), default="")
    action: Mapped[str] = mapped_column(String(24), default="")
    reason: Mapped[str] = mapped_column(String(255), default="")
    created_at: Mapped[int] = mapped_column(BigInteger, default=0)


class StorePurchase(Base):
    __tablename__ = "store_purchase"
    id: Mapped[str] = mapped_column(String(64), primary_key=True)
    username: Mapped[str] = mapped_column(String(190), default="")
    store: Mapped[str] = mapped_column(String(16), default="")
    sku: Mapped[str] = mapped_column(String(64), default="")
    gems: Mapped[int] = mapped_column(Integer, default=0)
    created_at: Mapped[int] = mapped_column(BigInteger, default=0)


class GameTicket(Base):
    __tablename__ = "game_ticket"
    ticket_hash: Mapped[str] = mapped_column(String(64), primary_key=True)
    username: Mapped[str] = mapped_column(String(190), default="")
    expires_at: Mapped[int] = mapped_column(BigInteger, default=0)


class PushDevice(Base):
    __tablename__ = "push_device"
    id: Mapped[str] = mapped_column(String(64), primary_key=True)
    username: Mapped[str] = mapped_column(String(190), default="")
    provider: Mapped[str] = mapped_column(String(16), default="")
    token: Mapped[str] = mapped_column(String(1024), default="")
    platform: Mapped[str] = mapped_column(String(32), default="")
    updated_at: Mapped[int] = mapped_column(BigInteger, default=0)


class RaceRecord(Base):
    __tablename__ = "race_record"
    id: Mapped[str] = mapped_column(String(32), primary_key=True)
    level: Mapped[str] = mapped_column(String(160), default="")
    players: Mapped[str] = mapped_column(String(1200), default="")
    names: Mapped[str] = mapped_column(String(300), default="")
    places: Mapped[str] = mapped_column(String(40), default="")
    scores: Mapped[str] = mapped_column(String(120), default="")
    trophies: Mapped[str] = mapped_column(String(120), default="")
    runners: Mapped[int] = mapped_column(Integer, default=0)
    humans: Mapped[int] = mapped_column(Integer, default=0)
    ticks: Mapped[int] = mapped_column(Integer, default=0)
    ended_at: Mapped[int] = mapped_column(BigInteger, default=0)
    rules_version: Mapped[str] = mapped_column(String(16), default="")
    replay: Mapped[str] = mapped_column(LONG_TEXT, default="")


class RaceEntry(Base):
    __tablename__ = "race_entry"
    id: Mapped[str] = mapped_column(String(230), primary_key=True)
    race_id: Mapped[str] = mapped_column(String(32), default="")
    username: Mapped[str] = mapped_column(String(190), default="")
    level: Mapped[str] = mapped_column(String(160), default="")
    place: Mapped[int] = mapped_column(Integer, default=0)
    runners: Mapped[int] = mapped_column(Integer, default=0)
    score: Mapped[int] = mapped_column(Integer, default=0)
    trophy_change: Mapped[int] = mapped_column(Integer, default=0)
    ticks: Mapped[int] = mapped_column(Integer, default=0)
    ended_at: Mapped[int] = mapped_column(BigInteger, default=0)


class Score(Base):
    __tablename__ = "score"
    id: Mapped[str] = mapped_column(String(400), primary_key=True)
    board: Mapped[str] = mapped_column(String(16), default="")
    level: Mapped[str] = mapped_column(String(160), default="")
    username: Mapped[str] = mapped_column(String(190), default="")
    display_name: Mapped[str] = mapped_column(String(40), default="")
    score: Mapped[int] = mapped_column(Integer, default=0)
    distance: Mapped[int] = mapped_column(Integer, default=0)
    coins: Mapped[int] = mapped_column(Integer, default=0)
    stars: Mapped[int] = mapped_column(Integer, default=0)
    seed: Mapped[int] = mapped_column(BigInteger, default=0)
    created_at: Mapped[int] = mapped_column(BigInteger, default=0)
    replay: Mapped[str] = mapped_column(LONG_TEXT, default="")


class Crew(Base):
    __tablename__ = "crew"
    code: Mapped[str] = mapped_column(String(16), primary_key=True)
    name: Mapped[str] = mapped_column(String(40), default="")
    owner: Mapped[str] = mapped_column(String(190), default="")
    members: Mapped[int] = mapped_column(Integer, default=0)
    created_at: Mapped[int] = mapped_column(BigInteger, default=0)


class CrewMember(Base):
    __tablename__ = "crew_member"
    id: Mapped[str] = mapped_column(String(210), primary_key=True)
    code: Mapped[str] = mapped_column(String(16), default="")
    username: Mapped[str] = mapped_column(String(190), default="")
    joined_at: Mapped[int] = mapped_column(BigInteger, default=0)


class Progress(Base):
    __tablename__ = "progress"
    username: Mapped[str] = mapped_column(String(190), primary_key=True)
    xp: Mapped[int] = mapped_column(Integer, default=0)
    tutorial_done: Mapped[int] = mapped_column(SmallInteger, default=0)
    chests: Mapped[int] = mapped_column(Integer, default=0)
    chests_opened: Mapped[int] = mapped_column(Integer, default=0)
    races: Mapped[int] = mapped_column(Integer, default=0)
    wins: Mapped[int] = mapped_column(Integer, default=0)
    metres: Mapped[int] = mapped_column(Integer, default=0)
    pickups: Mapped[int] = mapped_column(Integer, default=0)
    podiums: Mapped[int] = mapped_column(Integer, default=0)
    streak: Mapped[int] = mapped_column(Integer, default=0)
    best_streak: Mapped[int] = mapped_column(Integer, default=0)
    achievements: Mapped[str] = mapped_column(String(500), default="")
    quest_day: Mapped[int] = mapped_column(BigInteger, default=0)
    quest0: Mapped[int] = mapped_column(Integer, default=0)
    quest1: Mapped[int] = mapped_column(Integer, default=0)
    quest2: Mapped[int] = mapped_column(Integer, default=0)
    claimed: Mapped[int] = mapped_column(Integer, default=0)


class ForgePack(Base):
    __tablename__ = "forge_pack"
    id: Mapped[str] = mapped_column(String(40), primary_key=True)
    owner: Mapped[str] = mapped_column(String(190), default="")
    name: Mapped[str] = mapped_column(String(60), default="")
    author: Mapped[str] = mapped_column(String(60), default="")
    description: Mapped[str] = mapped_column(String(1200), default="")
    status: Mapped[str] = mapped_column(String(12), default="")
    official: Mapped[int] = mapped_column(SmallInteger, default=0)
    version: Mapped[int] = mapped_column(Integer, default=0)
    hash: Mapped[str] = mapped_column(String(16), default="")
    draft: Mapped[str] = mapped_column(LONG_TEXT, default="")
    forked_from: Mapped[str] = mapped_column(String(40), default="")
    plays: Mapped[int] = mapped_column(Integer, default=0)
    rating_sum: Mapped[int] = mapped_column(Integer, default=0)
    rating_count: Mapped[int] = mapped_column(Integer, default=0)
    reports: Mapped[int] = mapped_column(Integer, default=0)
    levels: Mapped[int] = mapped_column(Integer, default=0)
    defs: Mapped[int] = mapped_column(Integer, default=0)
    pending_assets: Mapped[int] = mapped_column(SmallInteger, default=0)
    created_at: Mapped[int] = mapped_column(BigInteger, default=0)
    updated_at: Mapped[int] = mapped_column(BigInteger, default=0)


class ForgePackVersion(Base):
    __tablename__ = "forge_pack_version"
    id: Mapped[str] = mapped_column(String(60), primary_key=True)
    pack_id: Mapped[str] = mapped_column(String(40), default="")
    version: Mapped[int] = mapped_column(Integer, default=0)
    hash: Mapped[str] = mapped_column(String(16), default="")
    content: Mapped[str] = mapped_column(LONG_TEXT, default="")
    published_at: Mapped[int] = mapped_column(BigInteger, default=0)


class ForgeAsset(Base):
    __tablename__ = "forge_asset"
    sha256: Mapped[str] = mapped_column(String(64), primary_key=True)
    owner: Mapped[str] = mapped_column(String(190), default="")
    name: Mapped[str] = mapped_column(String(80), default="")
    kind: Mapped[str] = mapped_column(String(8), default="")
    bytes: Mapped[int] = mapped_column(Integer, default=0)
    status: Mapped[str] = mapped_column(String(10), default="")
    animations: Mapped[str] = mapped_column(String(2000), default="")
    data: Mapped[str] = mapped_column(LONG_TEXT, default="")
    created_at: Mapped[int] = mapped_column(BigInteger, default=0)


class LevelStars(Base):
    __tablename__ = "level_stars"
    id: Mapped[str] = mapped_column(String(64), primary_key=True)
    username: Mapped[str] = mapped_column(String(190), default="")
    pack_id: Mapped[str] = mapped_column(String(40), default="")
    level_id: Mapped[str] = mapped_column(String(32), default="")
    stars: Mapped[int] = mapped_column(Integer, default=0)
    paid_stars: Mapped[int] = mapped_column(Integer, default=0)
    best: Mapped[int] = mapped_column(Integer, default=0)
    plays: Mapped[int] = mapped_column(Integer, default=0)
    updated_at: Mapped[int] = mapped_column(BigInteger, default=0)


class ForgeRating(Base):
    __tablename__ = "forge_rating"
    id: Mapped[str] = mapped_column(String(64), primary_key=True)
    username: Mapped[str] = mapped_column(String(190), default="")
    pack_id: Mapped[str] = mapped_column(String(40), default="")
    stars: Mapped[int] = mapped_column(Integer, default=0)


class ForgeEarning(Base):
    __tablename__ = "forge_earning"
    id: Mapped[str] = mapped_column(String(64), primary_key=True)
    username: Mapped[str] = mapped_column(String(190), default="")
    day: Mapped[int] = mapped_column(BigInteger, default=0)
    coins: Mapped[int] = mapped_column(Integer, default=0)


class ReferralCode(Base):
    __tablename__ = "referral_code"
    code: Mapped[str] = mapped_column(String(16), primary_key=True)
    username: Mapped[str] = mapped_column(String(190), default="")
    created_at: Mapped[int] = mapped_column(BigInteger, default=0)


class Referral(Base):
    __tablename__ = "referral"
    invitee: Mapped[str] = mapped_column(String(190), primary_key=True)
    inviter: Mapped[str] = mapped_column(String(190), default="")
    code: Mapped[str] = mapped_column(String(16), default="")
    campaign: Mapped[str] = mapped_column(String(40), default="")
    channel: Mapped[str] = mapped_column(String(40), default="")
    match_type: Mapped[str] = mapped_column(String(20), default="")
    state: Mapped[str] = mapped_column(String(10), default="")
    rewarded: Mapped[int] = mapped_column(SmallInteger, default=0)
    joined_at: Mapped[int] = mapped_column(BigInteger, default=0)
    played_at: Mapped[int] = mapped_column(BigInteger, default=0)


class Broadcast(Base):
    __tablename__ = "broadcast"
    id: Mapped[str] = mapped_column(String(32), primary_key=True)
    segment: Mapped[str] = mapped_column(String(10), default="")
    days: Mapped[int] = mapped_column(Integer, default=0)
    title: Mapped[str] = mapped_column(String(60), default="")
    body: Mapped[str] = mapped_column(String(200), default="")
    screen: Mapped[str] = mapped_column(String(20), default="")
    campaign: Mapped[str] = mapped_column(String(40), default="")
    targets: Mapped[int] = mapped_column(Integer, default=0)
    sent_by: Mapped[str] = mapped_column(String(190), default="")
    sent_at: Mapped[int] = mapped_column(BigInteger, default=0)


class Spotlight(Base):
    __tablename__ = "spotlight"
    id: Mapped[str] = mapped_column(String(10), primary_key=True)
    message: Mapped[str] = mapped_column(String(140), default="")
    pack_id: Mapped[str] = mapped_column(String(40), default="")
    screen: Mapped[str] = mapped_column(String(20), default="")
    updated_by: Mapped[str] = mapped_column(String(190), default="")
    updated_at: Mapped[int] = mapped_column(BigInteger, default=0)


class Pipeline(Base):
    __tablename__ = "pipeline"
    id: Mapped[str] = mapped_column(String(32), primary_key=True)
    name: Mapped[str] = mapped_column(String(40), default="")
    enabled: Mapped[int] = mapped_column(SmallInteger, default=0)
    conditions: Mapped[str] = mapped_column(String(500), default="")
    action: Mapped[str] = mapped_column(String(10), default="")
    title: Mapped[str] = mapped_column(String(60), default="")
    body: Mapped[str] = mapped_column(String(200), default="")
    screen: Mapped[str] = mapped_column(String(20), default="")
    amount: Mapped[int] = mapped_column(Integer, default=0)
    cooldown_days: Mapped[int] = mapped_column(Integer, default=0)
    reached: Mapped[int] = mapped_column(Integer, default=0)
    last_run: Mapped[int] = mapped_column(BigInteger, default=0)
    created_by: Mapped[str] = mapped_column(String(190), default="")


class PipelineHit(Base):
    __tablename__ = "pipeline_hit"
    id: Mapped[str] = mapped_column(String(230), primary_key=True)
    pipeline: Mapped[str] = mapped_column(String(32), default="")
    username: Mapped[str] = mapped_column(String(190), default="")
    hit_at: Mapped[int] = mapped_column(BigInteger, default=0)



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
