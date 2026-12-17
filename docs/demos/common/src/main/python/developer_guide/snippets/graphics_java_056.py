# Python twin of graphics-java-056.
from java.com.codename1.ui import Graphics, Stroke
from java.com.codename1.ui.geom import GeneralPath
import math


def snippet(g: Graphics, r: float, cX: float, cY: float, tickLen: int, medTickLen: int,
            longTickLen: int, tickColor: int, tickStroke: Stroke):
    # tag::graphics-java-056[]
    # a fresh path each repaint, otherwise the segments accumulate
    ticksPath = GeneralPath()
    # Draw a tick for each "second" (1 through 60)
    for i in range(1, 61):
        # default tick length is short
        length: int = tickLen
        if i % 15 == 0:
            # Longest tick on quarters (every 15 ticks)
            length = longTickLen
        elif i % 5 == 0:
            # Medium ticks on the '5's (every 5 ticks)
            length = medTickLen

        di: float = float(i)  # tick num as double for easier math

        # Get the angle from 12 O'Clock to this tick (radians)
        angleFrom12: float = di / 60.0 * 2.0 * math.pi

        # Get the angle from 3 O'Clock to this tick
        # Note: 3 O'Clock corresponds with zero angle in unit circle
        # Makes it easier to do the math.
        angleFrom3: float = math.pi / 2.0 - angleFrom12

        # Move to the outer edge of the circle at correct position
        # for this tick.
        ticksPath.moveTo(
                float(cX + math.cos(angleFrom3) * r),
                float(cY - math.sin(angleFrom3) * r)
        )

        # Draw line inward along radius for length of tick mark
        ticksPath.lineTo(
                float(cX + math.cos(angleFrom3) * (r - length)),
                float(cY - math.sin(angleFrom3) * (r - length))
        )

    # Draw the full shape onto the graphics context.
    g.setColor(tickColor)
    g.drawShape(ticksPath, tickStroke)
    # end::graphics-java-056[]
