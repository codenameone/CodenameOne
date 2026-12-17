# Python twin of graphics-java-062.
from java.com.codename1.ui import Component
from java.java.lang import System
from java.java.util import Date


class AnalogClock(Component):
    def __init__(self):
        super().__init__()
        self.currentTime = Date()
        self.lastRenderedTime = 0

    # tag::graphics-java-062[]
    def animate(self):
        now = System.currentTimeMillis()
        if now // 1000 != self.lastRenderedTime // 1000:
            self.currentTime.setTime(now)
            self.lastRenderedTime = now
            return True
        return False
    # end::graphics-java-062[]
