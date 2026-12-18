"""One end-to-end encrypted session with one device: the X3DH key agreement
that starts it and the double ratchet that moves it on, so each message has a
key of its own and a stolen key opens nothing before or after it."""
from java.com.codename1.security import (Cipher, Hkdf, Hmac, KeyAgreement, KeyGenerator, PrivateKey, PublicKey,
                                         SecretKey, Signature)

from parley.crypto import codec, identity
from parley.crypto.codec import CryptoError

_X3DH_INFO = codec.utf8("Parley X3DH")
_ROOT_INFO = codec.utf8("Parley ratchet")
_MESSAGE_INFO = codec.utf8("Parley message")
_CHAIN_MESSAGE = bytes([1])
_CHAIN_NEXT = bytes([2])
# How many lost messages one message may claim, and how many keys of
# messages that arrived late are kept for them.
MAX_SKIP = 1000
MAX_KEPT = 2000


def _pub(spki):
    return PublicKey.fromX509(PublicKey.EC, spki)


def _ecdh(private, public):
    return bytes(KeyAgreement.ecdh(private, public))


def _derive(salt, secret, info, length):
    return bytes(Hkdf.derive("SHA-256", salt, secret, info, length))


def _x3dh(dh1, dh2, dh3, dh4):
    pad = b"\xff" * 32
    material = codec.concat(pad, dh1, dh2, dh3) if dh4 is None else codec.concat(pad, dh1, dh2, dh3, dh4)
    return _derive(bytes(32), material, _X3DH_INFO, 32)


def _rootStep(root, dhOut):
    out = _derive(root, dhOut, _ROOT_INFO, 64)
    return out[0:32], out[32:64]


def _chainKey(chain, which):
    if chain is None:
        raise CryptoError("This session cannot send or receive yet")
    return bytes(Hmac.sha256(chain, which))


class Ratchet:
    def __init__(self):
        self.rootKey = None
        self.sendChain = None
        self.receiveChain = None
        self.myRatchetPrivate = None
        self.myRatchetPublic = None
        self.theirRatchet = None
        self.sent = 0
        self.received = 0
        self.previous = 0
        self.associated = None
        self.theirIdentity = None
        # The X3DH fields, sent with every message until the other side answers.
        self.pending = None
        # The ephemeral key that started this session, when the other side did.
        self.ephemeralSeen = ""
        self.skipped = {}

    def startedBy(self):
        return self.ephemeralSeen

    def encrypt(self, plaintext, context):
        """Seals ``plaintext``; answers the header's JSON and the ciphertext."""
        messageKey = _chainKey(self.sendChain, _CHAIN_MESSAGE)
        self.sendChain = _chainKey(self.sendChain, _CHAIN_NEXT)
        header = {"v": 1, "dh": codec.b64(self.myRatchetPublic), "pn": self.previous, "n": self.sent, "c": context}
        if self.pending is not None:
            header.update(self.pending)
        self.sent += 1
        headerText = codec.dumps(header)
        return headerText, codec.b64(self._seal(messageKey, headerText, plaintext))

    def decrypt(self, header, headerText, ciphertext):
        dh = codec.unb64(header.get("dh"))
        n = codec.num(header.get("n"))
        pn = codec.num(header.get("pn"))
        if dh is None or n < 0 or pn < 0:
            raise CryptoError("That message has no ratchet header")
        skippedId = codec.b64(dh) + ":" + str(n)
        kept = self.skipped.pop(skippedId, None)
        if kept is not None:
            return self._open(codec.unb64(kept), headerText, ciphertext)
        if self.theirRatchet is None or codec.b64(dh) != codec.b64(self.theirRatchet):
            if self.receiveChain is not None:
                self._skip(pn)
            self._dhStep(dh)
        self._skip(n)
        messageKey = _chainKey(self.receiveChain, _CHAIN_MESSAGE)
        self.receiveChain = _chainKey(self.receiveChain, _CHAIN_NEXT)
        self.received += 1
        # An answer means the other side has the session: stop repeating the
        # X3DH fields.
        self.pending = None
        return self._open(messageKey, headerText, ciphertext)

    def copy(self):
        return fromMap(self.toMap())

    def _dhStep(self, theirs):
        self.previous = self.sent
        self.sent = 0
        self.received = 0
        self.theirRatchet = theirs
        self.rootKey, self.receiveChain = _rootStep(self.rootKey, _ecdh(self._myPrivate(), _pub(theirs)))
        self._newRatchetKey()
        self.rootKey, self.sendChain = _rootStep(self.rootKey, _ecdh(self._myPrivate(), _pub(theirs)))

    def _skip(self, until):
        if self.receiveChain is None:
            return
        if until - self.received > MAX_SKIP:
            raise CryptoError("That message claims too many messages were lost")
        while self.received < until:
            messageKey = _chainKey(self.receiveChain, _CHAIN_MESSAGE)
            self.receiveChain = _chainKey(self.receiveChain, _CHAIN_NEXT)
            self.skipped[codec.b64(self.theirRatchet) + ":" + str(self.received)] = codec.b64(messageKey)
            self.received += 1
        while len(self.skipped) > MAX_KEPT:
            del self.skipped[next(iter(self.skipped))]

    def _newRatchetKey(self):
        pair = KeyGenerator.ec(256)
        self.myRatchetPrivate = bytes(pair.getPrivateKey().getEncoded())
        self.myRatchetPublic = bytes(pair.getPublicKey().getEncoded())

    def _myPrivate(self):
        return PrivateKey.fromPkcs8(PublicKey.EC, self.myRatchetPrivate)

    def _seal(self, messageKey, headerText, plaintext):
        material = _derive(None, messageKey, _MESSAGE_INFO, 44)
        return bytes(Cipher.aesEncrypt(Cipher.AES_GCM, SecretKey("AES", material[0:32]), material[32:44],
                                       codec.concat(self.associated, codec.utf8(headerText)), plaintext))

    def _open(self, messageKey, headerText, ciphertext):
        material = _derive(None, messageKey, _MESSAGE_INFO, 44)
        return bytes(Cipher.aesDecrypt(Cipher.AES_GCM, SecretKey("AES", material[0:32]), material[32:44],
                                       codec.concat(self.associated, codec.utf8(headerText)), ciphertext))

    def toMap(self):
        out = {}
        for name, value in (("rk", self.rootKey), ("cks", self.sendChain), ("ckr", self.receiveChain),
                            ("dhsPriv", self.myRatchetPrivate), ("dhsPub", self.myRatchetPublic),
                            ("dhr", self.theirRatchet), ("ad", self.associated), ("theirs", self.theirIdentity)):
            if value is not None:
                out[name] = codec.b64(value)
        out["ns"] = self.sent
        out["nr"] = self.received
        out["pn"] = self.previous
        out["seen"] = self.ephemeralSeen
        if self.pending is not None:
            out["pending"] = dict(self.pending)
        out["skipped"] = dict(self.skipped)
        return out


def initiate(bundle):
    """Starts a session with the device ``bundle`` describes, which need not
    be online: the first message carries what it needs to answer."""
    theirIdentity = codec.unb64(bundle.identityKey())
    signedKey = codec.unb64(bundle.signedPreKey().publicKey())
    signature = codec.unb64(bundle.signedPreKey().signature())
    if (theirIdentity is None or signedKey is None or signature is None
            or not Signature.verify(Signature.SHA256_WITH_ECDSA, _pub(theirIdentity), signedKey, signature)):
        raise CryptoError("The signed prekey of " + bundle.username() + " is not signed by its identity key")
    oneTime = None if bundle.oneTimePreKey() is None else codec.unb64(bundle.oneTimePreKey().publicKey())
    ephemeral = KeyGenerator.ec(256)
    me = identity.privateKey()
    dh1 = _ecdh(me, _pub(signedKey))
    dh2 = _ecdh(ephemeral.getPrivateKey(), _pub(theirIdentity))
    dh3 = _ecdh(ephemeral.getPrivateKey(), _pub(signedKey))
    secret = _x3dh(dh1, dh2, dh3, None if oneTime is None else _ecdh(ephemeral.getPrivateKey(), _pub(oneTime)))
    session = Ratchet()
    session.theirIdentity = theirIdentity
    session.associated = codec.concat(identity.publicKey(), theirIdentity)
    session.theirRatchet = signedKey
    session._newRatchetKey()
    session.rootKey, session.sendChain = _rootStep(secret, _ecdh(session._myPrivate(), _pub(signedKey)))
    x3dh = {
        "ik": codec.b64(identity.publicKey()),
        "ek": codec.b64(ephemeral.getPublicKey().getEncoded()),
        "spk": bundle.signedPreKey().id(),
    }
    if oneTime is not None:
        x3dh["opk"] = bundle.oneTimePreKey().id()
    session.pending = x3dh
    return session


def starts(header):
    """Whether a message header starts a session (carries the X3DH fields)."""
    return header is not None and header.get("ek") is not None


def oneTimePreKey(header):
    return -1 if header is None or header.get("opk") is None else codec.num(header.get("opk"))


def ephemeral(header):
    return "" if header is None else codec.string(header.get("ek"))


def respond(header):
    """The session a message that starts one begins, from the receiving side."""
    theirIdentity = codec.unb64(header.get("ik"))
    theirEphemeral = codec.unb64(header.get("ek"))
    signed = identity.signedPreKey(codec.num(header.get("spk")))
    if theirIdentity is None or theirEphemeral is None or signed is None:
        raise CryptoError("That message names a signed prekey this device does not have")
    oneTime = None
    if header.get("opk") is not None:
        # Read, not removed: Sessions spends it once the message opened.
        oneTime = identity.preKey(codec.num(header.get("opk")))
        if oneTime is None:
            raise CryptoError("That message uses a one-time prekey that was already used")
    dh1 = _ecdh(signed, _pub(theirIdentity))
    dh2 = _ecdh(identity.privateKey(), _pub(theirEphemeral))
    dh3 = _ecdh(signed, _pub(theirEphemeral))
    secret = _x3dh(dh1, dh2, dh3, None if oneTime is None else _ecdh(oneTime, _pub(theirEphemeral)))
    session = Ratchet()
    session.theirIdentity = theirIdentity
    session.associated = codec.concat(theirIdentity, identity.publicKey())
    session.rootKey = secret
    session.myRatchetPrivate = bytes(signed.getEncoded())
    session.myRatchetPublic = identity.signedPreKeyPublic()
    session.ephemeralSeen = codec.b64(theirEphemeral)
    return session


def fromMap(stored):
    session = Ratchet()
    session.rootKey = codec.unb64(stored.get("rk"))
    session.sendChain = codec.unb64(stored.get("cks"))
    session.receiveChain = codec.unb64(stored.get("ckr"))
    session.myRatchetPrivate = codec.unb64(stored.get("dhsPriv"))
    session.myRatchetPublic = codec.unb64(stored.get("dhsPub"))
    session.theirRatchet = codec.unb64(stored.get("dhr"))
    session.associated = codec.unb64(stored.get("ad"))
    session.theirIdentity = codec.unb64(stored.get("theirs"))
    session.sent = codec.num(stored.get("ns"))
    session.received = codec.num(stored.get("nr"))
    session.previous = codec.num(stored.get("pn"))
    session.ephemeralSeen = codec.string(stored.get("seen"))
    pending = stored.get("pending")
    if isinstance(pending, dict):
        session.pending = dict(pending)
    skipped = stored.get("skipped")
    if isinstance(skipped, dict):
        for name, value in skipped.items():
            session.skipped[name] = codec.string(value)
    return session
