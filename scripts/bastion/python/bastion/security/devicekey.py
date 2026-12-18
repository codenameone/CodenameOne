"""The device's signing key: a P-256 key made on the phone, whose public half
the server keeps and whose private half never leaves the device. It signs
every request that moves value (RequestSigner).

The private key is stored sealed under the app key, bound to the account it
was registered for, so it can be used only while the app is unlocked and
only by that account.
"""
from java.com.codename1.io import Preferences
from java.com.codename1.security import DeviceIntegrity, KeyGenerator, PrivateKey, PublicKey
from java.com.codename1.security.vault import AssociatedData, SecureEnvelope
from java.com.codename1.ui import CN
from java.com.codename1.util import Base64
from java.com.codenameone.examples.bastion.api import DeviceRegistrationDto, DeviceRevokeDto

from bastion.net import api, net, session
from bastion.security import keys, lock, requestsigner
from bastion.ui import lang

_SEALED_KEY = "bastion.device.sealed"
_ID_KEY = "bastion.device.id"
_OWNER_KEY = "bastion.device.owner"
# A key the server registered for a session that had ended by the time it
# answered: revoked at the next chance, so no key is left that nothing holds.
_ORPHAN_KEY = "bastion.device.orphan"

_cached = [None]


def _pref(name):
    value = Preferences.get(name, "")
    return None if len(value) == 0 else value


def deviceId():
    return _pref(_ID_KEY)


def owner():
    return _pref(_OWNER_KEY)


def ownedBy(username):
    who = owner()
    return who is not None and who == username


def privateKey():
    if lock.isLocked():
        return None
    if _cached[0] is not None:
        return _cached[0]
    sealed = Preferences.get(_SEALED_KEY, "")
    who = owner()
    wrap = keys.current()
    if len(sealed) == 0 or who is None or wrap is None:
        return None
    try:
        opened = SecureEnvelope.parse(Base64.decodeUrlSafe(sealed)).open(wrap, _aad(who))
        _cached[0] = PrivateKey.fromPkcs8(PublicKey.EC, opened)
        return _cached[0]
    except Exception:
        # Tampered with, or sealed under keys that are gone.
        forget()
        return None


def dropFromMemory():
    _cached[0] = None


def forget():
    _cached[0] = None
    for name in (_SEALED_KEY, _ID_KEY, _OWNER_KEY):
        Preferences.delete(name)


def register(who, password, done, failed):
    """Makes a key and registers it. The password is asked again: a stolen
    session alone must not be able to add a device that can pay."""
    pair = KeyGenerator.ec(256)
    key = pair.getPrivateKey()
    publicKey = Base64.encodeUrlSafe(pair.getPublicKey().getEncoded())
    rooted = DeviceIntegrity.isDeviceCompromised()
    if DeviceIntegrity.isAttestationSupported():
        (DeviceIntegrity.requestIntegrityToken(publicKey)
         .ready(lambda token: _send(who, password, key, publicKey, rooted, token, done, failed))
         .except_(lambda err: _send(who, password, key, publicKey, rooted, None, done, failed)))
        return
    _send(who, password, key, publicKey, rooted, None, done, failed)


def _send(who, password, key, publicKey, rooted, token, done, failed):
    request = DeviceRegistrationDto(publicKey, CN.getPlatformName(), rooted, token is not None,
                                    token, password)
    epoch = session.epoch()

    def answered(response):
        device = None
        if response is not None and response.getResponseCode() == 200:
            device = response.getResponseData()
        if device is None or epoch == session.epoch():
            net.to(lambda registered: _keep(who, key, registered, done, failed), failed)(response)
            return
        Preferences.set(_ORPHAN_KEY, device.id())

    api.banking().registerDevice(request, answered)


def _keep(who, key, device, done, failed):
    wrap = keys.current()
    if wrap is None or who != session.username():
        Preferences.set(_ORPHAN_KEY, device.id())
        revokeOrphan()
        failed(0, lang.tr("Unlock Bastion first."))
        return
    sealed = SecureEnvelope.seal(wrap, "device-key", 1, _aad(who), key.getEncoded())
    Preferences.set(_SEALED_KEY, Base64.encodeUrlSafe(sealed))
    Preferences.set(_ID_KEY, device.id())
    Preferences.set(_OWNER_KEY, who)
    _cached[0] = key
    done(device)


def orphan():
    return _pref(_ORPHAN_KEY)


def revokeOrphan():
    ident = orphan()
    if ident is None or session.user() is None:
        return
    request = DeviceRevokeDto(None)
    signature = requestsigner.sign("POST", "/api/devices/" + ident + "/revoke", None, request)
    if signature is None:
        return

    def gone(device):
        if ident == orphan():
            Preferences.delete(_ORPHAN_KEY)

    def refused(status, message):
        if status == 404 and ident == orphan():
            Preferences.delete(_ORPHAN_KEY)

    api.banking().revokeDevice(ident, signature, request, net.to(gone, refused))


def _aad(who):
    return AssociatedData.of("bastion", "device", who, "request-signing")
