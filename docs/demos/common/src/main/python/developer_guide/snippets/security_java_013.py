# Python twin of security-java-013 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.io import Log
from java.com.codename1.security import DeviceIntegrity


def snippet():
    # tag::security-java-013[]
    if DeviceIntegrity.isDeviceCompromised():
        # root / jailbreak / Frida / emulator detected -- do not hard-exit,
        # instead degrade: disable the transfer button, require step-up auth, etc.
        for reason in DeviceIntegrity.getCompromiseReasons():
            # reason is a machine-readable code: "root", "frida", "emulator", "jailbreak"
            Log.p("Device compromise signal: " + reason)
    # end::security-java-013[]
