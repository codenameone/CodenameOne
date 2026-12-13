# Python twin of maps-java-005 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.maps import MapView
from java.com.codename1.maps.routing import Routing
from java.com.codename1.ui.layouts import BorderLayout


def snippet(form, origin, destination):
    # tag::maps-java-005[]
    map = MapView()
    form.add(BorderLayout.CENTER, map)

    # Draws the driving route along the actual roads and frames it.
    Routing.showRoute(map, origin, destination)
    # end::maps-java-005[]
