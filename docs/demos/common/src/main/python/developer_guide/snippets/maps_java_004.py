# Python twin of maps-java-004 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.maps import LatLng, MarkerOptions, NativeMap
from java.com.codename1.ui.layouts import BorderLayout


def snippet(form):
    # tag::maps-java-004[]
    map = NativeMap(LatLng(37.7749, -122.4194), 12)
    map.addMarker(MarkerOptions(LatLng(37.7749, -122.4194)).title("San Francisco"))
    form.add(BorderLayout.CENTER, map)

    if not map.isNativeMap():
        # Running on the simulator (or a build without a provider) -> vector fallback.
        pass
    # end::maps-java-004[]
