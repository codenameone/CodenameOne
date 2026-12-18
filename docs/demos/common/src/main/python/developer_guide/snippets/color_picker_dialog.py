# Python twin of color-picker-dialog.
from java.com.codename1.components import ColorPicker
from java.com.codename1.io import Log


def snippet():
    # tag::color-picker-dialog[]
    chosen = ColorPicker.showDialog("Highlight", 0xffcc00)
    if chosen is not None:
        Log.p("Picked " + str(ColorPicker.toHex(chosen)))
    # end::color-picker-dialog[]
