# Python twin of country-picker.
from java.com.codename1.components import CountryPicker
from java.com.codename1.io import Log
from java.com.codename1.ui import Form, TextField
from java.com.codename1.ui.layouts import BoxLayout


def snippet():
    # tag::country-picker[]
    form = Form("Sign up", BoxLayout.y())
    country = CountryPicker()
    phone = TextField("", "Phone", 20, TextField.PHONENUMBER)
    # picking a country writes its dialing code at the start of the phone field
    country.bindPhoneField(phone)
    country.setSelectedCountryCode("US")
    country.addActionListener(lambda e: Log.p("Country " + str(country.getSelectedCountryCode())))
    form.add(country).add(phone)
    form.show()
    # end::country-picker[]
