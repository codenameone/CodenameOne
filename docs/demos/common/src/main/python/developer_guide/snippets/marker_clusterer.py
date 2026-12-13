# Python twin of marker-clusterer (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.maps import LatLng, MapView, MarkerClusterer, MarkerOptions
from java.java.util import ArrayList


def snippet():
    # tag::marker-clusterer[]
    stops = ArrayList()
    stops.add(LatLng(37.7749, -122.4194))
    stops.add(LatLng(37.7790, -122.4170))
    map = MapView()
    clusterer = MarkerClusterer(map)
    clusterer.setGridSize(80)
    for stop in stops:
        clusterer.addMarker(MarkerOptions(stop).title("Stop"))
    clusterer.cluster()
    # end::marker-clusterer[]
