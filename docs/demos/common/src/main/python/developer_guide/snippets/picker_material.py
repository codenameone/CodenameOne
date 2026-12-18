# Python twin of picker-material.
from java.com.codename1.ui import Display
from java.com.codename1.ui.spinner import Picker
from java.java.util import Date


def snippet():
    # tag::picker-material[]
    date = Picker()
    date.setType(Display.PICKER_TYPE_DATE)
    date.setDate(Date())

    # An application that wants the platform's own dialog on this one
    # field says so; the theme decides for every other.
    time = Picker()
    time.setType(Display.PICKER_TYPE_TIME)
    time.setUseLightweightPopup(False)
    # end::picker-material[]
