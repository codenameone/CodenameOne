# Python twin of lifecycle-on-ready.
from java.com.codename1.io import Preferences
from java.com.codename1.system import Lifecycle
from java.com.codename1.ui import Dialog
from java.java.lang import System


def snippet():
    # tag::lifecycle-on-ready[]
    class MyApp(Lifecycle):
        def onReady(self, firstLaunch):
            lastSeen = Preferences.get("lastSeen", 0)
            Preferences.set("lastSeen", System.currentTimeMillis())
            if not firstLaunch and System.currentTimeMillis() - lastSeen > 30 * 60000:
                # a modal dialog is allowed here, start() has already returned
                Dialog.show("Session expired", "Please sign in again", "OK", None)

    # end::lifecycle-on-ready[]
    return MyApp
