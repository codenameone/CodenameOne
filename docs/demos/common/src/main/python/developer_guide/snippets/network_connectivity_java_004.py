# Python twin of network-connectivity-java-004.
from java.com.codename1.io import Log
from java.com.codename1.io.bonjour import BonjourBrowser, BonjourServiceListener


def snippet():
    # tag::network-connectivity-java-004[]
    class _Listener(BonjourServiceListener):
        def onServiceResolved(self, s):
            Log.p("Found " + str(s.getName()) + " at " + str(s.getHost()) + ":" + str(s.getPort()))

        def onServiceLost(self, s):
            pass

        def onBrowseError(self, t):
            Log.e(t)

    browser = BonjourBrowser.browse("_http._tcp.", _Listener())

    # when done:
    browser.stop()
    # end::network-connectivity-java-004[]
    return browser
