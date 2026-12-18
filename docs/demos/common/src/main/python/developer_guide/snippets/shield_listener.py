# Python twin of shield-listener.
from java.com.codename1.io import Log
from java.com.codename1.security.shield import AppShield, ShieldListener


# tag::shield-listener[]
def disableTransfers():
    # The app's own fallback: transfers stay off until the next launch.
    pass


class _ShieldEvents(ShieldListener):
    def statusChanged(self, status):
        if status.isSuccess():
            return
        if status.isTransient():
            # The service could not be reached. This is a bad connection, not a
            # bad device -- treating it like a rejection is how an app locks out
            # users on a train.
            Log.p("AppShield: attestation unavailable (" + str(status.getId()) + ")")
            return
        # REJECTED or PIN_MISMATCH: the service evaluated this device and
        # declined, so degrade rather than retry.
        disableTransfers()

    def signalRaised(self, signal):
        # Informational. The server decides what a signal means -- an emulator
        # signal is normal on a developer's machine.
        Log.p("AppShield signal " + str(signal.getId()) + " severity "
              + str(signal.getSeverity()))

    def tokenRefreshed(self, token):
        pass


def listen_to_shield():
    AppShield.addListener(_ShieldEvents())
# end::shield-listener[]
