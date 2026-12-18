# Python twin of shield-reject-header.
from java.com.codename1.io import ConnectionRequest, NetworkManager
from java.com.codename1.security.shield import AppShield


# tag::shield-reject-header[]
class _TransferRequest(ConnectionRequest):
    def __init__(self):
        super().__init__("https://api.mybank.example/transfer", True)

    def readHeaders(self, connection):
        # Your middleware sets this header when the ATTESTATION was the problem,
        # as opposed to the user's own credentials. Without it a 401 or 403 is
        # ambiguous, and an app re-attests its way through a wrong password.
        if self.getHeader(connection, AppShield.REJECT_HEADER) is not None:
            AppShield.invalidateToken()


def send_transfer():
    NetworkManager.getInstance().addToQueueAndWait(_TransferRequest())
# end::shield-reject-header[]
