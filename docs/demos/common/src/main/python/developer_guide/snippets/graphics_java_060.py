# Python twin of graphics-java-060 (scripts/developer-guide/guide_languages.rb).
import datetime
from java.java.lang import Math
from java.com.codename1.ui import Component, Stroke


def _now():
    # The wall clock in local time, as the Calendar the Java snippet reads gives it.
    now = datetime.datetime.now()
    return now.hour, now.minute, now.second


class _Clock(Component):
    def paintSecondHand(self, g, cX, cY, translatedSecondHand):
        # tag::graphics-java-060[]
        hours, minutes, seconds = _now()
        secondAngle = seconds / 60.0 * 2.0 * Math.PI

        # Get absolute center position of the clock
        absCX = self.getAbsoluteX() + cX - self.getX()
        absCY = self.getAbsoluteY() + cY - self.getY()

        # keep whatever transform the caller had, rather than resetting to none
        originalTransform = g.getTransform()
        g.rotate(float(secondAngle), int(absCX), int(absCY))
        g.setColor(0xff0000)
        g.drawShape(
            translatedSecondHand,
            Stroke(2.0, Stroke.CAP_BUTT, Stroke.JOIN_BEVEL, 1.0)
        )
        g.setTransform(originalTransform)
        # end::graphics-java-060[]
