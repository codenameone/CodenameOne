"""Everything that sends and receives a message.

Sending encrypts a copy for every device of everyone in the conversation (a
session per device, see ``Sessions``) and posts the copies; the server relays
them without being able to read them. Receiving fetches what is waiting for
this device, decrypts, keeps it in the store and acknowledges it. The live
channel says when to fetch.

One ``_Messenger`` lives for as long as someone is signed in; the module's
functions are what screens call."""
import time

from java.com.codename1.appkit import Net
from java.com.codename1.io import Log
from java.com.codename1.security import SecureRandom
from java.com.codename1.ui import CN
from java.com.codenameone.examples.parley.api import (AckDto, EnvelopeCopyDto, OutgoingDto)

from parley import prefs
from parley.chat import calls, media
from parley.crypto import codec, identity, sessions, vault
from parley.live import livechannel
from parley.net import api, session
from parley.store import message as msg
from parley.store import store

_MSG = "msg"
_REACT = "react"
_EDIT = "edit"
_DELETE = "delete"
_RECEIPT = "receipt"
_TYPING = "typing"
_KIND_MESSAGE = "MESSAGE"
_KIND_RECEIPT = "RECEIPT"
_KIND_TYPING = "TYPING"
# What a typing indicator carries: nothing, in base64.
_TYPING_BODY = "AA=="
_PENDING_ACKS = "pending-acks"


class _State:
    instance = None


_s = _State()


def _now():
    return int(time.time() * 1000)


class _Job:
    def __init__(self, conversationId, kind, payload, onlyTo, local):
        self.conversationId = conversationId
        self.kind = kind
        self.payload = payload
        self.onlyTo = onlyTo
        self.local = local
        self.attempts = 0


class _Messenger:
    def __init__(self, me):
        self.me = me
        self.queue = []
        self.busy = False
        self.syncing = False
        self.syncAgain = False
        self.devices = {}
        self.processed = {}
        self.toAck = []
        self.ackTimer = None
        self.housekeeping = None
        self.typing = {}
        self.typingListener = None
        self.lastTypingSent = {}
        self.topUpPending = False
        # Envelopes decrypted but not yet acknowledged when the app last
        # stopped. The server sends them again, and their ratchet keys are
        # spent, so they are acknowledged rather than decrypted a second time.
        pending = vault.get(_PENDING_ACKS)
        ids = None if pending is None else pending.get("ids")
        if isinstance(ids, list):
            for each in ids:
                if isinstance(each, str):
                    self.toAck.append(each)
                    self.processed[each] = True

    def savePendingAcks(self):
        vault.put(_PENDING_ACKS, {"ids": list(self.toAck)})

    # ------------------------------------------------------------ lifecycle

    def registerAgain(self):
        livechannel.stop()
        owner = identity.owner()

        def registered(device):
            identity.registered(device.id(), owner)
            if _s.instance is self:
                self.started()

        api.devices().register(identity.registration(_deviceName(), _platform()),
                               Net.to(registered, lambda status, message: Log.p(
                                   "Could not register this device again: " + str(message))))

    def started(self):
        self.resend()
        livechannel.start(identity.deviceId(), self)
        calls.signedIn()
        refreshConversations()
        self.fetch()
        self.topUpPreKeys()
        if self.housekeeping is not None:
            self.housekeeping.cancel()
        self.housekeeping = CN.setInterval(30000, lambda: CN.callSerially(self._tick))

    def _tick(self):
        if _s.instance is not self:
            return
        store.expireAll()
        # A rotation uploads the signed prekey alone: one-time keys are
        # topped up by count, and adding a batch on every rotation
        # would fill the server's quota on a quiet device. Until the
        # server has the new key it is offered again each tick, and
        # no further rotation retires the one the server still serves.
        if not identity.signedPreKeyPending() and identity.signedPreKeyAge() > 7 * 24 * 60 * 60 * 1000:
            identity.rotateSignedPreKey()
        if identity.signedPreKeyPending():
            upload = identity.signedOnly()
            api.devices().uploadPreKeys(identity.deviceId(), upload, Net.to(
                lambda count: identity.signedPreKeyUploaded(upload.signedPreKey().id()),
                lambda status, message: None))

    # -------------------------------------------------------------- sending

    def enqueue(self, job):
        self.queue.append(job)
        self.next()

    def next(self):
        if self.busy or len(self.queue) == 0 or _s.instance is not self:
            return
        self.busy = True
        self.send(self.queue[0])

    def done(self, job, status):
        if job in self.queue:
            self.queue.remove(job)
        if job.local is not None and job.local.status < status:
            job.local.status = status
            store.save(job.conversationId)
        elif job.local is not None and status == msg.FAILED:
            job.local.status = status
            store.save(job.conversationId)
        self.busy = False
        self.next()

    def send(self, job):
        if store.bridged(job.conversationId):
            if job.kind != _KIND_MESSAGE or job.payload.get("t") != _MSG:
                self.done(job, msg.SENT)
                return
            self.post(job, [], codec.string(job.payload.get("text")))
            return
        known = self.devices.get(job.conversationId)
        if known is None:
            def listed(found):
                self.devices[job.conversationId] = found
                self.send(job)

            api.conversations().devices(job.conversationId,
                                        Net.to(listed, lambda status, message: self.done(job, msg.FAILED)))
            return
        # Sessions first: fetch the bundle of the first device that has none,
        # then come back here, until every target has one.
        for each in self.targets(job, known):
            if not sessions.has(each.username(), each.deviceId()):
                def bundled(bundle):
                    try:
                        sessions.start(bundle)
                    except RuntimeError as forged:
                        # A bundle whose signature does not hold is not a
                        # device to talk to; nothing is sent rather than
                        # sending to a key the server made up.
                        Log.p(str(forged))
                        self.done(job, msg.FAILED)
                        return
                    self.send(job)

                def missing(status, message):
                    self.devices.pop(job.conversationId, None)
                    self.retry(job)

                api.devices().bundle(each.username(), each.deviceId(), Net.to(bundled, missing))
                return
        plaintext = codec.utf8(codec.dumps(job.payload))
        copies = []
        for each in self.targets(job, known):
            if job.kind == _KIND_TYPING:
                # Typing is not sealed. The server drops it for a device that
                # is offline, and on the ratchet every dropped one would be a
                # message key the receiver must skip: past the skip limit
                # the next real message would not open. It says nothing the
                # server, which relays it to this chat now, does not know.
                copies.append(EnvelopeCopyDto(each.username(), each.deviceId(), "", _TYPING_BODY))
                continue
            header, body = sessions.encrypt(each.username(), each.deviceId(), plaintext, job.conversationId)
            copies.append(EnvelopeCopyDto(each.username(), each.deviceId(), header, body))
        if len(copies) == 0 and job.kind != _KIND_MESSAGE:
            self.done(job, msg.SENT)
            return
        self.post(job, copies, "")

    def targets(self, job, known):
        mine = identity.deviceId()
        out = []
        for each in known:
            if each.deviceId() == mine:
                continue
            if job.onlyTo is not None and job.onlyTo != each.username():
                continue
            out.append(each)
        return out

    def post(self, job, copies, plaintext):
        clientId = job.local.clientId if job.local is not None else newId()
        out = OutgoingDto(job.conversationId, identity.deviceId(), clientId, job.kind, copies, plaintext)

        def sent(result):
            incomplete = ((result.missing() is not None and len(result.missing()) > 0)
                          or (result.stale() is not None and len(result.stale()) > 0))
            if incomplete:
                # A device joined or left since the list was fetched: fetch it
                # again and encrypt for the devices there are now.
                self.devices.pop(job.conversationId, None)
                self.retry(job)
                return
            self.done(job, msg.SENT)

        def failed(status, message):
            if status == 0 and job.attempts < 5 and job.local is not None:
                # Offline: try again in a while; the message waits as sending.
                job.attempts += 1
                self.busy = False
                CN.setTimeout(3000 * job.attempts, lambda: CN.callSerially(self.next))
                return
            self.done(job, msg.FAILED)

        api.messages().send(out, Net.to(sent, failed))

    def retry(self, job):
        job.attempts += 1
        if job.attempts > 3:
            self.done(job, msg.FAILED)
            return
        self.send(job)

    def resend(self):
        for conversationId, pending in store.unsent(self.me).items():
            for message in pending:
                self.enqueue(_Job(conversationId, _KIND_MESSAGE, _payloadOf(message), None, message))

    def receipt(self, conversationId, to, ids, state):
        self.enqueue(_Job(conversationId, _KIND_RECEIPT, {"t": _RECEIPT, "targets": ids, "state": state}, to, None))

    # ------------------------------------------------------------ receiving

    def fetch(self):
        if self.syncing:
            self.syncAgain = True
            return
        self.syncing = True
        self.syncAgain = False

        def got(batch):
            self.syncing = False
            if _s.instance is not self:
                return
            for each in batch.envelopes():
                self.receive(each.id(), each.conversationId(), each.sender(), each.senderDevice(), each.kind(),
                             each.header(), each.ciphertext(), each.sentAt(), each.expiresAt())

            def after():
                if batch.more() or self.syncAgain:
                    self.fetch()

            self.flushAcks(after)

        def failed(status, message):
            self.syncing = False
            if status == 404 or status == 403:
                # This device was unlinked from another one. Its keys are of
                # no use any more: start again as a new device.
                identity.registered("")
                sessions.clear()
                if _s.instance is self:
                    self.registerAgain()

        api.messages().sync(identity.deviceId(), 100, Net.to(got, failed))

    # What the live channel tells (see livechannel.start).

    def envelope(self, frame):
        self.receive(codec.string(frame.get("id")), codec.string(frame.get("conversationId")),
                     codec.string(frame.get("sender")), codec.string(frame.get("senderDevice")),
                     codec.string(frame.get("kind")), codec.string(frame.get("header")),
                     codec.string(frame.get("ciphertext")), codec.num(frame.get("sentAt")),
                     codec.num(frame.get("expiresAt")))
        if self.ackTimer is None:
            self.ackTimer = CN.setTimeout(400, lambda: CN.callSerially(self._ackNow))

    def _ackNow(self):
        self.ackTimer = None
        self.flushAcks(None)

    def conversationChanged(self, conversationId):
        self.devices.pop(conversationId, None)

        def got(row):
            if _s.instance is self:
                store.conversation(row, True)

        api.conversations().get(conversationId, Net.to(got, lambda status, message: refreshConversations()))

    def call(self, frame):
        calls.frame(frame)

    def connected(self):
        self.fetch()

    def flushAcks(self, then):
        if len(self.toAck) == 0:
            if then is not None:
                then()
            return
        ids = list(self.toAck)
        self.toAck.clear()

        def acked(ok):
            self.savePendingAcks()
            # The server will not send these again: their plaintext, kept in
            # case it did, can go.
            for each in ids:
                vault.remove(_inbox(each))
            if then is not None:
                then()

        def failed(status, message):
            # Not acknowledged: they go with the next flush. The vault copy
            # was never cleared, so a restart in between loses nothing.
            for each in ids:
                if each not in self.toAck:
                    self.toAck.append(each)
            if then is not None:
                then()

        api.messages().ack(identity.deviceId(), AckDto(ids), Net.to(acked, failed))

    def receive(self, envelopeId, conversationId, sender, senderDevice, kind, header, ciphertext, sentAt,
                expiresAt):
        if len(envelopeId) == 0:
            return
        try:
            self.open(envelopeId, conversationId, sender, senderDevice, kind, header, ciphertext, sentAt,
                      expiresAt)
        except vault.WriteFailed as unsaved:
            # The session state this message moved on could not be saved.
            # It is not acknowledged, so the server keeps it and the next
            # sync opens it again from the state that is on disk.
            Log.p(str(unsaved))
            self.processed.pop(envelopeId, None)
            return
        if envelopeId not in self.toAck:
            self.toAck.append(envelopeId)
            self.savePendingAcks()

    def open(self, envelopeId, conversationId, sender, senderDevice, kind, header, ciphertext, sentAt,
             expiresAt):
        if envelopeId in self.processed:
            return
        self.processed[envelopeId] = True
        while len(self.processed) > 2000:
            del self.processed[next(iter(self.processed))]
        if store.conversation(conversationId) is None:
            refreshConversations()
        body = codec.unb64(ciphertext)
        if body is None:
            return
        if kind == _KIND_TYPING:
            # Typing goes outside the ratchet; see send().
            if sender != self.me:
                self.noteTyping(conversationId, sender)
            return
        if len(header) == 0:
            if not store.bridged(conversationId) and kind != "SYSTEM":
                # In an encrypted chat a user's message always carries a
                # ratchet header. One without it is unauthenticated, and only
                # the server could have sent it: it is not shown as anyone's.
                Log.p("Dropped a plaintext envelope in an encrypted chat from " + sender)
                return
            self.plain(envelopeId, conversationId, sender, kind, codec.text(body), sentAt, expiresAt)
            return
        journaled = vault.get(_inbox(envelopeId))

        def journal(plain):
            vault.put(_inbox(envelopeId), {"p": codec.text(plain)})

        try:
            if journaled is not None:
                # Opened before a crash or a failed write, and its key spent
                # then: this is the plaintext kept for exactly this retry.
                payload = codec.parse(codec.string(journaled.get("p")))
            else:
                payload = codec.parse(codec.text(sessions.decrypt(sender, senderDevice, header, body,
                                                                  conversationId, journal)))
        except (RuntimeError, ValueError) as undecryptable:
            Log.p("Could not decrypt a message from " + sender + ": " + str(undecryptable))
            if kind == _KIND_MESSAGE:
                note = msg.Message()
                note.clientId = envelopeId
                note.sender = ""
                note.kind = msg.SYSTEM
                note.text = "A message from " + sender + " could not be decrypted."
                note.at = sentAt
                store.add(conversationId, note, self.me)
            return
        if payload is None:
            return
        self.topUpPreKeysLater()
        kindOf = codec.string(payload.get("t"))
        if kind == _KIND_MESSAGE:
            fits = kindOf in (_MSG, _REACT, _EDIT, _DELETE)
        else:
            fits = kind == _KIND_RECEIPT and kindOf == _RECEIPT
        if not fits:
            # The server enforces its rules -- who may post in an admins-only
            # group, what is pushed and logged -- by the envelope's kind, the
            # one thing it can read. A message sealed inside a receipt would
            # step around them, so a payload must be what its kind says.
            Log.p("Dropped a " + kindOf + " sent as " + kind + " by " + sender)
            return
        self.apply(conversationId, sender, payload, sentAt, expiresAt)

    def plain(self, envelopeId, conversationId, sender, kind, text, sentAt, expiresAt):
        message = msg.Message()
        message.clientId = envelopeId
        message.sender = sender if sender is not None else ""
        message.kind = msg.SYSTEM if kind == "SYSTEM" else msg.TEXT
        message.text = text
        message.at = sentAt
        message.expiresAt = expiresAt
        message.plain = True
        if sender is not None and sender == self.me:
            # This account's own message to a bridged chat, from another of
            # its devices: the server relays it in the clear like any other.
            message.status = msg.SENT
        if store.add(conversationId, message, self.me) and kind == "SYSTEM":
            # A notice is about the conversation itself: who is in it, the timer.
            self.conversationChanged(conversationId)

    def apply(self, conversationId, sender, payload, sentAt, expiresAt):
        kind = codec.string(payload.get("t"))
        if kind == _MSG:
            message = msg.Message()
            message.clientId = codec.string(payload.get("cid"))
            message.sender = sender
            message.kind = codec.string(payload.get("kind"))
            message.text = codec.string(payload.get("text"))
            attached = payload.get("media")
            if isinstance(attached, dict):
                message.media = attached
            message.replyTo = codec.string(payload.get("reply"))
            message.replyText = codec.string(payload.get("replyText"))
            message.at = sentAt
            message.expiresAt = expiresAt
            message.status = msg.SENT if sender == self.me else msg.DELIVERED
            if store.add(conversationId, message, self.me) and sender != self.me:
                self.receipt(conversationId, sender, [message.clientId], msg.DELIVERED)
        elif kind == _REACT:
            target = store.find(conversationId, codec.string(payload.get("target")))
            if target is not None:
                emoji = codec.string(payload.get("emoji"))
                if len(emoji) == 0:
                    target.reactions.pop(sender, None)
                else:
                    target.reactions[sender] = emoji
                store.save(conversationId)
        elif kind == _EDIT or kind == _DELETE:
            target = store.find(conversationId, codec.string(payload.get("target")))
            # Only the author edits or deletes, whatever a payload claims.
            if target is not None and target.sender == sender:
                if kind == _EDIT:
                    target.text = codec.string(payload.get("text"))
                    target.edited = True
                else:
                    _erase(target)
                store.save(conversationId)
        elif kind == _RECEIPT:
            state = codec.num(payload.get("state"))
            targets = payload.get("targets")
            if isinstance(targets, list):
                changed = False
                for each in targets:
                    target = store.find(conversationId, self.me + "/" + codec.string(each))
                    if target is not None and target.status < state <= msg.READ:
                        target.status = state
                        changed = True
                if changed:
                    store.save(conversationId)

    def noteTyping(self, conversationId, sender):
        who = self.typing.setdefault(conversationId, {})
        who[sender] = _now() + 6000
        if self.typingListener is not None:
            told = self.typingListener
            told(conversationId)
            CN.setTimeout(6500, lambda: CN.callSerially(lambda: told(conversationId)))

    def topUpPreKeysLater(self):
        if self.topUpPending:
            return
        self.topUpPending = True

        def later():
            self.topUpPending = False
            if _s.instance is self:
                self.topUpPreKeys()

        CN.setTimeout(5000, lambda: CN.callSerially(later))

    def topUpPreKeys(self):
        device = identity.deviceId()

        def counted(count):
            if _s.instance is self and count.remaining() < identity.LOW:
                api.devices().uploadPreKeys(device, identity.topUp(),
                                            Net.to(lambda after: None, lambda status, message: None))

        api.devices().preKeyCount(device, Net.to(counted, lambda status, message: None))


# ---------------------------------------------------------------- module API

def start(ready, failed):
    """Opens this account's vault and keys, registers the device the first
    time, and starts the live channel. ``ready()`` follows."""
    stop()
    owner = session.owner()
    vault.open(owner)
    identity.load()
    store.load()
    _s.instance = _Messenger(session.user().username())
    if len(identity.deviceId()) > 0:
        _s.instance.started()
        ready()
        return
    mine = identity.owner()

    def registered(device):
        if mine != identity.owner():
            return
        identity.registered(device.id(), mine)
        if _s.instance is not None:
            _s.instance.started()
        ready()

    api.devices().register(identity.registration(_deviceName(), _platform()), Net.to(registered, failed))


def stop():
    """Ends the messenger: nothing of the account stays in memory."""
    # A call outlives no session: hanging up releases the microphone,
    # camera and peer connection, and leaves no call behind for the
    # next account to inherit. The END goes out while there is still a
    # session to send it with; if it is lost the server's reaper ends
    # the call.
    calls.hangUp()
    if _s.instance is not None:
        if _s.instance.ackTimer is not None:
            _s.instance.ackTimer.cancel()
        if _s.instance.housekeeping is not None:
            _s.instance.housekeeping.cancel()
        _s.instance = None
    livechannel.stop()
    sessions.clear()
    store.clear()
    identity.forget()
    vault.close()


def wipe(owner):
    """Erases everything this device holds for ``owner``: keys, sessions, history."""
    stop()
    vault.open(owner)
    vault.destroy(owner)
    media.clearCache()


def running():
    return _s.instance is not None


def me():
    return "" if _s.instance is None else _s.instance.me


def _platform():
    if CN.isSimulator():
        return "simulator"
    platform = CN.getPlatformName()
    if platform == "ios":
        return "ios"
    if platform == "and":
        return "android"
    return "web" if platform == "HTML5" else "desktop"


def _deviceName():
    platform = CN.getPlatformName()
    if platform == "ios":
        return "iPhone"
    if platform == "and":
        return "Android phone"
    if platform == "HTML5":
        return "Web browser"
    return "Simulator" if CN.isSimulator() else "Desktop"


def refreshConversations():
    if _s.instance is None:
        return

    def listed(rows):
        if _s.instance is not None:
            store.setConversations(rows)

    api.conversations().list(Net.to(listed, lambda status, message: None))


def sendText(conversationId, text, replyTo):
    return _queueMessage(conversationId, _message(msg.TEXT, text, None, replyTo))


def sendMedia(conversationId, kind, attached, caption):
    return _queueMessage(conversationId, _message(kind, caption, attached, None))


def react(conversationId, target, emoji):
    payload = {"t": _REACT, "target": target.key(), "emoji": emoji}
    if _s.instance is not None:
        me_ = _s.instance.me
        if len(emoji) == 0 or emoji == target.reactions.get(me_):
            target.reactions.pop(me_, None)
            payload["emoji"] = ""
        else:
            target.reactions[me_] = emoji
        store.save(conversationId)
        _s.instance.enqueue(_Job(conversationId, _KIND_MESSAGE, payload, None, None))


def edit(conversationId, target, text):
    if _s.instance is None or not target.mine(_s.instance.me):
        return
    target.text = text
    target.edited = True
    store.save(conversationId)
    _s.instance.enqueue(_Job(conversationId, _KIND_MESSAGE, {"t": _EDIT, "target": target.key(), "text": text},
                             None, None))


def deleteForEveryone(conversationId, target):
    if _s.instance is None or not target.mine(_s.instance.me):
        return
    _erase(target)
    store.save(conversationId)
    _s.instance.enqueue(_Job(conversationId, _KIND_MESSAGE, {"t": _DELETE, "target": target.key()}, None, None))


def typing(conversationId):
    """The person is typing in a conversation: tell the others, at most every four seconds."""
    if _s.instance is None or not prefs.typingIndicators() or store.bridged(conversationId):
        return
    now = _now()
    last = _s.instance.lastTypingSent.get(conversationId)
    if last is not None and now - last < 4000:
        return
    _s.instance.lastTypingSent[conversationId] = now
    _s.instance.enqueue(_Job(conversationId, _KIND_TYPING, {"t": _TYPING}, None, None))


def read(conversationId):
    """The conversation was looked at: its unread count goes to zero, and
    the senders are told, if the person lets them."""
    store.markRead(conversationId)
    if _s.instance is None or store.bridged(conversationId):
        return
    share = prefs.readReceipts()
    bySender = {}
    for each in store.messages(conversationId):
        if (not each.mine(_s.instance.me) and each.status < msg.READ and not each.plain
                and each.kind != msg.SYSTEM):
            each.status = msg.READ
            bySender.setdefault(each.sender, []).append(each.clientId)
    if len(bySender) == 0:
        return
    store.save(conversationId)
    if share:
        for sender, ids in bySender.items():
            _s.instance.receipt(conversationId, sender, ids, msg.READ)


def listenTyping(listener):
    """Tells ``listener(conversationId)`` when someone starts or stops typing."""
    if _s.instance is not None:
        _s.instance.typingListener = listener


def typists(conversationId):
    """Who is typing in a conversation right now."""
    if _s.instance is None:
        return []
    who = _s.instance.typing.get(conversationId)
    now = _now()
    return [name for name, until in (who or {}).items() if until > now]


def retry(conversationId, failed):
    """Sends a message that failed once more."""
    if _s.instance is None or failed.status != msg.FAILED:
        return
    failed.status = msg.SENDING
    store.save(conversationId)
    _s.instance.enqueue(_Job(conversationId, _KIND_MESSAGE, _payloadOf(failed), None, failed))


def sync():
    """Fetches what is waiting for this device."""
    if _s.instance is not None:
        _s.instance.fetch()


def newId():
    return codec.b64(SecureRandom.bytes(12)).replace("/", "_").replace("+", "-")


def _message(kind, text, attached, replyTo):
    payload = {"t": _MSG, "cid": newId(), "kind": kind, "text": "" if text is None else text}
    if attached is not None:
        payload["media"] = attached
    if replyTo is not None:
        payload["reply"] = replyTo.key()
        payload["replyText"] = store.preview(replyTo)
    return payload


def _payloadOf(message):
    payload = {"t": _MSG, "cid": message.clientId, "kind": message.kind, "text": message.text}
    if message.media is not None:
        payload["media"] = message.media
    if len(message.replyTo) > 0:
        payload["reply"] = message.replyTo
        payload["replyText"] = message.replyText
    return payload


def _queueMessage(conversationId, payload):
    if _s.instance is None:
        return None
    local = msg.Message()
    local.clientId = codec.string(payload.get("cid"))
    local.sender = _s.instance.me
    local.kind = codec.string(payload.get("kind"))
    local.text = codec.string(payload.get("text"))
    attached = payload.get("media")
    if isinstance(attached, dict):
        local.media = attached
    local.replyTo = codec.string(payload.get("reply"))
    local.replyText = codec.string(payload.get("replyText"))
    local.at = _now()
    local.status = msg.SENDING
    local.plain = store.bridged(conversationId)
    row = store.conversation(conversationId)
    if row is not None and row.disappearingSeconds() > 0:
        local.expiresAt = local.at + row.disappearingSeconds() * 1000
    store.add(conversationId, local, _s.instance.me)
    _s.instance.enqueue(_Job(conversationId, _KIND_MESSAGE, payload, None, local))
    return local


def _inbox(envelopeId):
    return "in." + envelopeId


def _erase(target):
    target.deleted = True
    target.text = ""
    target.media = None
    target.reactions.clear()
