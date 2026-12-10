# com.codename1.location

Public API in `com.codename1.location` and its subpackages.

`name | also known as | where (import / goal / tool / MCP server) | what it does | see`

com.codename1.location |  | com.codename1.location | Abstraction of location services (GPS/Geofencing etc.) providing user global positioning and monitoring over such changes both in the foreground and background. | 
Geofence |  | com.codename1.location.Geofence | Metadata for geofencing support that allows tracking user location in the background while the app is inactive. | 
GeofenceListener |  | com.codename1.location.GeofenceListener | Listener interface for the Geofence background tracking functionality. | 
GeofenceManager | geofence, region monitoring, enter exit area | com.codename1.location.GeofenceManager | A utility class to simplify Geofencing in Codename One. | 
Location |  | com.codename1.location.Location | Represents a position and possible velocity returned from positioning API's. | 
LocationButton |  | com.codename1.location.LocationButton | A button that asks for the device location once, for a single transaction. | 
LocationListener |  | com.codename1.location.LocationListener | This is a Listener to the Locations events see LocationManager.setLocationListener | 
LocationManager | GPS, geolocation, location, FusedLocationProviderClient, CLLocationManager, navigator.geolocation, geolocator, current position, location updates | com.codename1.location.LocationManager | The LocationManager is the main entry to retrieveLocation or to bind a LocationListener, important: in order to use location on iOS you will need to define the build argument ios.locationUsageDescription. | 
LocationRequest |  | com.codename1.location.LocationRequest | This class is used when requesting to listen to location update. | 
LocationSharedListener |  | com.codename1.location.LocationSharedListener | Receives the location a LocationButton obtained. | 
