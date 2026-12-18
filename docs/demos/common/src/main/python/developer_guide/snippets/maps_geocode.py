# Python twin of maps-geocode.
from java.com.codename1.components import ToastBar
from java.com.codename1.maps.geocoding import GeocodeCallback, NominatimGeocoder


# tag::maps-geocode[]
class _Found(GeocodeCallback):
    def __init__(self, map):
        super().__init__()
        self.map = map

    def placesFound(self, places):
        if not places.isEmpty():
            self.map.moveCamera(places.get(0).getLocation(), 17)

    def geocodeFailed(self, message, error):
        ToastBar.showErrorMessage(message)


def find_downing_street(map):
    geocoder = NominatimGeocoder()
    geocoder.search("10 Downing Street, London", 5, _Found(map))
# end::maps-geocode[]
