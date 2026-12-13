# Python twin of graphics-java-012.
from java.com.codename1.ui import Component
from java.java.util import Date


# tag::graphics-java-012[]
class AnalogClock(Component):
    def __init__(self):
        super().__init__()
        self.currentTime = Date()

    def paintBackground(self, g):
        # Draw the clock in this method
        pass
# end::graphics-java-012[]
