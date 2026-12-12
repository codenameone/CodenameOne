# Python twin of graphics-java-057.
from java.com.codename1.ui import Graphics
import math


def snippet(g: Graphics, cX: float, cY: float, r: float, longTickLen: int):
    # tag::graphics-java-057[]
    for i in range(1, 13):
        # Calculate the string width and height so we can center it properly
        numStr = str(i)
        charWidth: int = g.getFont().stringWidth(numStr)
        charHeight: int = g.getFont().getHeight()

        di: float = float(i)  # number as double for easier math

        # Calculate the position along the edge of the clock where the number should
        # be drawn
        # Get the angle from 12 O'Clock to this tick (radians)
        angleFrom12: float = di / 12.0 * 2.0 * math.pi

        # Get the angle from 3 O'Clock to this tick
        # Note: 3 O'Clock corresponds with zero angle in unit circle
        # Makes it easier to do the math.
        angleFrom3: float = math.pi / 2.0 - angleFrom12

        # Get diff between number position and clock center
        tx: int = int(math.cos(angleFrom3) * (r - longTickLen))
        ty: int = int(-math.sin(angleFrom3) * (r - longTickLen))

        # For 6 and 12 we will shift number slightly so they're more even
        if i == 6:
            ty -= charHeight // 2
        elif i == 12:
            ty += charHeight // 2

        # Translate the graphics context by delta between clock center and
        # number position
        g.translate(tx, ty)

        # Draw number at clock center.
        g.drawString(numStr, int(cX) - charWidth // 2, int(cY) - charHeight // 2)

        # Undo translation
        g.translate(-tx, -ty)
    # end::graphics-java-057[]
