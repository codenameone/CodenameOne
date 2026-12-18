# Python twin of graphics-java-063.
from java.com.codename1.ui import Component


class AnalogClock(Component):
    # tag::graphics-java-063[]
    def start(self):
        self.getComponentForm().registerAnimated(self)

    def stop(self):
        self.getComponentForm().deregisterAnimated(self)
    # end::graphics-java-063[]
