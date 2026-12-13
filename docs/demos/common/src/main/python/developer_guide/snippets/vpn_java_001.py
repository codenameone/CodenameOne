# Python twin of vpn-java-001 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.vpn import VpnError, VpnException, VpnProtocol
from java.com.codename1.vpn.profile import Vpn, VpnProfile


def snippet(secret):
    # tag::vpn-java-001[]
    if not Vpn.isSupported():
        return  # no managed VPN on this platform
    profile = (VpnProfile("vpn.example.com")
            .protocol(VpnProtocol.IKEV2)
            .remoteIdentifier("vpn.example.com")
            .localIdentifier("alice")
            .usernamePassword("alice", secret)
            .displayName("Acme Corporate"))

    def on_installed(ok, err):
        if isinstance(err, VpnException) and err.getError() == VpnError.USER_DECLINED:
            return  # ordinary outcome, not a failure
        if err is None:
            Vpn.start()

    Vpn.install(profile).onResult(on_installed)
    # end::vpn-java-001[]
