# Python twin of places-autocomplete (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.io import Log
from java.com.codename1.maps import MapView
from java.com.codename1.maps.places import GooglePlacesProvider, PlacesAutocomplete
from java.com.codename1.ui import Form
from java.com.codename1.ui.layouts import BorderLayout


def snippet():
    # tag::places-autocomplete[]
    map = MapView()
    form = Form("Where to?", BorderLayout())
    search = PlacesAutocomplete(GooglePlacesProvider("YOUR_API_KEY"))
    search.setLocationBias(map.getCenter())

    def onSucess(place):
        Log.p("Picked " + place.getName())
        map.moveCamera(place.getLocation(), 15)
    search.addSelectionListener(onSucess)

    form.add(BorderLayout.NORTH, search)
    form.add(BorderLayout.CENTER, map)
    form.show()
    # end::places-autocomplete[]
