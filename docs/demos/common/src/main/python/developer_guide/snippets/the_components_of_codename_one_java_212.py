# Python twin of the-components-of-codename-one-java-212.
from java.com.codename1.location import LocationManager
from java.com.codename1.maps import Coord, MapComponent
from java.com.codename1.maps.layers import PointLayer, PointsLayer
from java.com.codename1.ui import FontImage, Form
from java.com.codename1.ui.layouts import BorderLayout
from java.java.io import IOException


def snippet():
    # tag::the-components-of-codename-one-java-212[]
    map = Form("Map")
    map.setLayout(BorderLayout())
    map.setScrollable(False)
    mc = MapComponent()

    try:
        #get the current location from the Location API
        loc = LocationManager.getLocationManager().getCurrentLocation()

        # null until the device has a fix, so the map opens without the marker
        if loc is not None:
            lastLocation = Coord(loc.getLatitude(), loc.getLongtitude())
            # a material icon rather than an asset you would have to add
            i = FontImage.createMaterial(FontImage.MATERIAL_PLACE, "Label", 4.0)
            pl = PointsLayer()
            pl.setPointIcon(i)
            p = PointLayer(lastLocation, "You Are Here", i)
            p.setDisplayName(True)
            mc.addLayer(pl)
            pl.addPoint(p)
    except IOException as ex:
        ex.printStackTrace()
    mc.zoomToLayers()

    map.addComponent(BorderLayout.CENTER, mc)
    map.show()
    # end::the-components-of-codename-one-java-212[]
