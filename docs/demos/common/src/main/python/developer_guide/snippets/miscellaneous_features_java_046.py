# Python twin of miscellaneous-features-java-046 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.location import Geofence, GeofenceListener, LocationManager


class GeofenceListenerImpl(GeofenceListener):
    def onExit(self, id):
        pass

    def onEntered(self, id):
        pass


def snippet(loc):
    # tag::miscellaneous-features-java-046[]
    gf = Geofence("test", loc, 100, 100000)

    LocationManager.getLocationManager().addGeoFencing(GeofenceListenerImpl, gf)
    # end::miscellaneous-features-java-046[]
