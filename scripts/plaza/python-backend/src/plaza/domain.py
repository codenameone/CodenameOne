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
"""The tables: the Java server's ``domain`` entities, column for column.

The columns are the Java schema's, so either server opens the other's
database: times are epoch milliseconds in BIGINT and flags are SMALLINT 0 or
1. Every column is NOT NULL there, so every one has a default here. The
migrations' secondary indexes are declared with ``Index``.

``Account``, ``SignIn``, ``AuthCode`` and ``RefreshToken`` are this server's
own: the Java one keeps sign-ins in Spring Security's tables, which a
Python server has no reason to imitate.
"""
from sqlalchemy import BigInteger, Index, Integer, SmallInteger, String, Text
from sqlalchemy.orm import DeclarativeBase, Mapped, mapped_column


class Base(DeclarativeBase):
    pass


class Profile(Base):
    __tablename__ = "profile"
    __table_args__ = (Index("profile_search_name", "search_name"),)
    username: Mapped[str] = mapped_column(String(190), primary_key=True)
    display_name: Mapped[str] = mapped_column(String(120), default="")
    phone: Mapped[str] = mapped_column(String(32), default="")
    phone_verified: Mapped[int] = mapped_column(SmallInteger, default=0)
    created_at: Mapped[int] = mapped_column(BigInteger, default=0)
    language: Mapped[str] = mapped_column(String(8), default="en")
    flagged: Mapped[int] = mapped_column(SmallInteger, default=0)
    flag_reason: Mapped[str] = mapped_column(String(255), default="")
    bio: Mapped[str] = mapped_column(String(280), default="")
    avatar: Mapped[str] = mapped_column(String(128), default="")
    website: Mapped[str] = mapped_column(String(255), default="")
    search_name: Mapped[str] = mapped_column(String(320), default="")

class Preference(Base):
    __tablename__ = "preference"
    username: Mapped[str] = mapped_column(String(190), primary_key=True)
    theme: Mapped[str] = mapped_column(String(8), default="")
    notify_replies: Mapped[int] = mapped_column(SmallInteger, default=0)
    notify_reactions: Mapped[int] = mapped_column(SmallInteger, default=0)
    notify_follows: Mapped[int] = mapped_column(SmallInteger, default=0)
    notify_mentions: Mapped[int] = mapped_column(SmallInteger, default=0)
    private_account: Mapped[int] = mapped_column(SmallInteger, default=0)
    show_sensitive: Mapped[int] = mapped_column(SmallInteger, default=0)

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
    __table_args__ = (Index("moderation_event_user", "username", "created_at"),)
    id: Mapped[str] = mapped_column(String(32), primary_key=True)
    username: Mapped[str] = mapped_column(String(190), default="")
    created_at: Mapped[int] = mapped_column(BigInteger, default=0)
    actor: Mapped[str] = mapped_column(String(190), default="")
    action: Mapped[str] = mapped_column(String(16), default="")
    reason: Mapped[str] = mapped_column(String(255), default="")

class PushDevice(Base):
    __tablename__ = "push_device"
    __table_args__ = (Index("push_device_username", "username"),)
    id: Mapped[str] = mapped_column(String(64), primary_key=True)
    username: Mapped[str] = mapped_column(String(190), default="")
    provider: Mapped[str] = mapped_column(String(16), default="")
    token: Mapped[str] = mapped_column(String(1024), default="")
    platform: Mapped[str] = mapped_column(String(32), default="")
    updated_at: Mapped[int] = mapped_column(BigInteger, default=0)

class NetworkSetting(Base):
    __tablename__ = "network_setting"
    id: Mapped[str] = mapped_column(String(32), primary_key=True)
    version: Mapped[int] = mapped_column(BigInteger, default=0)
    body: Mapped[str] = mapped_column(Text, default="")
    published_at: Mapped[int] = mapped_column(BigInteger, default=0)
    published_by: Mapped[str] = mapped_column(String(190), default="")

class Post(Base):
    __tablename__ = "post"
    __table_args__ = (Index("post_author_id", "author", "id"),
                      Index("post_group_id_id", "group_id", "id"),
                      Index("post_visibility_state_id", "visibility", "state", "id"),)
    id: Mapped[str] = mapped_column(String(32), primary_key=True)
    author: Mapped[str] = mapped_column(String(190), default="")
    type: Mapped[str] = mapped_column(String(32), default="")
    group_id: Mapped[str] = mapped_column(String(32), default="")
    created_at: Mapped[int] = mapped_column(BigInteger, default=0)
    title: Mapped[str] = mapped_column(String(200), default="")
    body: Mapped[str] = mapped_column(Text, default="")
    link: Mapped[str] = mapped_column(String(500), default="")
    tags: Mapped[str] = mapped_column(String(500), default="")
    media: Mapped[str] = mapped_column(String(1000), default="")
    repost_of: Mapped[str] = mapped_column(String(32), default="")
    visibility: Mapped[str] = mapped_column(String(16), default="")
    state: Mapped[str] = mapped_column(String(16), default="")
    reactions: Mapped[int] = mapped_column(Integer, default=0)
    score: Mapped[int] = mapped_column(Integer, default=0)
    comments: Mapped[int] = mapped_column(Integer, default=0)
    reposts: Mapped[int] = mapped_column(Integer, default=0)
    reports: Mapped[int] = mapped_column(Integer, default=0)

class PostTag(Base):
    __tablename__ = "post_tag"
    __table_args__ = (Index("post_tag_post_id", "post_id"),)
    id: Mapped[str] = mapped_column(String(400), primary_key=True)
    tag: Mapped[str] = mapped_column(String(64), default="")
    post_id: Mapped[str] = mapped_column(String(32), default="")
    visibility: Mapped[str] = mapped_column(String(16), default="")

class Reaction(Base):
    __tablename__ = "reaction"
    __table_args__ = (Index("reaction_username_post_id", "username", "post_id"),
                      Index("reaction_post_id", "post_id"),)
    id: Mapped[str] = mapped_column(String(400), primary_key=True)
    post_id: Mapped[str] = mapped_column(String(32), default="")
    username: Mapped[str] = mapped_column(String(190), default="")
    kind: Mapped[str] = mapped_column(String(32), default="")
    created_at: Mapped[int] = mapped_column(BigInteger, default=0)

class ReactionCount(Base):
    __tablename__ = "reaction_count"
    __table_args__ = (Index("reaction_count_post_id", "post_id"),)
    id: Mapped[str] = mapped_column(String(400), primary_key=True)
    post_id: Mapped[str] = mapped_column(String(32), default="")
    kind: Mapped[str] = mapped_column(String(32), default="")
    total: Mapped[int] = mapped_column(Integer, default=0)

class PostComment(Base):
    __tablename__ = "post_comment"
    __table_args__ = (Index("post_comment_post_id_id", "post_id", "id"),
                      Index("post_comment_author", "author"),)
    id: Mapped[str] = mapped_column(String(32), primary_key=True)
    post_id: Mapped[str] = mapped_column(String(32), default="")
    parent_id: Mapped[str] = mapped_column(String(32), default="")
    author: Mapped[str] = mapped_column(String(190), default="")
    body: Mapped[str] = mapped_column(String(2000), default="")
    created_at: Mapped[int] = mapped_column(BigInteger, default=0)
    depth: Mapped[int] = mapped_column(Integer, default=0)
    state: Mapped[str] = mapped_column(String(16), default="")

class Follow(Base):
    __tablename__ = "follow"
    __table_args__ = (Index("follow_followee_state", "followee", "state"),
                      Index("follow_follower_state", "follower", "state"),)
    id: Mapped[str] = mapped_column(String(400), primary_key=True)
    follower: Mapped[str] = mapped_column(String(190), default="")
    followee: Mapped[str] = mapped_column(String(190), default="")
    state: Mapped[str] = mapped_column(String(16), default="")
    created_at: Mapped[int] = mapped_column(BigInteger, default=0)

class InboxEntry(Base):
    __tablename__ = "inbox_entry"
    __table_args__ = (Index("inbox_username_post_id", "username", "post_id"),
                      Index("inbox_author", "author"),
                      Index("inbox_post_id", "post_id"),)
    id: Mapped[str] = mapped_column(String(400), primary_key=True)
    username: Mapped[str] = mapped_column(String(190), default="")
    post_id: Mapped[str] = mapped_column(String(32), default="")
    author: Mapped[str] = mapped_column(String(190), default="")
    created_at: Mapped[int] = mapped_column(BigInteger, default=0)

class SavedPost(Base):
    __tablename__ = "saved_post"
    __table_args__ = (Index("saved_post_username_post_id", "username", "post_id"),
                      Index("saved_post_post_id", "post_id"),)
    id: Mapped[str] = mapped_column(String(400), primary_key=True)
    username: Mapped[str] = mapped_column(String(190), default="")
    post_id: Mapped[str] = mapped_column(String(32), default="")
    created_at: Mapped[int] = mapped_column(BigInteger, default=0)

class SocialGroup(Base):
    __tablename__ = "social_group"
    id: Mapped[str] = mapped_column(String(32), primary_key=True)
    name: Mapped[str] = mapped_column(String(100), default="")
    description: Mapped[str] = mapped_column(String(500), default="")
    created_by: Mapped[str] = mapped_column(String(190), default="")
    created_at: Mapped[int] = mapped_column(BigInteger, default=0)
    members: Mapped[int] = mapped_column(Integer, default=0)

class GroupMember(Base):
    __tablename__ = "group_member"
    __table_args__ = (Index("group_member_username", "username"),
                      Index("group_member_group_id", "group_id"),)
    id: Mapped[str] = mapped_column(String(400), primary_key=True)
    group_id: Mapped[str] = mapped_column(String(32), default="")
    username: Mapped[str] = mapped_column(String(190), default="")
    created_at: Mapped[int] = mapped_column(BigInteger, default=0)

class ContentReport(Base):
    __tablename__ = "content_report"
    __table_args__ = (Index("content_report_state", "state"),
                      Index("content_report_post_id", "post_id"),
                      Index("content_report_target_kind_target_id_reporter_uq", "target_kind", "target_id", "reporter", unique=True),)
    id: Mapped[str] = mapped_column(String(32), primary_key=True)
    target_kind: Mapped[str] = mapped_column(String(16), default="")
    target_id: Mapped[str] = mapped_column(String(32), default="")
    post_id: Mapped[str] = mapped_column(String(32), default="")
    reporter: Mapped[str] = mapped_column(String(190), default="")
    reason: Mapped[str] = mapped_column(String(64), default="")
    created_at: Mapped[int] = mapped_column(BigInteger, default=0)
    state: Mapped[str] = mapped_column(String(16), default="")

class Notification(Base):
    __tablename__ = "notification"
    __table_args__ = (Index("notification_username_id", "username", "id"),
                      Index("notification_post_id", "post_id"),)
    id: Mapped[str] = mapped_column(String(32), primary_key=True)
    username: Mapped[str] = mapped_column(String(190), default="")
    kind: Mapped[str] = mapped_column(String(16), default="")
    actor: Mapped[str] = mapped_column(String(190), default="")
    post_id: Mapped[str] = mapped_column(String(32), default="")
    body: Mapped[str] = mapped_column(String(280), default="")
    created_at: Mapped[int] = mapped_column(BigInteger, default=0)
    seen: Mapped[int] = mapped_column(SmallInteger, default=0)

class Media(Base):
    __tablename__ = "media"
    __table_args__ = (Index("media_owner", "owner"),)
    id: Mapped[str] = mapped_column(String(64), primary_key=True)
    kind: Mapped[str] = mapped_column(String(8), default="")
    content_type: Mapped[str] = mapped_column(String(64), default="")
    width: Mapped[int] = mapped_column(Integer, default=0)
    height: Mapped[int] = mapped_column(Integer, default=0)
    bytes: Mapped[int] = mapped_column(BigInteger, default=0)
    owner: Mapped[str] = mapped_column(String(190), default="")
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
