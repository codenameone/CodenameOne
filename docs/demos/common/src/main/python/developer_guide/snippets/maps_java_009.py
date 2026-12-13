# Python twin of maps-java-009 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.maps import MapView
from java.com.codename1.maps.vector import MapStyle, MvtTileSource, RasterTileSource


def snippet(apiKey):
    # tag::maps-java-009[]
    # Keyless, zero-config vector basemap (OpenStreetMap data via OpenFreeMap):
    vector = MapView(MvtTileSource.openFreeMap(), MapStyle.light())

    # A keyed hosted provider (e.g. MapTiler). {z}/{x}/{y} are the XYZ tile
    # coordinates and {key} is substituted from setApiKey(...):
    branded = MapView(
            MvtTileSource("https://api.maptiler.com/tiles/v3/{z}/{x}/{y}.pbf?key={key}", 0, 14)
                    .setApiKey(apiKey),
            MapStyle.dark())

    # A keyless raster (image-tile) basemap, if you don't need vector styling:
    raster = MapView(RasterTileSource.openStreetMap())
    # end::maps-java-009[]
