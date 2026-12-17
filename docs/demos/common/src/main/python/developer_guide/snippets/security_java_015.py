# Python twin of security-java-015 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.security import DeviceIntegrity


def snippet():
    # tag::security-java-015[]
    # Enumerate the enabled accessibility services (component ids "pkg/.Service").
    services = DeviceIntegrity.getEnabledAccessibilityServices()

    # True if any enabled service is outside your trusted allow-list.
    if DeviceIntegrity.hasUntrustedAccessibilityService("com.google.android.marvin.talkback"):
        # Likely accessibility-abusing malware -- block the sensitive action.
        pass
    # end::security-java-015[]
