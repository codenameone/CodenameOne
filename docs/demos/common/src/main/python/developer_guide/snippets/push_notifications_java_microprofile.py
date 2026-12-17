# Python twin of push-notifications-java-microprofile (scripts/developer-guide/guide_languages.rb).
import hashlib
import hmac
import json
import os
import time

from flask import Flask, request
from sqlalchemy import String, create_engine, delete
from sqlalchemy.orm import DeclarativeBase, Mapped, Session, mapped_column

app = Flask(__name__)

# The signing secret shown in Push > Settings. CN1_PUSH_CALLBACKSECRET overrides
# the value read from the environment, as it does for the Java server.
SECRET = os.environ.get("CN1_PUSH_CALLBACKSECRET", "")

# Reject a digest whose timestamp is older than this, to bound replay.
MAX_AGE_MS = 5 * 60 * 1000


class Base(DeclarativeBase):
    pass


class AppliedEvent(Base):
    # The deduplication marker: one row per event already applied.
    __tablename__ = "applied_push_events"
    event_key: Mapped[str] = mapped_column(String(300), primary_key=True)


class PushRegistration(Base):
    __tablename__ = "push_registrations"
    id: Mapped[int] = mapped_column(primary_key=True)
    provider: Mapped[str] = mapped_column(String(50))
    target: Mapped[str] = mapped_column(String(500))


engine = create_engine(os.environ.get("DATABASE_URL", "sqlite://"))
Base.metadata.create_all(engine)


# tag::push-notifications-java-microprofile[]
def verified(header, raw):
    # The signature covers the bytes as sent, so it is checked on the raw body.
    if not header or not SECRET:
        return False
    fields = {}
    for part in header.split(","):
        name, sep, value = part.partition("=")
        name = name.strip()
        if sep and name:
            fields[name] = value.strip()
    if "t" not in fields or "v1" not in fields:
        return False
    try:
        timestamp = int(fields["t"])
    except ValueError:
        return False
    if abs(int(time.time() * 1000) - timestamp) > MAX_AGE_MS:
        return False
    mac = hmac.new(SECRET.encode("utf-8"), f"{timestamp}.".encode("utf-8") + raw, hashlib.sha256)
    # compare_digest is the constant-time comparison. A plain == returns at the
    # first differing character, and that timing is enough to forge a signature.
    return hmac.compare_digest(mac.hexdigest().encode("ascii"), fields["v1"].encode("utf-8"))


def already_applied(session, event_key):
    return session.get(AppliedEvent, event_key) is not None


def remove_target_and_mark_applied(session, event_key, provider, target):
    # Both writes belong to the caller's transaction: a marker committed before
    # the deletion turns a retry into a silent skip.
    session.execute(delete(PushRegistration).where(
        PushRegistration.provider == provider, PushRegistration.target == target))
    session.add(AppliedEvent(event_key=event_key))


def apply_event(event):
    if event.get("reason") != "INVALID_TARGET":
        return
    provider = event.get("provider")
    target = event.get("token") or event.get("endpoint")
    if not provider or not target:
        raise ValueError("Missing push target")
    delivery_id = event.get("deliveryId")
    if delivery_id:
        event_key = "delivery:" + delivery_id
    else:
        at = event.get("at")
        if at is None:
            raise ValueError("Missing classic event timestamp")
        event_key = f"classic:{provider}:{len(target)}:{target}:{at}"
    # One transaction per event: the marker and the deletion commit together.
    with Session(engine) as session, session.begin():
        if already_applied(session, event_key):
            return
        remove_target_and_mark_applied(session, event_key, provider, target)


@app.post("/push/feedback")
def feedback():
    raw = request.get_data()
    if not verified(request.headers.get("X-CN1-Signature"), raw):
        # Anything but 2xx keeps the window at the sender and resends it, which
        # is what you want while a secret rotation is half-applied.
        return "bad signature", 401
    digest = json.loads(raw)
    for event in digest.get("events") or []:
        apply_event(event)
    # 2xx acknowledges that this window is durably applied, so it is answered
    # after the writes above have committed, not alongside them.
    return "ok", 200
# end::push-notifications-java-microprofile[]
