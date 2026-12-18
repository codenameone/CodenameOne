# Python twin of miscellaneous-features-java-057 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.location import LocationButton


def snippet(status, root):
    # tag::miscellaneous-features-java-057[]
    locationButton = LocationButton(LocationButton.TEXT_USE_PRECISE_LOCATION)

    def onShared(loc):
        if loc is None:
            status.setText("Location not shared")
        else:
            status.setText(str(loc.getLatitude()) + ", " + str(loc.getLongitude()))
        status.getParent().revalidate()

    locationButton.addLocationSharedListener(onShared)
    root.add(locationButton)
    # end::miscellaneous-features-java-057[]
