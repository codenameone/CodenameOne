# Python twin of shield-init (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.io import ConnectionRequest, NetworkManager
from java.com.codename1.security.shield import AppShield, HostPolicy, ShieldConfig


def snippet():
    # tag::shield-init[]
    AppShield.init(ShieldConfig()
            # Money moves here, so refuse the request when no token can be obtained.
            .protect("api.mybank.example", HostPolicy.ENFORCED)
            # Everything else under the domain gets a token when one is available.
            .protect("*.mybank.example", HostPolicy.PROTECTED))

    # From here on nothing changes at the call sites. A request to a protected
    # host is given its token and its certificate check on the network thread.
    r = ConnectionRequest("https://api.mybank.example/transfer", True)
    NetworkManager.getInstance().addToQueueAndWait(r)
    # end::shield-init[]
