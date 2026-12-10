# com.codename1.maps

Public API in `com.codename1.maps` and its subpackages.

`name | also known as | where (import / goal / tool / MCP server) | what it does | see`

AbstractLayer |  | com.codename1.maps.layers.AbstractLayer | This class represents an abstract layer on the map. | 
ArrowLinesLayer |  | com.codename1.maps.layers.ArrowLinesLayer | This class is responsible for painting arrows that indicates direction of walk on map. | 
BoundingBox |  | com.codename1.maps.BoundingBox | This class declares a bounding box of coordinates on the map. | 
BundledTileSource |  | com.codename1.maps.vector.BundledTileSource | A TileSource that loads tiles from application resources bundled into the app (the classpath), with no network access. | 
CameraChangeListener |  | com.codename1.maps.CameraChangeListener | Receives camera movement notifications from a MapSurface. | 
CameraPosition |  | com.codename1.maps.CameraPosition | An immutable description of the map camera: where it looks (#getTarget), how far it is zoomed in (#getZoom), the compass bearing in degrees (#getBearing) and the tilt away from nadir (#getTilt). | 
Circle |  | com.codename1.maps.Circle | A geodesic circle drawn on a map, described by a center and a radius in meters. | 
com.codename1.maps |  | com.codename1.maps | The mapping API allows developers to use maps in their applications, add layers on top of the map and to enhance the API with additional Layers, Providers and functionality. | 
com.codename1.maps.geocoding |  | com.codename1.maps.geocoding | Turns place names and addresses into coordinates, and coordinates back into addresses. | 
com.codename1.maps.layers |  | com.codename1.maps.layers | The Layers are elements that are displayed on the map. | 
com.codename1.maps.places |  | com.codename1.maps.places | Place search for maps: autocomplete suggestions and place details from Photon (no key) or the Google Places API (New), and a debounced search component. | 
com.codename1.maps.providers |  | com.codename1.maps.providers | These are the map providers, currently http://www.openstreetmap.org/ is supported. | 
com.codename1.maps.routing |  | com.codename1.maps.routing | Road-following routes for the modern maps API. | 
com.codename1.maps.spi |  | com.codename1.maps.spi | The maps service-provider interface (SPI). | 
com.codename1.maps.vector |  | com.codename1.maps.vector | The pure-vector map rendering engine that backs com.codename1.maps.MapView. | 
Coord |  | com.codename1.maps.Coord | This class declares a coordinate point on a map. | 
DemoTileSource |  | com.codename1.maps.vector.DemoTileSource | A self-contained TileSource that synthesizes a deterministic Mapbox Vector Tile in memory for every address, with no network or bundled assets. | 
GeocodeCallback |  | com.codename1.maps.geocoding.GeocodeCallback | Receives the outcome of a geocoding request. | 
GoogleMapsProvider |  | com.codename1.maps.providers.GoogleMapsProvider | This is a GoogleMaps Provider https://developers.google.com/maps/documentation/staticmaps/ | 
GooglePlacesProvider |  | com.codename1.maps.places.GooglePlacesProvider | Place search over the Google Places API (New) REST endpoints: places:autocomplete and place details. | 
HttpTileSource |  | com.codename1.maps.vector.HttpTileSource | A TileSource that fetches tiles over HTTPS from a slippy-map URL template. | 
LatLng |  | com.codename1.maps.LatLng | An immutable WGS84 geographic coordinate (latitude/longitude in degrees). | 
Layer |  | com.codename1.maps.layers.Layer | a Layer interface. | 
LinesLayer |  | com.codename1.maps.layers.LinesLayer | This is a Lines Layer | 
MapBounds |  | com.codename1.maps.MapBounds | An immutable axis-aligned latitude/longitude rectangle delimited by its south-west and north-east corners. | 
MapComponent | legacy tile map component (use MapView) | com.codename1.maps.MapComponent | (deprecated) All communication with the map and layers should be done in WGS84, it takes care of coordinates transformation. | 
MapListener |  | com.codename1.maps.MapListener | Invoked when the map is panned or zoomed | 
MapObject |  | com.codename1.maps.MapObject | Common base for objects placed on a map (Marker, Polyline, Polygon, Circle). | 
MapProvider |  | com.codename1.maps.providers.MapProvider | This is a generic map provider. | 
MapProvider |  | com.codename1.maps.spi.MapProvider | The service-provider interface a native map backend implements so the core NativeMap component can drive it without knowing which provider (Apple MapKit, Google Maps, Bing, Huawei, ...) is in use. | 
MapProviderRegistry |  | com.codename1.maps.spi.MapProviderRegistry | The registry through which build-injected MapProvider implementations advertise themselves to the core com.codename1.maps.NativeMap component. | 
MapStyle |  | com.codename1.maps.vector.MapStyle | An ordered list of StyleLayer rules plus a background color, describing how a vector tile is painted. | 
MapSurface |  | com.codename1.maps.MapSurface | The provider-agnostic map API shared by the pure-vector MapView and the native-peer NativeMap. | 
MapTapListener |  | com.codename1.maps.MapTapListener | Receives tap and long-press notifications from a MapSurface. | 
MapView | map, OpenStreetMap, OSM, tile map, Google Maps, MapKit, MKMapView, leaflet, mapbox, google_maps_flutter, map view, markers on a map | com.codename1.maps.MapView | A pure-vector map component: it renders entirely through the Codename One Graphics API (the built-in VectorMapEngine) and never embeds a native peer, so it composes cleanly with the rest of the UI -- dialogs, lists an... | 
Marker |  | com.codename1.maps.Marker | A marker pinned to a geographic location on a map. | 
MarkerClusterer |  | com.codename1.maps.MarkerClusterer | Groups nearby markers into one cluster marker labeled with the count, and regroups them when the zoom level changes. | 
MarkerOptions |  | com.codename1.maps.MarkerOptions | A fluent builder describing a Marker before it is added to a MapSurface. | 
Mercator |  | com.codename1.maps.Mercator | Represents a Mercator projection http://en.wikipedia.org/wiki/Mercator_projection | 
MvtDecoder |  | com.codename1.maps.vector.MvtDecoder | Decodes a Mapbox Vector Tile (MVT 2.1, application/x-protobuf) into the in-memory VectorTile model using the framework's protobuf reader (ProtoReader). | 
MvtTileSource |  | com.codename1.maps.vector.MvtTileSource | A networked MVT (Mapbox Vector Tile) source. | 
NativeMap |  | com.codename1.maps.NativeMap | A native-rendered map. | 
NominatimGeocoder | geocoding, reverse geocoding, address to coordinates, Geocoder | com.codename1.maps.geocoding.NominatimGeocoder | A geocoder speaking Nominatim's JSON API: /search?q= for a forward search and /reverse?lat=&lon= for the address at a point. | 
OpenStreetMapProvider |  | com.codename1.maps.providers.OpenStreetMapProvider | This is an OpenStreetMap Provider http://www.openstreetmap.org/ | 
OsrmRouteService |  | com.codename1.maps.routing.OsrmRouteService | The keyless RouteService Codename One uses by default: routing over the OpenStreetMap road network through the OSRM HTTP API. | 
PhotonPlacesProvider |  | com.codename1.maps.places.PhotonPlacesProvider | Place search over Photon, the OpenStreetMap search-as-you-type service. | 
Place |  | com.codename1.maps.geocoding.Place | One geocoding result: a named place, an address or a street, and where it is. | 
PlaceDetails |  | com.codename1.maps.places.PlaceDetails | The resolved details of a place: its name, address and location. | 
PlacePrediction |  | com.codename1.maps.places.PlacePrediction | One autocomplete suggestion: an ID to fetch details with and the text to show. | 
PlacesAutocomplete | places autocomplete, address autocomplete, Google Places | com.codename1.maps.places.PlacesAutocomplete | A search field that suggests places as the user types and resolves the chosen one to a PlaceDetails. | 
PlacesProvider |  | com.codename1.maps.places.PlacesProvider | A place search service behind PlacesAutocomplete. | 
PointLayer |  | com.codename1.maps.layers.PointLayer | Do not use this layer directly, you need to add this layer into a PointsLayer class instance in order for it to work as expected! | 
PointsLayer |  | com.codename1.maps.layers.PointsLayer | This is a Points Layer | 
Polygon |  | com.codename1.maps.Polygon | A filled, optionally stroked polygon drawn on a map. | 
Polyline |  | com.codename1.maps.Polyline | A connected sequence of line segments drawn on a map. | 
PolylineCodec |  | com.codename1.maps.PolylineCodec | Reads and writes the *encoded polyline* format -- the compact ASCII representation of a coordinate sequence that virtually every directions and routing service uses for route geometry (Google Directions, OSRM, Mapbox... | 
Projection |  | com.codename1.maps.Projection | This class represents a projection type. | 
ProxyHttpTile |  | com.codename1.maps.ProxyHttpTile | This Tile brings the tile image from a given http url. | 
RasterTileSource |  | com.codename1.maps.vector.RasterTileSource | A networked raster (image) XYZ tile source. | 
Route |  | com.codename1.maps.routing.Route | A road-following journey returned by a RouteService: the geometry that traces the actual roads, how long it is, how long it takes, and the legs and turn-by-turn steps that make it up. | 
RouteCallback |  | com.codename1.maps.routing.RouteCallback | Receives the outcome of a routing request. | 
RouteLeg |  | com.codename1.maps.routing.RouteLeg | The portion of a Route between two consecutive stops. | 
RouteRequest |  | com.codename1.maps.routing.RouteRequest | Describes the journey to route: where it starts, where it ends, anything it must pass through on the way, and how the traveller moves. | 
RouteService |  | com.codename1.maps.routing.RouteService | A backend that turns a RouteRequest into road-following Routes. | 
RouteStep |  | com.codename1.maps.routing.RouteStep | One maneuver of a RouteLeg -- "turn left onto Elm Street and continue for 300 m" -- together with the piece of road geometry it covers. | 
Routing | directions, route planning, turn by turn, navigation route | com.codename1.maps.routing.Routing | The entry point for road-following routes. | 
StyleLayer |  | com.codename1.maps.vector.StyleLayer | One rule of a MapStyle: it selects features from a named vector-tile source layer (optionally narrowed by a single attribute equality filter) within a zoom range, and describes how to paint them. | 
Tile |  | com.codename1.maps.Tile | This class represents a single tile on a map. | 
TileCallback |  | com.codename1.maps.vector.TileCallback | Asynchronous result callback for TileSource#fetchTile. | 
TiledProvider |  | com.codename1.maps.providers.TiledProvider | This is a tiled map provider | 
TileSource |  | com.codename1.maps.vector.TileSource | Supplies tile payloads to the VectorMapEngine given a slippy-map z/x/y address. | 
TravelMode |  | com.codename1.maps.routing.TravelMode | How the traveller moves, which decides the road network and speeds a RouteService routes over. | 
VectorFeature |  | com.codename1.maps.vector.VectorFeature | A single decoded feature of a Mapbox Vector Tile: its geometry type, its attribute map, and its geometry as one or more parts in tile-local coordinates (0..VectorLayer#getExtent, origin top-left). | 
VectorLayer |  | com.codename1.maps.vector.VectorLayer | A named layer of a decoded vector tile (for example water, road, building, place) holding its features and the integer extent of its local coordinate grid (4096 by default). | 
VectorMapEngine |  | com.codename1.maps.vector.VectorMapEngine | The pure-Codename One map renderer behind com.codename1.maps.MapView (and the com.codename1.maps.NativeMap fallback). | 
VectorTile |  | com.codename1.maps.vector.VectorTile | A decoded Mapbox Vector Tile: an ordered collection of named VectorLayers. | 
WebMapProvider |  | com.codename1.maps.WebMapProvider | A cross-platform MapProvider that hosts a JavaScript map SDK (Google Maps JS, Azure Maps, ...) inside a BrowserComponent. | 
WebMercator |  | com.codename1.maps.vector.WebMercator | Spherical Web Mercator (EPSG:3857) helpers expressed in "world pixels" -- the slippy-map coordinate space where the whole world spans tileSize * 2^zoom pixels. | 
