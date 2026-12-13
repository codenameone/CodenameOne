# Python twin of crash-protection-java-001.
from java.com.codename1.crash import CrashProtection
from java.com.codename1.system import Lifecycle


def snippet():
    # tag::crash-protection-java-001[]
    class MyApp(Lifecycle):
        def init(self, context):
            # Lifecycle.init sets the theme, the global Toolbar, the network thread
            # count and the network error listener, so an override that skips it
            # loses all of that
            super().init(context)
            # install() only registers the handler; nothing is sent while the
            # service is disabled, and disabled is the default
            CrashProtection.install()

        # Call this from the flow where the user agrees to send crash reports.
        # Doing it in init() would opt every user in on each launch, drain the
        # buffered reports, and undo an opt-out they had already made.
        def onUserAcceptedCrashReporting(self):
            CrashProtection.setEnabled(True)

    # end::crash-protection-java-001[]
    return MyApp
