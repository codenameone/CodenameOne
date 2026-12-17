"""This device's identity: the key pair that names it, the signed prekey that
proves the identity vouches for it, and the one-time prekeys other devices
spend to start a conversation while this one is offline."""
import time

from java.com.codename1.security import KeyGenerator, PrivateKey, PublicKey, Signature
from java.com.codenameone.examples.parley.api import (DeviceRegistrationDto, PreKeyDto, PreKeyUploadDto,
                                                      SignedPreKeyDto)

from parley.crypto import codec, vault

BATCH = 50
LOW = 15
_DOCUMENT = "identity"


class _State:
    state = None


_s = _State()


def _now():
    return int(time.time() * 1000)


def load():
    """Reads the identity from the vault, making one the first time."""
    _s.state = vault.get(_DOCUMENT)
    if _s.state is None or codec.unb64(_s.state.get("idPriv")) is None:
        identity = KeyGenerator.ec(256)
        _s.state = {
            "idPriv": codec.b64(identity.getPrivateKey().getEncoded()),
            "idPub": codec.b64(identity.getPublicKey().getEncoded()),
            "nextPreKey": 1,
            "preKeys": {},
        }
        rotateSignedPreKey()


def loaded():
    return _s.state is not None


def forget():
    _s.state = None


def deviceId():
    return "" if _s.state is None else codec.string(_s.state.get("device"))


def owner():
    """The identity's public key: what a device record is bound to."""
    return "" if _s.state is None else codec.string(_s.state.get("idPub"))


def registered(device, forOwner=None):
    """Remembers the id the server gave this device, if the identity is still
    the one that was registered."""
    if forOwner is None:
        forOwner = owner()
    if _s.state is None or forOwner != owner():
        return
    _s.state["device"] = device
    _save()


def publicKey():
    return codec.unb64(_s.state.get("idPub"))


def privateKey():
    return PrivateKey.fromPkcs8(PublicKey.EC, codec.unb64(_s.state.get("idPriv")))


def signedPreKey(keyId):
    if codec.num(_s.state.get("spkId")) == keyId:
        return PrivateKey.fromPkcs8(PublicKey.EC, codec.unb64(_s.state.get("spkPriv")))
    # The one before stays usable for a while, for messages that were
    # already on their way when it was replaced.
    if codec.num(_s.state.get("oldSpkId")) == keyId and codec.unb64(_s.state.get("oldSpkPriv")) is not None:
        return PrivateKey.fromPkcs8(PublicKey.EC, codec.unb64(_s.state.get("oldSpkPriv")))
    return None


def signedPreKeyPublic():
    return codec.unb64(_s.state.get("spkPub"))


def preKey(keyId):
    private = _s.state["preKeys"].get(str(keyId))
    return None if private is None else PrivateKey.fromPkcs8(PublicKey.EC, codec.unb64(private))


def consumePreKey(keyId):
    keys = _s.state["preKeys"]
    if keyId >= 0 and keys.pop(str(keyId), None) is not None:
        _save()


def registration(name, platform):
    """What the server needs to register this device."""
    oneTime = _newPreKeys(BATCH)
    _save()
    return DeviceRegistrationDto(name, platform, codec.b64(publicKey()), _signed(), oneTime)


def topUp():
    """A fresh batch of one-time prekeys, for the server's stock."""
    oneTime = _newPreKeys(BATCH)
    _save()
    return PreKeyUploadDto(_signed(), oneTime)


def rotateSignedPreKey():
    if _s.state.get("spkPriv") is not None:
        _s.state["oldSpkId"] = _s.state.get("spkId")
        _s.state["oldSpkPriv"] = _s.state.get("spkPriv")
    pair = KeyGenerator.ec(256)
    keyId = codec.num(_s.state.get("spkId")) + 1
    public = bytes(pair.getPublicKey().getEncoded())
    _s.state["spkId"] = keyId
    _s.state["spkPriv"] = codec.b64(pair.getPrivateKey().getEncoded())
    _s.state["spkPub"] = codec.b64(public)
    _s.state["spkSig"] = codec.b64(Signature.sign(Signature.SHA256_WITH_ECDSA, privateKey(), public))
    _s.state["spkAt"] = _now()
    _s.state["spkPending"] = True
    _save()


def signedOnly():
    return PreKeyUploadDto(_signed(), [])


def signedPreKeyPending():
    return _s.state is not None and _s.state.get("spkPending") is True


def signedPreKeyUploaded(keyId):
    if _s.state is not None and codec.num(_s.state.get("spkId")) == keyId:
        _s.state.pop("spkPending", None)
        _save()


def signedPreKeyAge():
    return _now() - codec.num(_s.state.get("spkAt"))


def _signed():
    return SignedPreKeyDto(codec.num(_s.state.get("spkId")), codec.string(_s.state.get("spkPub")),
                           codec.string(_s.state.get("spkSig")))


def _newPreKeys(count):
    keys = _s.state["preKeys"]
    following = codec.num(_s.state.get("nextPreKey"))
    out = []
    for _ in range(count):
        pair = KeyGenerator.ec(256)
        keyId = following
        following += 1
        keys[str(keyId)] = codec.b64(pair.getPrivateKey().getEncoded())
        out.append(PreKeyDto(keyId, codec.b64(pair.getPublicKey().getEncoded())))
    _s.state["nextPreKey"] = following
    return out


def _save():
    vault.put(_DOCUMENT, _s.state)
