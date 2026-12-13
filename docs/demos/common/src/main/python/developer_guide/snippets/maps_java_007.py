# Python twin of maps-java-007 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.maps.routing import OsrmRouteService, Routing


def snippet():
    # tag::maps-java-007[]
    # Your own OSRM instance, or any OSRM-compatible endpoint.
    Routing.setService(OsrmRouteService("https://osrm.example.com"))
    # end::maps-java-007[]
