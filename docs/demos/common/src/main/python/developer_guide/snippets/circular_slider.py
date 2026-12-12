# Python twin of circular-slider.
from java.com.codename1.components import CircularSlider
from java.com.codename1.io import Log


def snippet():
    # tag::circular-slider[]
    dial = CircularSlider(10, 30)
    dial.setValue(21)
    dial.addActionListener(lambda e: Log.p("Thermostat at " + str(dial.getValue())))
    # end::circular-slider[]
