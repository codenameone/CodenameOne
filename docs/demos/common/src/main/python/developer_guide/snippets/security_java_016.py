# Python twin of security-java-016 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.security import DeviceIntegrity


def snippet():
    # tag::security-java-016[]
    # Entering a sensitive screen (Android FLAG_SECURE; no-op on iOS):
    DeviceIntegrity.setSecureScreen(True)
    # null leaving it:
    DeviceIntegrity.setSecureScreen(False)
    # end::security-java-016[]
