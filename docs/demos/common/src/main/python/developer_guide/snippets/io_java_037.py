# Python twin of io-java-037.
from java.com.codename1.components import SpanLabel
from java.com.codename1.io import ConnectionRequest, NetworkManager
from java.com.codename1.processing import Result
from java.com.codename1.ui import Display, Form
from java.com.codename1.ui.layouts import BoxLayout

googleApiKey = "YOUR-API-KEY"


class GeocodeRequest(ConnectionRequest):
    def __init__(self, hi):
        super().__init__("https://maps.googleapis.com/maps/api/geocode/json", False)
        self.hi = hi
        self.country = None
        self.region = None
        self.city = None
        self.json = None

    def readResponse(self, input):
        result = Result.fromContent(input, Result.JSON)
        self.country = result.getAsString("/results/address_components[types='country']/long_name")
        self.region = result.getAsString("/results/address_components[types='administrative_area_level_1']/long_name")
        self.city = result.getAsString("/results/address_components[types='locality']/long_name")
        self.json = result.toString()

    def postResponse(self):
        self.hi.removeAll()
        self.hi.add(self.country)
        self.hi.add(self.region)
        self.hi.add(self.city)
        self.hi.add(SpanLabel(self.json))
        self.hi.revalidate()


# tag::io-java-037[]
def snippet():
    hi = Form("Location", BoxLayout(BoxLayout.Y_AXIS))
    hi.add("Pinpointing Location")

    def locate():
        l = Display.getInstance().getLocationManager().getCurrentLocationSync()
        if l is None:
            hi.add("Location unavailable")
            hi.revalidate()
            return
        request = GeocodeRequest(hi)
        request.setContentType("application/json")
        request.addRequestHeader("Accept", "application/json")
        request.addArgument("key", googleApiKey)
        request.addArgument("latlng", str(l.getLatitude()) + "," + str(l.getLongitude()))

        NetworkManager.getInstance().addToQueue(request)

    Display.getInstance().callSerially(locate)
    hi.show()
    # omitted
# end::io-java-037[]
