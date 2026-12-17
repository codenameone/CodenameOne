# Python twin of working-with-javascript-java-008 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.ui import BrowserComponent


def snippet():
    # tag::working-with-javascript-java-008[]
    browser = BrowserComponent()
    browser.putClientProperty("HTML5Peer.removeOnDeinitialize", False)
    # end::working-with-javascript-java-008[]
