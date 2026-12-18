# Python twin of shield-compose-guard.
from java.com.codename1.io import NetworkGuard, NetworkManager
from java.com.codename1.security.shield import AppShield
from java.java.lang import System


def newTraceId():
    return "trace-" + str(System.currentTimeMillis())


# tag::shield-compose-guard[]
# NetworkManager holds exactly one guard and seals the slot, so an app with its
# own has to delegate rather than replace -- calling attach() by hand instead
# would restore the token and silently drop the certificate callbacks that
# enforce pinning.
class _TracingGuard(NetworkGuard):
    def __init__(self, shield):
        super().__init__()
        self.shield = shield

    def beforeRequest(self, r):
        r.addRequestHeader("X-My-Trace", newTraceId())
        self.shield.beforeRequest(r)

    def isCertificateCheckRequired(self, url):
        return self.shield.isCertificateCheckRequired(url)

    def checkCertificates(self, r, chain):
        self.shield.checkCertificates(r, chain)

    def interestingResponseHeaders(self):
        return self.shield.interestingResponseHeaders()

    def afterResponse(self, r, code, headers):
        self.shield.afterResponse(r, code, headers)


def install_tracing_guard():
    shield = AppShield.getNetworkGuard()
    NetworkManager.setNetworkGuard(_TracingGuard(shield))
# end::shield-compose-guard[]
