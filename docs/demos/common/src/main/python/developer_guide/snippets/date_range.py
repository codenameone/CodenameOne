# Python twin of date-range.
from java.com.codename1.io import Log
from java.com.codename1.ui.spinner import Picker


def snippet():
    # tag::date-range[]
    stay = Picker()
    stay.setRangeSelection(True)
    stay.setHint("Check-in - Check-out")
    stay.addActionListener(lambda e: Log.p("From " + str(stay.getRangeStart())
                                           + " to " + str(stay.getRangeEnd())))
    # end::date-range[]
