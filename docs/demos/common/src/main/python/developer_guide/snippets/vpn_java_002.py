# Python twin of vpn-java-002 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.vpn import VpnStatus
from java.com.codename1.vpn.profile import Vpn


class Ui:
    # The app's own status screen, as in the Java snippet.
    def showConnecting(self):
        pass

    def showConnected(self):
        pass

    def showOffline(self):
        pass


def snippet(ui=Ui()):
    # tag::vpn-java-002[]
    def on_status(status):
        if status == VpnStatus.CONNECTING:
            ui.showConnecting()
        elif status == VpnStatus.CONNECTED:
            ui.showConnected()
        else:
            ui.showOffline()  # it can drop without being asked

    Vpn.addStatusListener(on_status)
    # end::vpn-java-002[]
