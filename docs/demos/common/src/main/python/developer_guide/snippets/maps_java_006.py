# Python twin of maps-java-006.
from java.com.codename1.maps.routing import RouteCallback, RouteRequest, Routing, TravelMode
from java.com.codename1.maps import LatLng
from java.com.codename1.ui import CN


# tag::maps-java-006[]
class _Routed(RouteCallback):
    def __init__(self, map, label):
        super().__init__()
        self.map = map
        self.label = label

    def routesFound(self, routes):
        best = routes.get(0)
        self.map.addPolyline(best.toPolyline().setStrokeColor(0xff5722).setStrokeWidth(6))
        self.map.fitBounds(best.getBounds(), CN.convertToPixels(4))
        self.label.setText(str(int(best.getDistanceMeters() / 1000)) + " km, "
                           + str(int(best.getDurationSeconds() / 60)) + " min")

    def routeFailed(self, message, error):
        self.label.setText(message)


def find_route(map, label, origin, destination):
    request = RouteRequest(origin, destination) \
        .addWaypoint(LatLng(38.8899, -77.0091)) \
        .setTravelMode(TravelMode.DRIVING)
    Routing.findRoute(request, _Routed(map, label))
# end::maps-java-006[]
