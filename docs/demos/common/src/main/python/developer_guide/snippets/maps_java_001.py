# Python twin of maps-java-001 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.maps import LatLng, MapView
from java.com.codename1.ui.layouts import BorderLayout


def snippet(form):
    # tag::maps-java-001[]
    map = MapView()
    map.moveCamera(LatLng(37.7749, -122.4194), 12)
    form.add(BorderLayout.CENTER, map)
    # end::maps-java-001[]
