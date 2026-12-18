# Python twin of sheet-detents.
from java.com.codename1.components import SpanLabel
from java.com.codename1.io import Log
from java.com.codename1.ui import Sheet


def snippet():
    # tag::sheet-detents[]
    sheet = Sheet(None, "Directions")
    sheet.getContentPane().add(SpanLabel("Head north on Main St"))
    sheet.setDetents(0.3, 0.6, 1.0)
    sheet.addDetentListener(lambda e: Log.p("Now at detent " + str(sheet.getDetentIndex())))
    sheet.show()
    # end::sheet-detents[]
