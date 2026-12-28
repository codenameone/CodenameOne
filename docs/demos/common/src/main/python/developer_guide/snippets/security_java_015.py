# Python twin of security-java-015 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.io import Log
from java.com.codename1.security import DeviceIntegrity


def snippet():
    # tag::security-java-015[]
    # Enumerate the enabled accessibility services (component ids "pkg/.Service").
    services = DeviceIntegrity.getEnabledAccessibilityServices()

    # True if any enabled service is outside your trusted allow-list.
    if DeviceIntegrity.hasUntrustedAccessibilityService("com.google.android.marvin.talkback"):
        # Likely accessibility-abusing malware -- block the sensitive action.
        pass

    # Tell the user which services to review, by the name shown in the device settings.
    for service_id in services:
        name = DeviceIntegrity.getAccessibilityServiceName(service_id)
        Log.p(name if name is not None else "Unknown accessibility service")
    # end::security-java-015[]
