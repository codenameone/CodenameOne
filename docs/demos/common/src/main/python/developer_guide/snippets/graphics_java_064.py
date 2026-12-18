# Python twin of graphics-java-064.
from java.com.codename1.ui import Component, Form
from java.com.codename1.ui.layouts import BorderLayout


class AnalogClock(Component):
    # the clock as in graphics-java-062 and -063; its drawing is elided here
    def start(self):
        self.getComponentForm().registerAnimated(self)


def snippet():
    # tag::graphics-java-064[]
    clock = AnalogClock()
    # the clock draws to its own bounds and declares no preferred size, so it
    # needs a region that stretches -- in a flow or box layout it would be 0x0
    hi = Form("Clock", BorderLayout())
    hi.add(BorderLayout.CENTER, clock)
    hi.show()
    clock.start()
    # end::graphics-java-064[]
