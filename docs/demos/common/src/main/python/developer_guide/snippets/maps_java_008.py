# Python twin of maps-java-008 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.maps import CameraPosition, Circle, LatLng, MapBounds, MarkerOptions, Polygon, Polyline


def snippet(map, pinImage, routePoints, areaPoints, showDetails, placeMarker, contextMenu, persist):
    # tag::maps-java-008[]
    # Camera
    map.setCameraPosition(CameraPosition(LatLng(48.8566, 2.3522), 11))
    map.moveCamera(LatLng(48.8566, 2.3522), 11)
    map.setZoom(13)
    map.fitBounds(MapBounds(LatLng(48.8, 2.2), LatLng(48.9, 2.4)), 24)

    # Markers
    m = map.addMarker(MarkerOptions(LatLng(48.8584, 2.2945))
            .icon(pinImage)
            .title("Eiffel Tower")
            .anchor(0.5, 1.0)
            .onClick(lambda e: showDetails()))
    map.removeMarker(m)

    # Shapes
    map.addPolyline(Polyline(routePoints).setStrokeColor(0xff5722).setStrokeWidth(6))
    map.addPolygon(Polygon(areaPoints).setFillColor(0x803f51b5).setStrokeColor(0x3f51b5))
    map.addCircle(Circle(LatLng(48.85, 2.35), 500).setFillColor(0x804caf50))
    map.clearMapObjects()

    # Coordinate conversion and bounds
    pixel = map.latLngToScreen(LatLng(48.85, 2.35))
    coord = map.screenToLatLng(120, 240)
    visible = map.getVisibleRegion()

    # Events
    map.addTapListener(lambda surface, location, x, y: placeMarker(location))
    map.addLongPressListener(lambda surface, location, x, y: contextMenu(location))
    map.addCameraChangeListener(lambda surface, camera: persist(camera))
    # end::maps-java-008[]
