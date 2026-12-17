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

"""``Fanout``: stores an encrypted message's copies and tells the recipients'
devices, and wakes the people who are not connected."""
from sqlalchemy import select

from parley import b64, clock, ids
from parley import web
from parley.domain import Device, Envelope, Membership
from parley.live import live_hub
from parley.push import message_pushes

SERVER_DEVICE = "server"


def deliver(s, batch, wake, group):
    """Stores the envelopes, and once the request has committed sends each
    to its device and wakes the ``wake`` accounts that are not online."""
    for each in batch:
        s.add(each)
    s.flush()
    sent = list(batch)
    woken = list(wake)

    def after(s2):
        _announce(sent)
        for user in woken:
            if not live_hub.online(user):
                message_pushes.wake(s2, user, group)

    web.after_commit(s, after)


def ephemeral(batch):
    """Sends typing indicators and the like: never stored."""
    _announce(batch)


def _announce(batch):
    for each in batch:
        live_hub.to_device(each.recipient_device, frame(each))


def frame(e):
    return {"type": "envelope", "id": e.id, "messageId": e.message_id, "conversationId": e.conversation_id,
            "sender": e.sender, "senderDevice": e.sender_device, "kind": e.kind, "header": e.header,
            "ciphertext": b64.encode(e.payload), "sentAt": e.sent_at, "expiresAt": e.expires_at}


def to_dto(e):
    return {"id": e.id, "messageId": e.message_id, "conversationId": e.conversation_id, "sender": e.sender,
            "senderDevice": e.sender_device, "kind": e.kind, "header": e.header,
            "ciphertext": b64.encode(e.payload), "sentAt": e.sent_at, "expiresAt": e.expires_at}


def envelope(message_id, conversation_id, sender, sender_device, recipient, recipient_device, kind, header,
             payload, expires_at):
    return Envelope(id=ids.next_id(), message_id=message_id, conversation_id=conversation_id, sender=sender,
                    sender_device=sender_device, recipient=recipient, recipient_device=recipient_device,
                    kind=kind, header="" if header is None else header, payload=payload,
                    sent_at=clock.wall(), expires_at=expires_at)


def notice(s, conversation_id, to, text_, expires_at, group):
    """A line from the server itself (someone joined, the group was renamed)."""
    return plain(s, conversation_id, "", SERVER_DEVICE, "SYSTEM", to, text_, expires_at, group)


def plain(s, conversation_id, sender, sender_device, kind, to, text_, expires_at, group):
    """Delivers text the server wrote or may read: bots, bridges, notices."""
    message_id = ids.next_id()
    payload = text_.encode("utf-8")
    users = list(to)
    batch = []
    if users:
        for d in s.scalars(select(Device).where(Device.username.in_(users)).order_by(Device.id.asc())).all():
            if d.id != sender_device:
                batch.append(envelope(message_id, conversation_id, sender, sender_device, d.username, d.id,
                                      kind, "", payload, expires_at))
    wake = []
    if kind != "SYSTEM":
        for user in users:
            if user == sender:
                continue
            row = s.scalars(select(Membership).where(Membership.conversation_id == conversation_id)
                            .where(Membership.username == user)).first()
            if row is None or not row.muted:
                wake.append(user)
    deliver(s, batch, wake, group)
    return message_id
