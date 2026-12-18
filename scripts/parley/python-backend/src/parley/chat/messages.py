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

"""``Messages``: the server's part of an encrypted conversation: it takes one
sealed copy of a message per device, holds it until that device collects it,
and never reads it. (A conversation bridged to another network, or with the
demo bot, is not encrypted and takes plain text.)"""
from sqlalchemy import delete, func, select, update

from parley import b64, clock, ids, web
from parley.chat import conversations, fanout, relays
from parley.device import devices
from parley.domain import (ContactBlock, Conversation, Device, Envelope, MediaBlob, MessageLog, Membership,
                           OneTimePreKey, Profile)
from parley.web import Status

MESSAGE = "MESSAGE"
RECEIPT = "RECEIPT"
TYPING = "TYPING"
KEYS = "KEYS"
SIGNAL = "SIGNAL"
MAX_CIPHERTEXT = 65536
UNCLAIMED = 30 * 24 * 3600 * 1000
KINDS = [MESSAGE, RECEIPT, TYPING, KEYS, SIGNAL]


def send(s, username, message):
    if message is None:
        raise Status(400, "Nothing to send")
    kind = web.string(message, "kind")
    if kind is None:
        kind = MESSAGE
    if kind not in KINDS:
        raise Status(400, "That is not a kind of message")
    id_ = web.string(message, "conversationId")
    sender_device = web.string(message, "senderDevice")
    mine = conversations.member(s, id_, username)
    row = conversations.conversation(s, id_)
    devices.owned(s, username, sender_device)
    if kind == MESSAGE and row.admins_only and mine.role not in (conversations.ADMIN, conversations.OWNER):
        raise Status(403, "Only admins send messages here")
    group = row.kind != conversations.DIRECT
    now = clock.wall()
    expires_at = now + row.disappearing_seconds * 1000 if row.disappearing_seconds > 0 else 0

    client_id = (web.string(message, "clientId") or "").strip()
    log_id = None
    if kind == MESSAGE:
        if len(client_id) == 0 or len(client_id) > 64:
            raise Status(400, "A message needs the sender's id for it")
        log_id = ids.sha256(username + "/" + client_id)
        seen = s.get(MessageLog, log_id)
        if seen is not None:
            return {"messageId": seen.message_id, "sentAt": seen.sent_at, "missing": [], "stale": []}

    if len(conversations.bridge(s, id_)) > 0:
        return _send_plain(s, username, message, row, kind, log_id, now, expires_at, group)

    members = conversations.usernames(s, id_)
    targets = s.scalars(select(Device).where(Device.username.in_(members)).order_by(Device.id.asc())).all()
    expected = {}
    for d in targets:
        if d.id != sender_device:
            expected[d.id] = d.username
    copies = message.get("copies")
    if copies is None:
        copies = []
    if not isinstance(copies, list):
        raise Status(400, "copies is not a list")
    covered = set()
    stale = []
    for copy in copies:
        if copy is None or not isinstance(copy, dict) or copy.get("deviceId") is None:
            raise Status(400, "A copy for no device")
        device_id = web.string(copy, "deviceId")
        who = web.string(copy, "username")
        if who is None or who != expected.get(device_id):
            stale.append({"username": who, "deviceId": device_id})
        elif device_id in covered:
            raise Status(400, "Two copies for one device")
        else:
            covered.add(device_id)
    missing = []
    if kind == MESSAGE:
        for d in targets:
            if d.id in expected and d.id not in covered:
                missing.append({"username": d.username, "deviceId": d.id})
    if missing or stale:
        return {"messageId": "", "sentAt": now, "missing": missing, "stale": stale}

    message_id = ids.next_id()
    batch = []
    wake = []
    for copy in copies:
        who = web.string(copy, "username")
        if who != username and _blocked(s, who, username):
            continue
        given = web.string(copy, "ciphertext")
        payload = None if given is None else b64.decode(given)
        if payload is None or len(payload) > MAX_CIPHERTEXT:
            raise Status(400, "A copy is not a ciphertext this server takes")
        header = web.string(copy, "header") or ""
        if len(header) > 2048:
            raise Status(400, "That header is too long")
        batch.append(Envelope(id=ids.next_id(), message_id=message_id, conversation_id=id_, sender=username,
                              sender_device=sender_device, recipient=who,
                              recipient_device=web.string(copy, "deviceId"), kind=kind, header=header,
                              payload=payload, sent_at=now, expires_at=expires_at))
        if kind == MESSAGE and who != username and who not in wake and not _muted(s, id_, who):
            wake.append(who)
    if kind == TYPING:
        fanout.ephemeral(batch)
        return {"messageId": message_id, "sentAt": now, "missing": missing, "stale": stale}
    fanout.deliver(s, batch, wake, group)
    if kind == MESSAGE:
        _record(s, log_id, message_id, id_, username, kind, now)
        conversations.touched(s, id_, now)
    return {"messageId": message_id, "sentAt": now, "missing": missing, "stale": stale}


def _send_plain(s, username, message, row, kind, log_id, now, expires_at, group):
    if kind != MESSAGE:
        return {"messageId": "", "sentAt": now, "missing": [], "stale": []}
    text_ = (web.string(message, "plaintext") or "").strip()
    if len(text_) == 0 or len(text_) > 4096:
        raise Status(400, "A message here is plain text, up to 4096 characters")
    to = conversations.usernames(s, row.id)
    message_id = fanout.plain(s, row.id, username, web.string(message, "senderDevice"), MESSAGE, to, text_,
                              expires_at, group)
    _record(s, log_id, message_id, row.id, username, kind, now)
    conversations.touched(s, row.id, now)
    profile = s.get(Profile, username)
    relays.posted(s, row.id, username, username if profile is None else profile.display_name, text_)
    return {"messageId": message_id, "sentAt": now, "missing": [], "stale": []}


def post(s, conversation_id, sender, text_):
    """A message the server itself writes into a conversation (the demo bot,
    a bridge), as plain text."""
    row = conversations.conversation(s, conversation_id)
    now = clock.wall()
    expires_at = now + row.disappearing_seconds * 1000 if row.disappearing_seconds > 0 else 0
    message_id = fanout.plain(s, conversation_id, sender, fanout.SERVER_DEVICE, MESSAGE,
                              conversations.usernames(s, conversation_id), text_, expires_at,
                              row.kind != conversations.DIRECT)
    _record(s, ids.sha256(sender + "/" + message_id), message_id, conversation_id, sender, MESSAGE, now)
    conversations.touched(s, conversation_id, now)
    return message_id


def sync(s, username, device, limit):
    devices.owned(s, username, device)
    rows = s.scalars(select(Envelope).where(Envelope.recipient_device == device)
                     .order_by(Envelope.sent_at.asc(), Envelope.id.asc()).limit(100)).all()
    n = len(rows) if limit <= 0 else min(limit, len(rows))
    return {"envelopes": [fanout.to_dto(e) for e in rows[:n]], "more": n < len(rows) or len(rows) == 100}


def ack(s, username, device, req):
    devices.owned(s, username, device)
    given = None if req is None else req.get("ids")
    if given is not None:
        if not isinstance(given, list):
            raise Status(400, "ids is not a list")
        for each in given:
            s.execute(delete(Envelope).where(Envelope.id == each).where(Envelope.recipient_device == device))
    s.flush()
    return {"remaining": devices.remaining(s, device)}


def reap(s):
    """Drops what nobody collected: expired messages, messages a device never
    fetched, old attachments, and the duplicate-send log."""
    now = clock.wall()
    s.execute(delete(Envelope).where(Envelope.expires_at > 0).where(Envelope.expires_at <= now))
    s.execute(delete(Envelope).where(Envelope.sent_at < now - UNCLAIMED))
    s.execute(delete(MediaBlob).where(MediaBlob.created_at < now - UNCLAIMED))
    s.execute(delete(MessageLog).where(MessageLog.sent_at < now - 90 * 24 * 3600 * 1000))


def _record(s, log_id, message_id, conversation_id, sender, kind, now):
    if log_id is None:
        return
    s.add(MessageLog(id=log_id, message_id=message_id, conversation_id=conversation_id, sender=sender,
                     kind=kind, sent_at=now))
    s.flush()


def _muted(s, conversation_id, username):
    return bool(conversations.member(s, conversation_id, username).muted)


def _blocked(s, blocker, blocked):
    return s.get(ContactBlock, block_id(blocker, blocked)) is not None


def block_id(blocker, blocked):
    return ids.sha256(blocker + " " + blocked)
