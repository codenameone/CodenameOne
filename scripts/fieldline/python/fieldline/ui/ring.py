"""A countdown drawn as a ring that empties, with the seconds left inside it.

The colours are two styles' text colours: ``WlRing`` for the part of the ring
still left and ``WlRingTrack`` for the part used up. Neither has a
background, so whatever the ring sits on shows through its middle.
"""
import math

from java.com.codename1.ui import CN, Component
from java.com.codename1.ui.geom import Dimension
from java.com.codename1.ui.plaf import UIManager
from java.java.lang import System


class Ring(Component):
    def __init__(self):
        super().__init__()
        self._endsAt = 0
        self._total = 1
        self._shown = -1
        self.setUIID("WlRing")

    def start(self, seconds, of):
        """Starts counting down from ``seconds``, of a count that began at
        ``of``."""
        self._total = max(1, max(seconds, of))
        self._endsAt = System.currentTimeMillis() + seconds * 1000
        self.repaint()

    def secondsLeft(self):
        """The whole seconds left, never less than none."""
        left = self._endsAt - System.currentTimeMillis()
        return 0 if left <= 0 else (left + 999) // 1000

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
        # Repaints while the count is running, which is what makes the ring
        # shrink smoothly and not a second at a time.
        running = self._endsAt > System.currentTimeMillis() or self._shown != 0
        self._shown = self.secondsLeft()
        return running

    def calcPreferredSize(self):
        style = self.getStyle()
        side = CN.convertToPixels(10.5)
        return Dimension(side + style.getHorizontalPadding(), side + style.getVerticalPadding())

    def paint(self, g):
        style = self.getStyle()
        track = UIManager.getInstance().getComponentStyle("WlRingTrack").getFgColor()
        side = min(self.getWidth() - style.getHorizontalPadding(), self.getHeight() - style.getVerticalPadding())
        if side <= 0:
            return
        centerX = self.getX() + self.getWidth() // 2
        centerY = self.getY() + self.getHeight() // 2
        stroke = max(2, CN.convertToPixels(0.9))
        radius = (side - stroke) // 2
        left = max(0, self._endsAt - System.currentTimeMillis())
        part = min(1.0, left / (self._total * 1000.0))

        # The ring as dots around the circle, the first at the top and going
        # clockwise: enough of them that they join up.
        g.setAntiAliased(True)
        dots = max(60, int(2 * math.pi * radius / max(1, stroke // 2)))
        lit = int(math.floor(dots * part + 0.5))
        half = stroke // 2
        for dot in range(dots):
            angle = 2 * math.pi * dot / dots
            x = centerX + int(math.floor(math.sin(angle) * radius + 0.5))
            y = centerY - int(math.floor(math.cos(angle) * radius + 0.5))
            g.setColor(style.getFgColor() if dot < lit else track)
            g.fillArc(x - half, y - half, stroke, stroke, 0, 360)

        words = str(self.secondsLeft())
        font = style.getFont()
        g.setFont(font)
        g.setColor(style.getFgColor())
        g.drawString(words, centerX - font.stringWidth(words) // 2, centerY - font.getHeight() // 2)
