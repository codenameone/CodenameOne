# Python twin of shield-attach (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.io import ConnectionRequest, Log, NetworkManager
from java.com.codename1.security.shield import AppShield, ShieldStatus


def snippet(warnAboutInterception):
    # tag::shield-attach[]
    r = ConnectionRequest("https://api.mybank.example/transfer", True)
    try:
        # Blocks on the attestation round trip, so never on the EDT. In normal use
        # the guard does this for you on the network thread.
        AppShield.attach(r)
    except OSError as err:
        if ShieldStatus.PIN_MISMATCH.equals(err.getStatus()):
            # The chain presented for a pinned host matched no pin. Nothing was
            # sent, and this is the one status worth surfacing to the user: it
            # usually means the connection is being intercepted.
            warnAboutInterception()
            return
        # A fail-closed host with no token. Retry later if the status is transient.
        Log.e(err)
        return
    NetworkManager.getInstance().addToQueueAndWait(r)
    # end::shield-attach[]
