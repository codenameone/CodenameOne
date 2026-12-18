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

"""``Bridges``: a conversation linked to a Telegram or WhatsApp chat. Linking
makes it a plain-text conversation (the other network cannot hold the
end-to-end keys); the server relays what is said on either side."""
import sys
import threading

from sqlalchemy import delete, select

from parley import clock, ids, text, web
from parley.bridge import telegram_bridge, whatsapp_cloud_bridge
from parley.chat import conversations, messages, relays
from parley.domain import BridgeEvent, BridgeLink, Conversation, Membership
from parley.web import Status

TELEGRAM = "TELEGRAM"
WHATSAPP = "WHATSAPP"
MAX_TEXT = 4096
EVENT_MEMORY_MILLIS = 7 * 24 * 60 * 60 * 1000

_registered = [False]


def register():
    """Hands what is said on a linked conversation to the networks."""
    if not _registered[0]:
        _registered[0] = True
        relays.register(_outgoing)


def reset_for_tests():
    _registered[0] = False


def status():
    return {"telegram": telegram_bridge.configured(), "whatsapp": whatsapp_cloud_bridge.configured(),
            "telegramBot": telegram_bridge.bot_name()}


def list_(s, username):
    out = []
    for mine in s.scalars(select(Membership).where(Membership.username == username)).all():
        for link in s.scalars(select(BridgeLink).where(BridgeLink.conversation_id == mine.conversation_id)
                              .order_by(BridgeLink.created_at.asc(), BridgeLink.id.asc())).all():
            out.append(to_dto(link))
    return out


def all_(s):
    return [to_dto(r) for r in s.scalars(select(BridgeLink).order_by(BridgeLink.created_at.desc(),
                                                                       BridgeLink.id.desc())).all()]


def link(s, username, req):
    if req is None:
        raise Status(400, "Nothing to link")
    mine = conversations.member(s, web.string(req, "conversationId"), username)
    row = conversations.conversation(s, mine.conversation_id)
    if row.kind == conversations.DIRECT:
        raise Status(400, "Only a group or a channel can be bridged")
    _manager(mine)
    network = _bridge(web.string(req, "network"))
    chat = text.required(web.string(req, "externalChat"), 128, "the chat to link to")
    if s.scalars(select(BridgeLink).where(BridgeLink.network == network)
                 .where(BridgeLink.external_chat == chat)).first() is not None:
        raise Status(409, "That chat is already linked")
    if s.scalars(select(BridgeLink).where(BridgeLink.conversation_id == row.id)).first() is not None:
        raise Status(409, "This conversation is already bridged")
    made = BridgeLink(id=ids.next_id(), conversation_id=row.id, network=network, external_chat=chat,
                      label=text.optional(web.string(req, "label"), 80, "the link's name"), created_by=username,
                      created_at=clock.wall())
    s.add(made)
    s.flush()
    conversations.announce(s, row.id, "This conversation is now bridged to " + name(network)
                           + ". Messages here are no longer end-to-end encrypted.")
    return to_dto(made)


def unlink(s, username, id_):
    found = None if id_ is None else s.get(BridgeLink, id_)
    if found is None:
        raise Status(404, "No such bridge")
    _manager(conversations.member(s, found.conversation_id, username))
    out = to_dto(found)
    network = found.network
    conversation_id = found.conversation_id
    s.delete(found)
    s.flush()
    conversations.announce(s, conversation_id, "The bridge to " + name(network)
                           + " was removed. New messages here are end-to-end encrypted again; the ones already"
                           " sent stay as they were.")
    return out


def incoming(s, network, external_chat, sender_name, text_, event_id):
    """A message that arrived from the other network: posted into the linked
    conversation by the bot, unless it was seen before."""
    if text_ is None or len(text_) == 0:
        return
    if event_id is not None and len(event_id) > 0:
        key = network + ":" + event_id
        if s.get(BridgeEvent, key) is not None:
            return
        now = clock.wall()
        s.execute(delete(BridgeEvent).where(BridgeEvent.received_at < now - EVENT_MEMORY_MILLIS))
        s.add(BridgeEvent(id=key, received_at=now))
        s.flush()
    found = s.scalars(select(BridgeLink).where(BridgeLink.network == network)
                      .where(BridgeLink.external_chat == external_chat)).first()
    if found is None:
        return
    said = "%s (%s): %s" % (sender_name, name(network), text_)
    messages.post(s, found.conversation_id, conversations.BOT, said[:MAX_TEXT] if len(said) > MAX_TEXT else said)


def _outgoing(s, conversation_id, sender, sender_name, text_):
    for found in s.scalars(select(BridgeLink).where(BridgeLink.conversation_id == conversation_id)).all():
        bridge = telegram_bridge if found.network == TELEGRAM else whatsapp_cloud_bridge
        if not bridge.configured():
            continue
        chat = found.external_chat
        threading.Thread(target=_send, args=(bridge, chat, sender_name, text_), daemon=True).start()


def _send(bridge, chat, sender_name, text_):
    try:
        bridge.send(chat, sender_name, text_)
    except Exception as failed:
        sys.stderr.write("[bridge] %s send failed: %s\n" % (bridge.NETWORK, failed))


def _bridge(network):
    bridge = telegram_bridge if network == TELEGRAM else whatsapp_cloud_bridge if network == WHATSAPP else None
    if bridge is None:
        raise Status(400, "There is no such network")
    if not bridge.configured():
        raise Status(409, "This server is not set up to bridge to " + name(network))
    return bridge.NETWORK


def _manager(mine):
    if mine.role not in (conversations.OWNER, conversations.ADMIN):
        raise Status(403, "Only the group's admins can change bridges")


def name(network):
    return "Telegram" if network == TELEGRAM else "WhatsApp"


def to_dto(row):
    return {"id": row.id, "conversationId": row.conversation_id, "network": row.network,
            "externalChat": row.external_chat, "label": row.label, "createdAt": row.created_at}
