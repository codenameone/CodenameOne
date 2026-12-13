# Python twin of maps-java-010 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.maps import LatLng, NativeMap
from java.com.codename1.maps.vector import MapStyle


def snippet(fallbackTileSource):
    # tag::maps-java-010[]
    map = NativeMap(LatLng(0, 0), 4, fallbackTileSource, MapStyle.light())
    # end::maps-java-010[]
