# Python twin of nearby-devices-java-004 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.io import Preferences
from java.com.codename1.nearby.companion import AssociationRequest, CompanionDevices, DeviceFilter


def snippet():
    # tag::nearby-devices-java-004[]
    request = AssociationRequest.Builder().addFilter(DeviceFilter.bleService("180D")).build()

    def on_associated(device, err):
        if err is None:
            Preferences.set("sensor", device.getId())
            CompanionDevices.startObservingPresence(device.getId())

    CompanionDevices.associate(request).onResult(on_associated)
    # end::nearby-devices-java-004[]
