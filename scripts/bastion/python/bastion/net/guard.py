"""The network policy every request passes through before it leaves the
device: https only, to the hosts on the allow-list, with the server's key
pinned. A loopback server is allowed only in development (AppConfig)."""
from java.com.codename1.io import Log, NetworkGuard, NetworkManager
from java.com.codename1.security.shield import AppShield, HostPolicy, PinSet, ShieldConfig

from bastion import appconfig

_installed = []


class Guard(NetworkGuard):
    def __init__(self):
        super().__init__()
        self.pinSet = PinSet(appconfig.pinTable(), 1, 0, 0)
        self.refused = 0
        self.pinFailures = 0

    def pins(self):
        return self.pinSet

    def refusedCount(self):
        return self.refused

    def pinFailureCount(self):
        return self.pinFailures

    def _count(self, pin):
        if pin:
            self.pinFailures += 1
        else:
            self.refused += 1

    def beforeRequest(self, request):
        why = refusal(request.getUrl())
        if why is not None:
            self._count(False)
            raise OSError("Refused by the network policy: " + why)
        shield = AppShield.getNetworkGuard()
        if shield is not None:
            shield.beforeRequest(request)

    def isCertificateCheckRequired(self, url):
        host = appconfig.hostOf(url)
        if host is not None and self.pinSet.isEnforcedFor(host):
            return True
        shield = AppShield.getNetworkGuard()
        return shield is not None and shield.isCertificateCheckRequired(url)

    def checkCertificates(self, request, certificates):
        host = appconfig.hostOf(request.getUrl())
        if host is not None and self.pinSet.isEnforcedFor(host):
            if certificates is None or len(certificates) == 0:
                self._count(True)
                raise OSError("No certificate chain to check for " + host)
            spki = [c.getPublicKeyDigest() for c in certificates]
            if not self.pinSet.matches(host, spki):
                self._count(True)
                raise OSError("The certificate of " + host + " matched none of its pins")
        shield = AppShield.getNetworkGuard()
        if shield is not None:
            shield.checkCertificates(request, certificates)

    def interestingResponseHeaders(self):
        shield = AppShield.getNetworkGuard()
        return [] if shield is None else shield.interestingResponseHeaders()

    def afterResponse(self, request, responseCode, headers):
        shield = AppShield.getNetworkGuard()
        if shield is not None:
            shield.afterResponse(request, responseCode, headers)


def install():
    """Installs the guard, once. False when another guard was there first:
    the app then refuses to run rather than run unguarded."""
    if _installed:
        return True
    guard = Guard()
    try:
        NetworkManager.setNetworkGuard(guard)
    except RuntimeError:
        Log.p("Bastion: a network guard was already installed; refusing to run unguarded")
        return False
    _installed.append(guard)
    shield = ShieldConfig().collectSignals(True)
    for host in appconfig.ALLOWED_HOSTS:
        shield.protect(host, HostPolicy.ENFORCED)
    AppShield.init(shield)
    return True


def get():
    return _installed[0] if _installed else None


def refusal(url):
    """Why ``url`` may not be fetched, or None when it may."""
    if appconfig.isDevelopmentServer(url):
        return None
    host = appconfig.hostOf(url)
    if host is None:
        return "not an http(s) address"
    if not appconfig.isHttps(url):
        return "cleartext http to " + host
    if not appconfig.isAllowedHost(host):
        return host + " is not on the allow-list"
    return None
