"""Secure storage whose values are sealed, again, under the app key (Keys).

The platform's secure storage keeps a value from other apps; sealing it under
a key that exists only while Bastion is unlocked keeps it from this app's own
files too. The stored tokens are useless to whoever copies them off a locked
device, and a value sealed under another key -- the device changed hands,
the keys were wiped -- reads as absent, never as garbage.
"""
from java.com.codename1.security import SecureStorage
from java.com.codename1.security.vault import AssociatedData, SecureEnvelope
from java.com.codename1.util import Base64

from bastion.security import keys


def _aad(account):
    return AssociatedData.of("bastion", "session", account, "oidc-tokens")


class SealedStorage(SecureStorage):
    def __init__(self, inner):
        super().__init__()
        self.inner = inner

    def set(self, *args):
        if len(args) != 2:
            return self.inner.set(*args)
        account, value = args
        key = keys.current()
        if key is None:
            return False
        sealed = SecureEnvelope.seal(key, "app-key", 1, _aad(account), value.encode("utf-8"))
        return self.inner.set(account, Base64.encodeUrlSafe(sealed))

    def get(self, *args):
        if len(args) != 1:
            return self.inner.get(*args)
        account = args[0]
        key = keys.current()
        stored = self.inner.get(account)
        if key is None or stored is None:
            return None
        try:
            opened = SecureEnvelope.parse(Base64.decodeUrlSafe(stored)).open(key, _aad(account))
            return bytes(opened).decode("utf-8")
        except Exception:
            # Sealed under another key: nothing this device can read now.
            self.inner.remove(account)
            return None

    def remove(self, *args):
        return self.inner.remove(*args)

    def entryState(self, account):
        return self.inner.entryState(account)

    def protection(self):
        return self.inner.protection()
