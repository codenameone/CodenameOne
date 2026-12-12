# Python twin of the-components-of-codename-one-java-209.
from java.com.codename1.ui import Display, Form
from java.com.codename1.ui.layouts import BoxLayout
from java.com.codename1.ui.spinner import Picker
from java.java.util import Calendar, Date


def snippet():
    # tag::the-components-of-codename-one-java-209[]
    picker = Picker()
    picker.setType(Display.PICKER_TYPE_DATE)
    picker.setUseLightweightPopup(True)
    picker.setDate(Date())

    picker.addLightweightPopupButton("Today", lambda: picker.setDate(Date()))

    def sevenDays():
        cal = Calendar.getInstance()
        cal.add(Calendar.DAY_OF_MONTH, 7)
        picker.setDate(cal.getTime())

    picker.addLightweightPopupButton("+7 Days", sevenDays,
        Picker.LightweightPopupButtonPlacement.BELOW_SPINNER)
    hi = Form("Picker", BoxLayout(BoxLayout.Y_AXIS))
    hi.add(picker)
    hi.show()
    # end::the-components-of-codename-one-java-209[]
