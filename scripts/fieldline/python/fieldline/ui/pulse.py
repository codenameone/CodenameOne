""""Still looking": a dot that sends out rings, the way a search does on a
map. It runs for as long as it is on screen.

The colour is the ``WlPulse`` style's text colour.
"""
from java.com.codename1.ui import CN, Component
from java.com.codename1.ui.geom import Dimension
from java.java.lang import System

# How long one ring takes from the dot to the edge.
_PERIOD_MILLIS = 1800
_RINGS = 3


class Pulse(Component):
    def __init__(self):
        super().__init__()
        self.setUIID("WlPulse")

    def initComponent(self):
        super().initComponent()
        f = self.getComponentForm()
        if f is not None:
            f.registerAnimated(self)

    def deinitialize(self):
        f = self.getComponentForm()
        if f is not None:
            f.deregisterAnimated(self)
        super().deinitialize()

    def animate(self):
        return True

    def calcPreferredSize(self):
        style = self.getStyle()
        side = CN.convertToPixels(13.0)
        return Dimension(side + style.getHorizontalPadding(), side + style.getVerticalPadding())

    def paint(self, g):
        style = self.getStyle()
        side = min(self.getWidth() - style.getHorizontalPadding(), self.getHeight() - style.getVerticalPadding())
        if side <= 0:
            return
        centerX = self.getX() + self.getWidth() // 2
        centerY = self.getY() + self.getHeight() // 2
        dot = max(4, CN.convertToPixels(2.0))
        alpha = g.getAlpha()
        g.setAntiAliased(True)
        g.setColor(style.getFgColor())
        now = System.currentTimeMillis() % _PERIOD_MILLIS
        for ring in range(_RINGS):
            # Each ring is a third of the way behind the one before it, and
            # fades as it grows.
            part = ((now + ring * _PERIOD_MILLIS // _RINGS) % _PERIOD_MILLIS) / float(_PERIOD_MILLIS)
            size = dot + int((side - dot) * part)
            g.setAlpha(int(90 * (1.0 - part)))
            g.fillArc(centerX - size // 2, centerY - size // 2, size, size, 0, 360)
        g.setAlpha(alpha)
        g.fillArc(centerX - dot // 2, centerY - dot // 2, dot, dot, 0, 360)
