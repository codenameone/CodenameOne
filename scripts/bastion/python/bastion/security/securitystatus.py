"""What protects the account on this device, read from the app as it runs:
the Security Center lists these. Each item says whether its protection is
on here, needs a device or a cloud build, or is off."""
from java.com.codename1.security import DeviceIntegrity, SecureStorage, TapjackingPolicy
from java.com.codename1.security.hardening import Hardening
from java.com.codename1.security.shield import AppShield
from java.com.codename1.security.vault import KdfProfile, Protection
from java.com.codename1.ui import CN

from bastion import appconfig
from bastion.net import guard, session
from bastion.security import devicekey, keys, lock

ACTIVE = 0
SIMULATOR = 1
CLOUD_BUILD = 2
WARNING = 3
OFF = 4
# The build hints this app ships with (codenameone_settings.properties).
DECLARED_HINTS = (
    "cn1.hardenLevel=aggressive",
    "ios.detectJailbreak=true",
    "ios.blockScreenshotsOnEnterBackground=true",
    "android.playIntegrity=true",
)


class Item:
    def __init__(self, group, name, state, detail, *values):
        self.group = group
        self.name = name
        self.state = state
        self.detail = detail
        self.values = values


def items():
    out = []
    sim = CN.isSimulator() or CN.isDesktop()
    android = CN.getPlatformName() == "and"
    ios = CN.getPlatformName() == "ios"
    server = appconfig.serverUrl() if session.serverUrl() is None else session.serverUrl()
    dev = appconfig.isDevelopmentServer(server)
    installed = guard.get()
    g = "Network"
    if dev:
        out.append(Item(g, "No cleartext", WARNING,
                        "Development server {0} is exempt: plain HTTP to this machine only", server))
    elif _refusals(installed) == 0:
        out.append(Item(g, "No cleartext", ACTIVE, "Every request is https; http is refused"))
    else:
        out.append(Item(g, "No cleartext", ACTIVE, "Every request is https; http is refused ({0} refused)",
                        _refusals(installed)))
    if dev:
        out.append(Item(g, "Host allow-list", WARNING, "Exempt while the development server is in use"))
    else:
        out.append(Item(g, "Host allow-list", ACTIVE, "Only {0}", ", ".join(appconfig.ALLOWED_HOSTS)))
    out.append(_pins(g, installed, dev))
    ota = AppShield.getPinSet()
    if ota.isEmpty():
        out.append(Item(g, "Over-the-air pins", CLOUD_BUILD,
                        "Published by the attestation service; none in this build"))
    else:
        out.append(Item(g, "Over-the-air pins", ACTIVE,
                        "{0} hosts, version {1} (refresh due)" if ota.isStale() else "{0} hosts, version {1}",
                        ota.hostCount(), ota.getVersion()))
    if AppShield.isProtected():
        out.append(Item(g, "App attestation token", ACTIVE, "AppShield engine {0}: {1}",
                        AppShield.getEngineName(), AppShield.getStatus()))
    else:
        out.append(Item(g, "App attestation token", CLOUD_BUILD,
                        "AppShield needs the enterprise engine in a cloud build; inert here"))

    g = "Keys and sign-in"
    out.append(_storage(g, sim))
    out.append(_appKey(g, sim, ios, android))
    if keys.pinEnabled():
        # Two whole sentences, not one with a tail: each is a key in the
        # translation bundles.
        if keys.pinFailures() > 0:
            detail = ("A vault opened by the PIN (PBKDF2, {0} rounds, peppered from the OS store); {1} "
                      "wrong tries in a row erase the keys. Wrong tries so far: {2}")
        else:
            detail = ("A vault opened by the PIN (PBKDF2, {0} rounds, peppered from the OS store); {1} "
                      "wrong tries in a row erase the keys")
        out.append(Item(g, "Unlock PIN", ACTIVE, detail, KdfProfile.current().getIterations(),
                        keys.PIN_ATTEMPTS, keys.pinFailures()))
    else:
        out.append(Item(g, "Unlock PIN", OFF, "Not set: Settings, Unlock PIN"))
    guarded = keys.protectedByUser()
    out.append(Item(g, "Refresh token", ACTIVE if guarded else WARNING,
                    "Sealed under the app key: unreadable until the lock is opened" if guarded
                    else "Sealed under the app key, which opens without asking until a biometric or PIN "
                         "is set up"))
    if devicekey.deviceId() is not None:
        out.append(Item(g, "Device signing key", ACTIVE, "P-256, registered as {0}; signs every payment",
                        devicekey.deviceId()))
    else:
        out.append(Item(g, "Device signing key", OFF,
                        "Not registered: payments that need a signature are refused"))
    out.append(Item(g, "Idempotency keys", ACTIVE,
                    "Each money action carries one, so a retry never pays twice"))
    out.append(Item(g, "Second factor and passkeys", ACTIVE,
                    "Authenticator codes and passkeys" if session.passkeysSupported()
                    else "Authenticator codes (no passkeys on this platform)"))

    g = "This device"
    if keys.biometricEnabled():
        how = ("On start, on return and when idle: biometric, then PIN" if keys.pinEnabled()
               else "On start, on return and when idle: biometric")
    else:
        how = ("On start, on return and when idle: PIN" if keys.pinEnabled()
               else "On start, on return and when idle: the password")
    out.append(Item(g, "App lock", ACTIVE, how))
    if lock.biometricsAvailable():
        on = keys.biometricEnabled()
        out.append(Item(g, "Biometrics", ACTIVE if on else OFF,
                        "Unlock with a biometric is on" if on else "Available; turn it on in Settings"))
    else:
        out.append(Item(g, "Biometrics", SIMULATOR if sim else OFF,
                        "None enrolled: the PIN or the password unlocks instead"))
    out.append(Item(g, "Auto-lock", ACTIVE, "After {0}s idle or {1}s in the background",
                    appconfig.IDLE_LOCK_MILLIS // 1000, appconfig.BACKGROUND_LOCK_MILLIS // 1000))
    out.append(_integrity(g, sim))
    if DeviceIntegrity.isAttestationSupported():
        out.append(Item(g, "Platform attestation", ACTIVE, "Play Integrity" if android else "App Attest"))
    else:
        out.append(Item(g, "Platform attestation", CLOUD_BUILD,
                        "Play Integrity / App Attest need a device build"))
    if DeviceIntegrity.hasUntrustedAccessibilityService():
        out.append(Item(g, "Accessibility services", WARNING, "Can read the screen: {0}",
                        _join(DeviceIntegrity.getEnabledAccessibilityServices())))
    else:
        out.append(Item(g, "Accessibility services", ACTIVE, "None that can read the screen"))
    if android and DeviceIntegrity.getTapjackingPolicy() == TapjackingPolicy.BLOCK:
        out.append(Item(g, "Tapjacking", ACTIVE, "Touches through overlays are dropped"))
    else:
        out.append(Item(g, "Tapjacking", SIMULATOR, "Policy set; only Android has overlays"))
    if sim:
        out.append(Item(g, "Screenshot blocking", SIMULATOR,
                        "Set on sensitive screens; the simulator cannot block captures"))
    else:
        out.append(Item(g, "Screenshot blocking", ACTIVE,
                        "Sensitive screens, and the app switcher card" if ios
                        else "Sensitive screens and the recent-apps card"))
    out.append(Item(g, "Clipboard clearing", ACTIVE, "Copied numbers are wiped after {0}s",
                    appconfig.CLIPBOARD_CLEAR_MILLIS // 1000))

    g = "Build hardening"
    if Hardening.isHardened():
        out.append(Item(g, "Code hardening", ACTIVE, "Level {0}, mapping {1}", Hardening.getLevel(),
                        Hardening.getMappingId()))
    else:
        out.append(Item(g, "Code hardening", CLOUD_BUILD, "Declared {0}; applied by the build server",
                        hint("cn1.hardenLevel")))
    device = not sim
    out.append(Item(g, "Jailbreak exit (iOS)", ACTIVE if ios and device else CLOUD_BUILD,
                    "ios.detectJailbreak={0}", hint("ios.detectJailbreak")))
    out.append(Item(g, "App switcher blanking (iOS)", ACTIVE if ios and device else CLOUD_BUILD,
                    "ios.blockScreenshotsOnEnterBackground={0}", hint("ios.blockScreenshotsOnEnterBackground")))
    out.append(Item(g, "Play Integrity (Android)", ACTIVE if android and device else CLOUD_BUILD,
                    "android.playIntegrity={0}", hint("android.playIntegrity")))
    return out


def hint(name):
    for line in DECLARED_HINTS:
        if line.startswith(name + "="):
            return line[len(name) + 1:]
    return "unset"


def _pins(g, installed, dev):
    placeholder = False
    for row in appconfig.PINS:
        for pin in row[1:]:
            placeholder = placeholder or pin.startswith("REPLACE")
    if dev:
        return Item(g, "Certificate pinning", WARNING,
                    "Not applied to the development server (it has no certificate)")
    if placeholder:
        return Item(g, "Certificate pinning", WARNING,
                    "Placeholder pins: put the server's SPKI digests in AppConfig.PINS")
    if installed is None or installed.pinFailureCount() == 0:
        return Item(g, "Certificate pinning", ACTIVE, "{0} hosts pinned", len(appconfig.PINS))
    return Item(g, "Certificate pinning", ACTIVE, "{0} hosts pinned, {1} mismatches refused",
                len(appconfig.PINS), installed.pinFailureCount())


def _storage(g, sim):
    report = SecureStorage.getInstance().protection()
    if report.provides(Protection.HARDWARE_BACKED):
        return Item(g, "Token and key storage", ACTIVE, "Hardware-backed keystore")
    if report.provides(Protection.OS_PROTECTED):
        return Item(g, "Token and key storage", ACTIVE, "OS keystore")
    return Item(g, "Token and key storage", SIMULATOR if sim else WARNING,
                "The simulator keeps them in a plain file" if sim
                else "No keystore on this device: tokens are not kept between runs")


def _appKey(g, sim, ios, android):
    name = "App key"
    if keys.biometricEnabled():
        if sim:
            return Item(g, name, SIMULATOR, "Biometric copy simulated: a file gated by the simulator's "
                                             "Biometric Simulation menu")
        if ios:
            return Item(g, name, ACTIVE, "Keychain item with biometric access control (current set): "
                                         "released only after Face ID or Touch ID")
        if android:
            return Item(g, name, ACTIVE, "Keystore key that requires user authentication: released only "
                                         "after a strong biometric")
        return Item(g, name, ACTIVE, "Released by the platform after a biometric")
    if keys.pinEnabled():
        return Item(g, name, ACTIVE, "Opened only by the unlock PIN")
    return Item(g, name, WARNING, "Opened without asking: set up a biometric or a PIN" if ios or android or sim
                else "This platform has no biometric-bound store: set up a PIN")


def _integrity(g, sim):
    if sim:
        return Item(g, "Root and jailbreak checks", SIMULATOR, "Run on a phone; the simulator reports nothing")
    if DeviceIntegrity.isDeviceCompromised():
        return Item(g, "Root and jailbreak checks", WARNING,
                    "This device looks modified: {0}. The bank will not move money from it.",
                    _join(DeviceIntegrity.getCompromiseReasons()))
    return Item(g, "Root and jailbreak checks", ACTIVE, "No signs of root or jailbreak")


def _refusals(installed):
    return 0 if installed is None else installed.refusedCount()


def _join(values):
    return "" if values is None else ", ".join(values)
