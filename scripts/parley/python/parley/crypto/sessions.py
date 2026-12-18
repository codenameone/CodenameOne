"""The sessions this device has, one per other device, kept in the vault and
cached while the app runs. Opening a message is done on a copy, so a message
that fails to open (or is replayed) never moves a session."""
from java.com.codename1.security import Hash

from parley.crypto import codec, identity, ratchet, vault
from parley.crypto.codec import CryptoError

_cache = {}


def clear():
    _cache.clear()


def has(username, device):
    return _current(username, device) is not None


def start(bundle):
    """Starts a session with the device a prekey bundle describes."""
    session = ratchet.initiate(bundle)
    _keep(bundle.username(), bundle.deviceId(), session, _current(bundle.username(), bundle.deviceId()))


def encrypt(username, device, plaintext, context):
    """Seals ``plaintext`` for one device; answers the header and ciphertext."""
    session = _current(username, device)
    if session is None:
        raise CryptoError("No session with " + username + "/" + device)
    out = session.encrypt(plaintext, context)
    try:
        vault.put(_name("s", username, device), session.toMap())
    except vault.WriteFailed:
        # The cached session moved on and the stored one did not: drop
        # the cache, so the next use starts from what is on disk.
        _cache.pop(_name("s", username, device), None)
        raise
    return out


def decrypt(username, device, headerText, ciphertext, context, journal):
    """Opens a message from one device. ``journal(plaintext)`` is told the
    plaintext before the session is saved, so a message is never lost between
    being opened and being kept."""
    header = codec.parse(headerText)
    if header is None:
        raise CryptoError("That message has no header")
    # Checked before anything is opened: the header is authenticated, so
    # a message the server moved to another chat fails here, and fails
    # without spending its key, so it still opens where it belongs.
    named = header.get("c")
    if not isinstance(named, str) or named != context:
        raise CryptoError("That message belongs to another conversation")
    current = _current(username, device)
    previous = _load(_name("p", username, device))
    starting = ratchet.ephemeral(header)
    fresh = (ratchet.starts(header) and (current is None or starting != current.startedBy())
             and (previous is None or starting != previous.startedBy()))
    last = None
    if not fresh:
        if current is not None:
            try:
                trial = current.copy()
                plain = trial.decrypt(header, headerText, ciphertext)
                journal(plain)
                _keep(username, device, trial, None)
                return plain
            except RuntimeError as failed:
                last = failed
        if previous is not None:
            try:
                trial = previous.copy()
                plain = trial.decrypt(header, headerText, ciphertext)
                journal(plain)
                vault.put(_name("p", username, device), trial.toMap())
                return plain
            except RuntimeError as failed:
                last = failed
    if ratchet.starts(header):
        started = ratchet.respond(header)
        plain = started.decrypt(header, headerText, ciphertext)
        journal(plain)
        _keep(username, device, started, current)
        # Only now, with the message authenticated and the session it
        # opened saved, is the one-time prekey it named spent. Before
        # that, a tampered first message or a crash would have burned it
        # and every honest retry would name a key that is gone.
        identity.consumePreKey(ratchet.oneTimePreKey(header))
        return plain
    if last is not None:
        raise last
    raise CryptoError("No session with " + username + "/" + device)


def identityOf(username, device):
    """The identity key of the device, as the session saw it; None without one."""
    session = _current(username, device)
    return None if session is None else session.theirIdentity


def forget(username, device):
    _cache.pop(_name("s", username, device), None)
    vault.remove(_name("s", username, device))
    vault.remove(_name("p", username, device))


def _current(username, device):
    name = _name("s", username, device)
    out = _cache.get(name)
    if out is None:
        out = _load(name)
        if out is not None:
            _cache[name] = out
    return out


def _keep(username, device, now, before):
    name = _name("s", username, device)
    vault.put(name, now.toMap())
    _cache[name] = now
    if before is not None:
        vault.put(_name("p", username, device), before.toMap())


def _load(name):
    stored = vault.get(name)
    return None if stored is None else ratchet.fromMap(stored)


def _name(kind, username, device):
    digest = codec.b64(Hash.sha256(codec.utf8(username + "/" + device)))
    return kind + "-" + digest[:22].replace("/", "_").replace("+", "-")
