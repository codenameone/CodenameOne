"""A countdown drawn as a ring of dots, with the seconds left in its middle."""
import math
import time

from java.com.codename1.ui import CN, Component
from java.com.codename1.ui.geom import Dimension
from java.com.codename1.ui.plaf import UIManager


def _now():
    return int(time.time() * 1000)


class Ring(Component):
    def __init__(self):
        super().__init__()
        self.endsAt = 0
        self.total = 1
        self.shown = -1
        self.setUIID("PlRing")

    def start(self, seconds, of):
        self.total = max(1, max(seconds, of))
        self.endsAt = _now() + seconds * 1000
        self.repaint()

    def secondsLeft(self):
        left = self.endsAt - _now()
        return 0 if left <= 0 else (left + 999) // 1000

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
        running = self.endsAt > _now() or self.shown != 0
        self.shown = self.secondsLeft()
        return running

    def calcPreferredSize(self):
        style = self.getStyle()
        side = CN.convertToPixels(10.5)
        return Dimension(side + style.getHorizontalPadding(), side + style.getVerticalPadding())

    def paint(self, g):
        style = self.getStyle()
        track = UIManager.getInstance().getComponentStyle("PlRingTrack").getFgColor()
        side = min(self.getWidth() - style.getHorizontalPadding(), self.getHeight() - style.getVerticalPadding())
        if side <= 0:
            return
        centerX = self.getX() + self.getWidth() // 2
        centerY = self.getY() + self.getHeight() // 2
        stroke = max(2, CN.convertToPixels(0.9))
        radius = (side - stroke) // 2
        left = max(0, self.endsAt - _now())
        part = min(1.0, left / (self.total * 1000.0))
        # The ring as dots around the circle, the first at the top and going
        # clockwise: enough of them that they join up.
        g.setAntiAliased(True)
        dots = max(60, int(2 * math.pi * radius / max(1, stroke // 2)))
        lit = int(math.floor(dots * part + 0.5))
        for dot in range(dots):
            angle = 2 * math.pi * dot / dots
            x = centerX + int(math.floor(math.sin(angle) * radius + 0.5))
            y = centerY - int(math.floor(math.cos(angle) * radius + 0.5))
            g.setColor(style.getFgColor() if dot < lit else track)
            g.fillArc(x - stroke // 2, y - stroke // 2, stroke, stroke, 0, 360)
        text = str(self.secondsLeft())
        font = style.getFont()
        g.setFont(font)
        g.setColor(style.getFgColor())
        g.drawString(text, centerX - font.stringWidth(text) // 2, centerY - font.getHeight() // 2)
