"""Rings that grow from a dot and fade: someone is being called."""
import time

from java.com.codename1.ui import CN, Component
from java.com.codename1.ui.geom import Dimension

_PERIOD_MILLIS = 1800
_RINGS = 3


class Pulse(Component):
    def __init__(self):
        super().__init__()
        self.setUIID("PlPulse")

    def initComponent(self):
        super().initComponent()
        form = self.getComponentForm()
        if form is not None:
            form.registerAnimated(self)

    def deinitialize(self):
        form = self.getComponentForm()
        if form is not None:
            form.deregisterAnimated(self)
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
        now = int(time.time() * 1000) % _PERIOD_MILLIS
        for ring in range(_RINGS):
            # Each ring is a third of the way behind the one before it, and
            # fades as it grows.
            part = ((now + ring * _PERIOD_MILLIS // _RINGS) % _PERIOD_MILLIS) / float(_PERIOD_MILLIS)
            size = dot + int((side - dot) * part)
            g.setAlpha(int(90 * (1.0 - part)))
            g.fillArc(centerX - size // 2, centerY - size // 2, size, size, 0, 360)
        g.setAlpha(alpha)
        g.fillArc(centerX - dot // 2, centerY - dot // 2, dot, dot, 0, 360)
