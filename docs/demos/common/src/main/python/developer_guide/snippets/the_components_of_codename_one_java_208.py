# Python twin of the-components-of-codename-one-java-208.
from java.com.codename1.components import SpanLabel
from java.com.codename1.io import ConnectionRequest, JSONParser, Log, NetworkManager
from java.com.codename1.processing import Result
from java.com.codename1.ui import AutoCompleteTextField, Display, Form, TextField
from java.com.codename1.ui.layouts import BoxLayout
from java.com.codename1.ui.list import DefaultListModel
from java.java.io import ByteArrayInputStream, InputStreamReader


class CityField(AutoCompleteTextField):
    def __init__(self, options, apiKey):
        super().__init__(options)
        self.options = options
        self.apiKey = apiKey

    def filter(self, text):
        if text.length() == 0:
            # an emptied field must not keep showing the last query's matches
            self.options.removeAll()
            return False
        l = self.searchLocations(text)
        if not text.equals(self.getText()):
            # the wait above pumps the EDT, so the field may have moved on
            # and a newer query may already have filled the model
            return False
        if l is None or len(l) == 0:
            # otherwise the popup keeps showing the previous query's matches
            self.options.removeAll()
            return False

        self.options.removeAll()
        for s in l:
            self.options.addItem(s)
        return True

    def searchLocations(self, text):
        try:
            if text.length() > 0:
                r = ConnectionRequest()
                r.setPost(False)
                r.setUrl("https://maps.googleapis.com/maps/api/place/autocomplete/json")
                r.addArgument("key", self.apiKey.getText())
                r.addArgument("input", text)
                NetworkManager.getInstance().addToQueueAndWait(r)
                result = JSONParser().parseJSON(
                    InputStreamReader(ByteArrayInputStream(r.getResponseData()), "UTF-8"))
                return Result.fromContent(result).getAsStringArray("//description")
        except Exception as err:
            Log.e(err)
        return None


def snippet():
    # tag::the-components-of-codename-one-java-208[]
    hi = Form("Autocomplete", BoxLayout(BoxLayout.Y_AXIS))
    options = DefaultListModel()
    apiKey = TextField()
    ac = CityField(options, apiKey)
    ac.setMinimumElementsShownInPopup(5)
    hi.add(ac)
    hi.add(SpanLabel("This demo requires a valid google API key to be set below "
                     + "you can get this key for the webservice (not the native key) by following the instructions here: "
                     + "https://developers.google.com/places/web-service/get-api-key"))
    hi.add(apiKey)
    hi.getToolbar().addCommandToRightBar("Get Key", None,
        lambda e: Display.getInstance().execute("https://developers.google.com/places/web-service/get-api-key"))
    hi.show()
    # end::the-components-of-codename-one-java-208[]
