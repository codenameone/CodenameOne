"""The app key: 32 random bytes that seal the stored tokens (SealedStorage)
and the device's signing key (DeviceKey).

Where it lives decides what opening the app takes:

- with nothing set up, in the platform's secure storage, opened without
  asking (``openPlain``);
- with a biometric, in a keystore entry the platform releases only after a
  fingerprint or a face;
- with a PIN, in a vault the PIN opens (PBKDF2, peppered from the OS
  store). PIN_ATTEMPTS wrong tries in a row erase every key.

Locking forgets the key, so nothing sealed can be read until it is opened
again.
"""
from java.com.codename1.io import Preferences
from java.com.codename1.security import BiometricError, BiometricException, SecureRandom, SecureStorage
from java.com.codename1.security.vault import (KdfProfile, UnlockPolicy, Vault, VaultError, VaultException,
                                               VaultOptions)
from java.com.codename1.util import AsyncResource, Base64

from bastion.security import devicekey, lock

MIN_PIN = 6
MAX_PIN = 12
PIN_ATTEMPTS = 5
_PLAIN_ACCOUNT = "bastion.keys.plain"
_BIO_ACCOUNT = "bastion.keys.biometric"
_PEPPER_ACCOUNT = "bastion.keys.pepper"
_MADE = "bastion.keys.made"
_BIO_ON = "bastion.keys.biometricOn"
_PIN_ON = "bastion.keys.pinOn"
_FAILURES = "bastion.keys.pinFailures"
_OWNER = "bastion.keys.owner"
_VAULT_STALE = "bastion.keys.vaultStale"
_VAULT = "bastion-pin"
_SECRET = "app-key"


class _State:
    key = None
    storage = None


_s = _State()


def storage():
    return _s.storage if _s.storage is not None else SecureStorage.getInstance()


def current():
    return _s.key


def exists():
    return Preferences.get(_MADE, False)


def isOpen():
    return _s.key is not None


def biometricEnabled():
    return Preferences.get(_BIO_ON, False)


def pinEnabled():
    return Preferences.get(_PIN_ON, False)


def protectedByUser():
    return biometricEnabled() or pinEnabled()


def pinFailures():
    # In secure storage, not the preferences: wiping the preferences must
    # not give an attacker a fresh set of tries.
    stored = storage().get(_FAILURES)
    if stored is None:
        return 0
    try:
        return int(stored)
    except ValueError:
        return PIN_ATTEMPTS - 1


def _setPinFailures(failures):
    storage().set(_FAILURES, str(failures))


def _clearPinFailures():
    storage().remove(_FAILURES)
    Preferences.delete(_FAILURES)


def lockKey():
    """Forgets the key until it is opened again."""
    _s.key = None


def signedIn():
    """A sign-in from the sign-in screen: the key that was there is used if
    it opens without asking, else a new one is made."""
    if _s.key is not None or lock.isLocked():
        return
    if exists() and not protectedByUser() and openPlain():
        return
    startOver()


def claim(username):
    """Marks the keys as ``username``'s. True when they belonged to someone
    else: they are made new, and the caller seals the tokens again."""
    if username is None:
        return False
    owner = Preferences.get(_OWNER, "")
    deviceOwner = devicekey.owner()
    foreign = (len(owner) > 0 and owner != username) or (deviceOwner is not None and deviceOwner != username)
    if foreign:
        startOver()
    Preferences.set(_OWNER, username)
    return foreign


def openPlain():
    if protectedByUser():
        return False
    stored = _decode(storage().get(_PLAIN_ACCOUNT))
    if stored is None:
        return False
    _s.key = stored
    return True


def startOver():
    wipe()
    _s.key = SecureRandom.bytes(32)
    storage().set(_PLAIN_ACCOUNT, _encode(_s.key))
    Preferences.set(_MADE, True)


def wipe():
    """Erases every key: the app key in each of its homes, the PIN vault and
    the device key. What was sealed under them can never be read again."""
    lockKey()
    store = storage()
    store.remove(_PLAIN_ACCOUNT)
    store.remove(_PEPPER_ACCOUNT)
    store.remove(None, _BIO_ACCOUNT)
    for name in (_MADE, _BIO_ON, _PIN_ON, _OWNER):
        Preferences.delete(name)
    _clearPinFailures()
    devicekey.forget()
    out = AsyncResource()
    vault = Vault.named(_VAULT)
    if vault is None or (not vault.isEnrolled() and not Preferences.get(_VAULT_STALE, False)):
        Preferences.delete(_VAULT_STALE)
        out.complete(True)
        return out
    # Marked first: a vault whose destruction did not finish is tried again.
    Preferences.set(_VAULT_STALE, True)

    def gone(ignored):
        Preferences.delete(_VAULT_STALE)
        out.complete(True)

    vault.destroyLocalData().ready(gone).except_(lambda err: out.complete(False))
    return out


def enableBiometric(reason, done, failed):
    if _s.key is None:
        failed("Unlock first.")
        return

    def stored(ok):
        if ok:
            Preferences.set(_BIO_ON, True)
            storage().remove(_PLAIN_ACCOUNT)
            done()
        else:
            failed("This device could not keep a biometric-bound key.")

    def refused(err):
        failed("This device has no biometric-bound key store." if _unavailable(err)
               else "Biometric setup was cancelled.")

    storage().set(reason, _BIO_ACCOUNT, _encode(_s.key)).ready(stored).except_(refused)


def disableBiometric():
    if not biometricEnabled():
        return
    storage().remove(None, _BIO_ACCOUNT)
    Preferences.delete(_BIO_ON)
    _restorePlainIfUnprotected()


def unlockWithBiometric(reason, done, failed):
    """``failed`` gets True when the biometric key is gone for good (the
    enrolled fingers changed) and another way in is needed."""
    if not biometricEnabled():
        failed(True)
        return

    def got(stored):
        opened = _decode(stored)
        if opened is None:
            failed(False)
            return
        _s.key = opened
        done()

    def refused(err):
        gone = isinstance(err, BiometricException) and err.getError() == BiometricError.KEY_REVOKED
        if gone:
            Preferences.delete(_BIO_ON)
            storage().remove(None, _BIO_ACCOUNT)
            _restorePlainIfUnprotected()
        failed(gone)

    storage().get(reason, _BIO_ACCOUNT).ready(got).except_(refused)


def validPin(pin):
    """6 to 12 digits that are not one digit repeated or a simple run."""
    if pin is None or len(pin) < MIN_PIN or len(pin) > MAX_PIN:
        return False
    same = up = down = True
    for at, c in enumerate(pin):
        if c < "0" or c > "9":
            return False
        if at > 0:
            step = ord(c) - ord(pin[at - 1])
            same = same and step == 0
            up = up and step == 1
            down = down and step == -1
    return not same and not up and not down


def setPin(pin, done, failed):
    if _s.key is None:
        failed("Unlock first.")
        return
    if not validPin(pin):
        failed("Choose 6 to 12 digits that are not a simple run.")
        return
    vault = Vault.named(_VAULT)
    secret = list(_encode(_s.key))

    def enroll():
        pepper = _encode(SecureRandom.bytes(32))
        if not storage().set(_PEPPER_ACCOUNT, pepper):
            failed("This device has no secure storage for the PIN.")
            return

        def stored(ignored):
            vault.lock()
            Preferences.set(_PIN_ON, True)
            _clearPinFailures()
            storage().remove(_PLAIN_ACCOUNT)
            done()

        def enrolled(ignored):
            vault.putSecret(_SECRET, secret).ready(stored).except_(
                lambda err: failed("The PIN could not be saved."))

        (vault.enroll(_pinSecret(pin, pepper),
                      VaultOptions().kdf(KdfProfile.current()).policy(UnlockPolicy.SESSION_ONLY))
         .ready(enrolled).except_(lambda err: failed("The PIN could not be saved.")))

    if vault.isEnrolled():
        vault.destroyLocalData().ready(lambda gone: enroll()).except_(
            lambda err: failed("The old PIN could not be removed."))
    else:
        enroll()


def removePin(done, failed):
    if not pinEnabled():
        done()
        return

    def gone(ignored):
        storage().remove(_PEPPER_ACCOUNT)
        Preferences.delete(_PIN_ON)
        _clearPinFailures()
        _restorePlainIfUnprotected()
        done()

    Vault.named(_VAULT).destroyLocalData().ready(gone).except_(
        lambda err: failed("The PIN could not be removed."))


class PinResult:
    """What became of a PIN: override the outcomes a screen cares about."""

    def unlocked(self):
        pass

    def wrong(self, left):
        pass

    def wiped(self):
        pass

    def failed(self, why):
        pass


def unlockWithPin(pin, result):
    if not pinEnabled():
        result.failed("No PIN is set on this device.")
        return
    pepper = storage().get(_PEPPER_ACCOUNT)
    if pepper is None:
        wipe().ready(lambda done: result.wiped())
        return
    vault = Vault.named(_VAULT)

    def opened(ok):
        def got(chars):
            vault.lock()
            key = None if chars is None else _decode("".join(chars))
            if key is None:
                result.failed("The PIN vault is damaged.")
                return
            _clearPinFailures()
            _s.key = key
            result.unlocked()

        def unreadable(err):
            vault.lock()
            result.failed("The PIN vault could not be read.")

        vault.getSecret(_SECRET).ready(got).except_(unreadable)

    def refused(err):
        if isinstance(err, VaultException) and err.getError() == VaultError.AUTHENTICATION_FAILED:
            failures = pinFailures() + 1
            if failures >= PIN_ATTEMPTS:
                wipe().ready(lambda done: result.wiped())
            else:
                _setPinFailures(failures)
                result.wrong(PIN_ATTEMPTS - failures)
        else:
            result.failed("The PIN vault could not be read.")

    vault.unlockWithPassword(_pinSecret(pin, pepper)).ready(opened).except_(refused)


def _pinSecret(pin, pepper):
    return list(pin + ":" + pepper)


def _restorePlainIfUnprotected():
    if not protectedByUser() and _s.key is not None:
        storage().set(_PLAIN_ACCOUNT, _encode(_s.key))


def _unavailable(err):
    return isinstance(err, BiometricException) and err.getError() == BiometricError.NOT_AVAILABLE


def _encode(data):
    return Base64.encodeUrlSafe(data)


def _decode(stored):
    if stored is None:
        return None
    data = Base64.decodeUrlSafe(stored)
    return data if data is not None and len(data) == 32 else None

