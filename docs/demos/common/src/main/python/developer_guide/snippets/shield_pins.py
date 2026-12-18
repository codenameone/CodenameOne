# Python twin of shield-pins (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.io import Log
from java.com.codename1.security.shield import AppShield


def snippet():
    # tag::shield-pins[]
    pins = AppShield.getPinSet()
    if not pins.isEnforcedFor("api.mybank.example"):
        # No published pins for this host yet, or the set has hard-expired on a
        # long-offline device. Pinning is not enforced, and the app still works.
        Log.p("AppShield: no pins in force (version " + pins.getVersion() + ")")
    # end::shield-pins[]
