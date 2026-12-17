# Python twin of the-components-of-codename-one-java-122.
from java.com.codename1.ui import Display, Form
from java.com.codename1.ui.layouts import BoxLayout
from java.com.codename1.ui.spinner import Picker
from java.java.util import Date


def snippet():
    # tag::the-components-of-codename-one-java-122[]
    hi = Form("Picker", BoxLayout(BoxLayout.Y_AXIS))
    datePicker = Picker()
    datePicker.setType(Display.PICKER_TYPE_DATE)
    dateTimePicker = Picker()
    dateTimePicker.setType(Display.PICKER_TYPE_DATE_AND_TIME)
    timePicker = Picker()
    timePicker.setType(Display.PICKER_TYPE_TIME)
    stringPicker = Picker()
    stringPicker.setType(Display.PICKER_TYPE_STRINGS)
    durationPicker = Picker()
    durationPicker.setType(Display.PICKER_TYPE_DURATION)
    minuteDurationPicker = Picker()
    minuteDurationPicker.setType(Display.PICKER_TYPE_DURATION_MINUTES)
    hourDurationPicker = Picker()
    hourDurationPicker.setType(Display.PICKER_TYPE_DURATION_HOURS)

    datePicker.setDate(Date())
    dateTimePicker.setDate(Date())
    timePicker.setTime(10 * 60)  # 10:00AM = Minutes since midnight
    stringPicker.setStrings("A Game of Thrones", "A Clash Of Kings", "A Storm Of Swords", "A Feast For Crows",
        "A Dance With Dragons", "The Winds of Winter", "A Dream of Spring")
    stringPicker.setSelectedString("A Game of Thrones")

    (hi.add(datePicker).add(dateTimePicker).add(timePicker)
        .add(stringPicker).add(durationPicker)
        .add(minuteDurationPicker).add(hourDurationPicker))
    hi.show()
    # end::the-components-of-codename-one-java-122[]
