# Python twin of graphics-java-061 (scripts/developer-guide/guide_languages.rb).
import datetime
from java.java.lang import Math
from java.com.codename1.ui import Component, Transform
from java.com.codename1.ui.geom import GeneralPath


def _now():
    # The wall clock in local time, as the Calendar the Java snippet reads gives it.
    now = datetime.datetime.now()
    return now.hour, now.minute, now.second


class _Clock(Component):
    def paintMinuteAndHourHands(self, g, cX, cY, r, tickLen, longTickLen, absCX, absCY):
        # tag::graphics-java-061[]
        hours, minutes, seconds = _now()

        # Draw the minute hand
        minuteHand = GeneralPath()
        minuteHand.moveTo(float(cX), float(cY))
        minuteHand.lineTo(float(cX) + 6, float(cY))
        minuteHand.lineTo(float(cX) + 2, float(cY - (r - tickLen)))
        minuteHand.lineTo(float(cX) - 2, float(cY - (r - tickLen)))
        minuteHand.lineTo(float(cX) - 6, float(cY))
        minuteHand.closePath()

        # Translate the minute hand slightly down so it overlaps the center
        translatedMinuteHand = minuteHand.createTransformedShape(
            Transform.makeTranslation(0.0, 5.0)
        )

        minute = float(minutes) + float(seconds) / 60.0
        minuteAngle = minute / 60.0 * 2.0 * Math.PI

        # Rotate and draw the minute hand, keeping the caller's transform
        beforeMinuteHand = g.getTransform()
        g.rotate(float(minuteAngle), int(absCX), int(absCY))
        g.setColor(0x000000)
        g.fillShape(translatedMinuteHand)
        g.setTransform(beforeMinuteHand)

        # Draw the hour hand
        hourHand = GeneralPath()
        hourHand.moveTo(float(cX), float(cY))
        hourHand.lineTo(float(cX) + 4, float(cY))
        hourHand.lineTo(float(cX) + 1, float(cY - (r - longTickLen) * 0.75))
        hourHand.lineTo(float(cX) - 1, float(cY - (r - longTickLen) * 0.75))
        hourHand.lineTo(float(cX) - 4, float(cY))
        hourHand.closePath()

        translatedHourHand = hourHand.createTransformedShape(
            Transform.makeTranslation(0.0, 5.0)
        )

        hour = float(hours % 12) + float(minutes) / 60.0
        angle = hour / 12.0 * 2.0 * Math.PI
        beforeHourHand = g.getTransform()
        g.rotate(float(angle), int(absCX), int(absCY))
        g.setColor(0x000000)
        g.fillShape(translatedHourHand)
        g.setTransform(beforeHourHand)
        # end::graphics-java-061[]
