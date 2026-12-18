"""Where the keys and the sessions are kept: one sealed document per name,
under a key held in the platform's keystore. A document is written twice (a
side file first), so a write cut short never rolls a ratchet back."""
from java.com.codename1.io import Storage, Util
from java.com.codename1.security import Cipher, Hmac, SecretKey, SecureRandom, SecureStorage

from parley.crypto import codec

_SIDE = ".new"


class WriteFailed(Exception):
    """A document that could not be saved. Not a RuntimeError: what opens a
    message catches those, and a failed write must not read as a bad message."""


class _State:
    prefix = None
    key = None


_s = _State()


def open(owner):
    """Opens the vault of ``owner`` (a server and a username): finds its key
    in the keystore, or makes one."""
    _s.prefix = "pv-" + _tag(owner) + "-"
    # Named by the tag too: an owner is a server address and a username,
    # longer than the 80 characters a desktop keystore name may be.
    account = "parley.vault." + _tag(owner)
    keystore = SecureStorage.getInstance()
    raw = codec.unb64(keystore.get(account))
    if raw is None or len(raw) != 32:
        raw = codec.unb64(Storage.getInstance().readObject(_s.prefix + "key"))
    if raw is None or len(raw) != 32:
        raw = bytes(SecureRandom.bytes(32))
        if not keystore.set(account, codec.b64(raw)):
            # A platform with no keystore (a browser profile, some
            # desktops) keeps the key beside the data. The files are
            # then only as private as the device's own storage.
            Storage.getInstance().writeObject(_s.prefix + "key", codec.b64(raw))
    _s.key = SecretKey("AES", raw)


def _tag(owner):
    return codec.b64(Hmac.sha256(codec.utf8("parley"), codec.utf8(owner)))[:16].replace("/", "_").replace("+", "-")


def isOpen():
    return _s.key is not None


def destroy(owner):
    """Erases the vault of ``owner``: its documents and its key."""
    if _s.prefix is not None:
        names = Storage.getInstance().listEntries()
        for name in (names if names is not None else []):
            if name.startswith(_s.prefix):
                Storage.getInstance().deleteStorageFile(name)
    SecureStorage.getInstance().remove("parley.vault." + _tag(owner))
    close()


def close():
    _s.key = None
    _s.prefix = None


def put(name, document):
    if _s.key is None:
        return
    # A side file left by an earlier put that was cut off is the only
    # current copy. It is promoted over the stale main file before it is
    # overwritten, so a crash in the write below falls back to it rather
    # than to the older state, which would roll a ratchet back.
    pending = _read(_s.prefix + name + _SIDE, name)
    if pending is not None:
        _seal(_s.prefix + name, name, pending)
    _seal(_s.prefix + name + _SIDE, name, document)
    _seal(_s.prefix + name, name, document)
    Storage.getInstance().deleteStorageFile(_s.prefix + name + _SIDE)


def _seal(file, name, document):
    nonce = bytes(SecureRandom.bytes(12))
    sealed = bytes(Cipher.aesEncrypt(Cipher.AES_GCM, _s.key, nonce, codec.utf8(name),
                                     codec.utf8(codec.dumps(document))))
    out = None
    try:
        out = Storage.getInstance().createOutputStream(file)
        out.write(nonce)
        out.write(sealed)
        out.close()
        out = None
    except OSError as failed:
        raise WriteFailed("Could not save " + name + ": " + str(failed))
    finally:
        Util.cleanup(out)


def get(name):
    if _s.key is None:
        return None
    side = _read(_s.prefix + name + _SIDE, name)
    return side if side is not None else _read(_s.prefix + name, name)


def _read(file, name):
    if not Storage.getInstance().exists(file):
        return None
    stream = None
    try:
        stream = Storage.getInstance().createInputStream(file)
        everything = bytes(Util.readInputStream(stream))
        if len(everything) < 28:
            return None
        plain = Cipher.aesDecrypt(Cipher.AES_GCM, _s.key, everything[0:12], codec.utf8(name),
                                  everything[12:])
        return codec.parse(codec.text(plain))
    except Exception:
        return None
    finally:
        Util.cleanup(stream)


def remove(name):
    if _s.prefix is not None:
        Storage.getInstance().deleteStorageFile(_s.prefix + name)
        Storage.getInstance().deleteStorageFile(_s.prefix + name + _SIDE)
