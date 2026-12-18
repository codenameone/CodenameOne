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

"""``Calls``: voice and video calls between two people. The server only
carries the signalling (the offer, the answer, the ICE candidates) between
their devices and keeps who is calling whom; the media never touches it."""
import base64

from sqlalchemy import delete, select

from java.com.codename1.backend import Crypto

from parley import clock, config, db, ids, web
from parley.chat import conversations
from parley.device import devices
from parley.domain import CallLine, CallRecord, CallSetup, ContactBlock, Device, Profile
from parley.live import live_hub
from parley.push import message_pushes
from parley.web import Status

RINGING = "RINGING"
ACCEPTED = "ACCEPTED"
ENDED = "ENDED"
MISSED = "MISSED"
DECLINED = "DECLINED"
BUSY = "BUSY"

OFFER = "OFFER"
ANSWER = "ANSWER"
ICE = "ICE"
ACCEPT = "ACCEPT"
DECLINE = "DECLINE"
END = "END"

MAX_PAYLOAD = 16384
MAX_SETUP = 16384
RING_MILLIS = 45000
STALE_MILLIS = 6 * 3600000


def start(s, username, req, busy):
    if req is None:
        raise Status(400, "Nothing to call")
    conversation_id = web.string(req, "conversationId")
    conversations.member(s, conversation_id, username)
    chat = conversations.conversation(s, conversation_id)
    if chat.kind != conversations.DIRECT:
        raise Status(400, "Calls are between two people")
    callee = None
    for each in conversations.usernames(s, chat.id):
        if each != username:
            callee = each
    if callee is None or callee == conversations.BOT:
        raise Status(400, "There is nobody to call here")
    if s.get(CallLine, username) is not None:
        raise Status(409, "You are already in a call")
    now = clock.wall()
    row = CallRecord(id=ids.next_id(), conversation_id=chat.id, caller=username, caller_device="", callee=callee,
                     callee_device="", video=1 if web.boolean(req, "video") else 0, started_at=now,
                     answered_at=0, ended_at=0, state=RINGING)
    blocked = _blocked(s, username, callee)
    if busy or s.get(CallLine, callee) is not None:
        row.state = BUSY
        row.ended_at = now
    s.add(row)
    s.flush()
    if row.state == RINGING:
        s.add(CallLine(id=username, call_id=row.id))
        if not blocked:
            s.add(CallLine(id=callee, call_id=row.id))
        s.add(CallSetup(id=row.id, offer="", candidates=""))
        s.flush()
    return to_dto(row)


def line_taken(s, username, conversation_id):
    if s.get(CallLine, username) is not None:
        return True
    if conversation_id is None:
        return False
    for each in conversations.usernames(s, conversation_id):
        if s.get(CallLine, each) is not None:
            return True
    return False


def ring(s, call):
    row = s.get(CallRecord, call["id"])
    if row is None or row.state != RINGING or _blocked(s, row.caller, row.callee):
        return
    live_hub.to_users([row.callee], _frame(s, row, "ring"))
    message_pushes.ring(s, row.callee, row.id, uuid(row.id), _name(s, row.caller), row.caller, bool(row.video))


def ring_device(s, username, device):
    rows = s.scalars(select(CallRecord).where((CallRecord.caller == username) | (CallRecord.callee == username))
                     .where(CallRecord.ended_at == 0)).all()
    for row in rows:
        if row.callee == username and row.state == RINGING and not _blocked(s, row.caller, row.callee):
            live_hub.to_device(device, _frame(s, row, "ring"))


def signal(s, username, id_, sig):
    if id_ is not None:
        db.hold(s, CallRecord, id_)
    row = None if id_ is None else s.get(CallRecord, id_)
    if row is None or username not in (row.caller, row.callee):
        raise Status(404, "No such call")
    type_ = None if sig is None else web.string(sig, "type")
    if type_ is None:
        raise Status(400, "Say what the signal is")
    payload = web.string(sig, "payload")
    if payload is not None and len(payload) > MAX_PAYLOAD:
        raise Status(413, "That signal is too long")
    if row.ended_at != 0:
        return to_dto(row)
    caller = username == row.caller
    device = web.string(sig, "fromDevice") or ""
    if not caller and row.state != RINGING and len(row.callee_device) > 0 and row.callee_device != device:
        raise Status(409, "The call was answered on another device")
    if len(device) > 0 and not devices.owns(s, username, device):
        raise Status(400, "That is not one of your devices")
    now = clock.wall()
    if type_ == OFFER and caller:
        row.caller_device = device
        _remember(s, row, payload, True)
    elif type_ == ICE and caller and row.state == RINGING:
        _remember(s, row, payload, False)
    elif type_ == ACCEPT and not caller and row.state == RINGING:
        row.state = ACCEPTED
        row.answered_at = now
        row.callee_device = device
        ring_id = uuid(row.id)
        callee = row.callee
        answered = _frame(s, row, "answered")
        answered["answeredBy"] = device
        replayed = _replay(s, row)
        callee_device = row.callee_device

        def answered_after(s2):
            message_pushes.cancel_ring(s2, callee, ring_id)
            live_hub.to_users([callee], answered)
            for f in replayed:
                live_hub.to_device(callee_device, f)

        web.after_commit(s, answered_after)
    elif type_ == DECLINE and not caller and row.state == RINGING:
        _end(s, row, DECLINED, now)
    elif type_ == END:
        _end(s, row, MISSED if row.state == RINGING else ENDED, now)
    elif type_ not in (OFFER, ANSWER, ICE, ACCEPT):
        raise Status(400, "There is no such signal")
    frame = _frame(s, row, "signal")
    frame["signal"] = type_
    frame["payload"] = "" if payload is None else payload
    frame["fromDevice"] = device
    other = row.callee if caller else row.caller
    other_device = row.callee_device if caller else row.caller_device
    if caller and _blocked(s, row.caller, row.callee):
        return to_dto(row)

    def forward(s2):
        if len(other_device) == 0 or not live_hub.to_device(other_device, frame):
            live_hub.to_users([other], frame)

    web.after_commit(s, forward)
    s.flush()
    return to_dto(row)


def history(s, username):
    rows = s.scalars(select(CallRecord).where((CallRecord.caller == username) | (CallRecord.callee == username))
                     .order_by(CallRecord.started_at.desc(), CallRecord.id.desc()).limit(100)).all()
    return [to_dto(r) for r in rows]


def ice(s, username):
    stun = config.get("parley.ice.stun", "stun:stun.l.google.com:19302")
    turn = config.get("parley.ice.turn", "")
    secret = config.get("parley.ice.secret", "")
    ttl = config.get_int("parley.ice.ttl", 86400)
    servers = []
    if len(stun) > 0:
        servers.append({"urls": _split(stun), "username": "", "credential": ""})
    if len(turn) > 0 and len(secret) > 0:
        user = "%d:%s" % (clock.wall() // 1000 + ttl, username)
        digest = bytes(Crypto.hmac(Crypto.SHA1, secret.encode("utf-8"), user.encode("utf-8")))
        servers.append({"urls": _split(turn), "username": user,
                        "credential": base64.b64encode(digest).decode("ascii")})
    return {"servers": servers, "ttlSeconds": ttl}


def reap(s):
    """Ends the calls nobody answered and the ones nobody hung up."""
    now = clock.wall()
    rows = s.scalars(select(CallRecord).where(CallRecord.ended_at == 0)
                     .where(CallRecord.started_at < now - RING_MILLIS)).all()
    for row in rows:
        if row.state == RINGING:
            _end(s, row, MISSED, now)
            frame = _frame(s, row, "signal")
            to = [row.caller] if _blocked(s, row.caller, row.callee) else [row.caller, row.callee]
            web.after_commit(s, lambda s2, to=to, frame=frame: live_hub.to_users(to, frame))
        elif row.answered_at < now - STALE_MILLIS:
            _end(s, row, ENDED, now)
            frame = _frame(s, row, "signal")
            to = [row.caller, row.callee]
            web.after_commit(s, lambda s2, to=to, frame=frame: live_hub.to_users(to, frame))
    s.flush()


def _remember(s, row, payload, offer):
    setup = s.get(CallSetup, row.id)
    if setup is None or payload is None:
        return
    if offer:
        setup.offer = payload
    elif len(setup.candidates) + len(payload) < MAX_SETUP:
        setup.candidates = setup.candidates + payload + "\n"
    s.flush()


def _replay(s, row):
    out = []
    setup = s.get(CallSetup, row.id)
    if setup is None or len(setup.offer) == 0:
        return out
    out.append(_replayed(s, row, OFFER, setup.offer))
    for line in setup.candidates.split("\n"):
        if len(line) > 0:
            out.append(_replayed(s, row, ICE, line))
    s.delete(setup)
    s.flush()
    return out


def _replayed(s, row, type_, payload):
    frame = _frame(s, row, "signal")
    frame["signal"] = type_
    frame["payload"] = payload
    frame["fromDevice"] = row.caller_device
    return frame


def _end(s, row, state, now):
    ringing = row.state == RINGING
    row.state = state
    row.ended_at = now
    s.execute(delete(CallLine).where(CallLine.call_id == row.id))
    setup = s.get(CallSetup, row.id)
    if setup is not None:
        s.delete(setup)
    s.flush()
    if ringing:
        callee = row.callee
        ring_id = uuid(row.id)
        web.after_commit(s, lambda s2: message_pushes.cancel_ring(s2, callee, ring_id))


def _blocked(s, caller, callee):
    from parley.chat import messages
    return s.get(ContactBlock, messages.block_id(callee, caller)) is not None


def _frame(s, row, event):
    return {"type": "call", "event": event, "id": row.id, "conversationId": row.conversation_id,
            "caller": row.caller, "callerName": _name(s, row.caller), "callee": row.callee,
            "video": bool(row.video), "state": row.state, "uuid": uuid(row.id)}


def _name(s, username):
    p = s.get(Profile, username)
    return username if p is None else p.display_name


def uuid(id_):
    digest = bytes(Crypto.sha256(id_.encode("utf-8")))
    digits = "0123456789abcdef"
    out = []
    for i in range(16):
        if i in (4, 6, 8, 10):
            out.append("-")
        b = digest[i] & 255
        if i == 6:
            b = 0x40 | (b & 15)
        elif i == 8:
            b = 0xa0 | (b & 15)
        out.append(digits[b >> 4])
        out.append(digits[b & 15])
    return "".join(out)


def _split(urls):
    out = []
    for each in urls.split(","):
        url = each.strip()
        if len(url) > 0:
            out.append(url)
    return out


def to_dto(row):
    return {"id": row.id, "conversationId": row.conversation_id, "caller": row.caller, "callee": row.callee,
            "video": bool(row.video), "state": row.state, "startedAt": row.started_at,
            "answeredAt": row.answered_at, "endedAt": row.ended_at, "uuid": uuid(row.id)}
