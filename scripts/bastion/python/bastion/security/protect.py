"""What keeps the screen and the clipboard from giving anything away:
screenshots blocked on sensitive screens, touches through overlays dropped,
and a copied account number wiped from the clipboard after a minute -- even
when the app was closed in between, as long as the clipboard still holds
what Bastion put there.
"""
from java.com.codename1.io import Preferences
from java.com.codename1.security import DeviceIntegrity, Hmac, SecureRandom, TapjackingPolicy
from java.com.codename1.security.shield import ShieldSignal, ShieldSignals
from java.com.codename1.ui import CN, ClipboardContent, Display
from java.com.codename1.util import Base64
from java.java.lang import System

from bastion import appconfig
from bastion.security import keys

KEEP = 0
CLEAR = 1
FORGET = 2
_LEFT = "bastion.clipboard.left"
_KEY_ACCOUNT = "bastion.clipboard.key"

_secure = [False]


def install():
    DeviceIntegrity.setTapjackingProtection(TapjackingPolicy.BLOCK)
    if DeviceIntegrity.isHideOverlayWindowsSupported():
        DeviceIntegrity.setHideOverlayWindows(True)
    DeviceIntegrity.addTapjackingListener(
        lambda evt: ShieldSignals.add(ShieldSignal.TAPJACK, 2, "a touch through an overlay was blocked"))
    CN.callSerially(checkLeftover)


def screen(sensitive):
    if sensitive != _secure[0]:
        _secure[0] = sensitive
        DeviceIntegrity.setSecureScreen(sensitive)
    if len(Preferences.get(_LEFT, "")) > 0:
        CN.callSerially(checkLeftover)


def isSecureScreen():
    return _secure[0]


def copy(text):
    """Copies a secret. The platform is asked to keep it out of history and
    clear it; where it cannot, a digest of it is noted, and the clipboard is
    cleared later only if it still holds the same text."""
    content = (ClipboardContent().setData(ClipboardContent.MIME_TEXT, text)
               .setSensitive(True).setClearAfter(appconfig.CLIPBOARD_CLEAR_MILLIS))
    Display.getInstance().copyToClipboard(content)
    if _isIos():
        return
    key = digestKey()
    if key is None:
        return
    due = System.currentTimeMillis() + appconfig.CLIPBOARD_CLEAR_MILLIS
    Preferences.set(_LEFT, str(due) + ":" + digest(key, text))
    CN.setTimeout(appconfig.CLIPBOARD_CLEAR_MILLIS + 1000, checkLeftover)


def resumed():
    CN.callSerially(checkLeftover)


def paused():
    pass


def checkLeftover():
    left = Preferences.get(_LEFT, "")
    if len(left) == 0:
        return
    if _isIos():
        Preferences.delete(_LEFT)
        return
    if not due(left, System.currentTimeMillis()):
        return
    key = digestKey()
    now = _clipText()
    verdict = FORGET if key is None else decide(left, None if now is None else digest(key, now))
    if verdict == CLEAR:
        Display.getInstance().copyToClipboard("")
    if verdict != KEEP:
        Preferences.delete(_LEFT)


def due(left, now):
    colon = left.find(":")
    if colon <= 0:
        return True
    try:
        return now >= int(left[:colon])
    except ValueError:
        return True


def decide(left, nowDigest):
    if nowDigest is None:
        return KEEP
    stored = left[left.find(":") + 1:]
    return CLEAR if stored == nowDigest else FORGET


def _clipText():
    now = Display.getInstance().getPasteDataFromClipboard()
    if isinstance(now, ClipboardContent):
        return now.getText(ClipboardContent.MIME_TEXT)
    return now if isinstance(now, str) else None


def digestKey():
    stored = keys.storage().get(_KEY_ACCOUNT)
    if stored is not None and len(stored) > 0:
        return Base64.decode(stored.encode("utf-8"))
    made = SecureRandom.bytes(32)
    return made if keys.storage().set(_KEY_ACCOUNT, Base64.encodeNoNewline(made)) else None


def digest(key, text):
    return Base64.encodeUrlSafe(Hmac.sha256(key, text.encode("utf-8")))


def _isIos():
    return CN.getPlatformName() == "ios"
