"""How far through the day a technician is: a ring that fills as jobs are
signed off, with the count in the middle. The arc eases to a new value rather
than jumping, so finishing a job is felt as well as seen."""
from java.com.codename1.ui import CN, Component, Font
from java.com.codename1.ui.geom import Dimension
from java.com.codename1.ui.plaf import UIManager

from fieldline.ui import lang


class DayRing(Component):
    def __init__(self):
        super().__init__()
        self._done = 0
        self._total = 0
        self._shown = 0.0
        self._target = 0.0
        self.setUIID("FlRing")
        self.setFocusable(False)

    def set(self, doneJobs, allJobs):
        self._done = doneJobs
        self._total = allJobs
        self._target = 0.0 if allJobs == 0 else doneJobs / float(allJobs)
        if self.getComponentForm() is not None:
            self.getComponentForm().registerAnimated(self)
        else:
            self._shown = self._target
        self.repaint()

    def initComponent(self):
        super().initComponent()
        if self._shown != self._target:
            self.getComponentForm().registerAnimated(self)

    def deinitialize(self):
        if self.getComponentForm() is not None:
            self.getComponentForm().deregisterAnimated(self)
        super().deinitialize()

    def animate(self):
        delta = self._target - self._shown
        if abs(delta) < 0.004:
            self._shown = self._target
            if self.getComponentForm() is not None:
                self.getComponentForm().deregisterAnimated(self)
            return True
        self._shown += delta * 0.18
        return True

    def calcPreferredSize(self):
        side = CN.convertToPixels(15.0)
        return Dimension(side, side)

    def paint(self, g):
        s = self.getStyle()
        side = min(self.getWidth(), self.getHeight())
        x = self.getX() + (self.getWidth() - side) // 2
        y = self.getY() + (self.getHeight() - side) // 2
        stroke = max(4, side // 9)
        g.setAntiAliased(True)
        track = UIManager.getInstance().getComponentStyle("FlRingTrack").getFgColor()
        g.setColor(track)
        g.fillArc(x, y, side, side, 0, 360)
        g.setColor(s.getFgColor())
        sweep = int(round(360 * self._shown))
        if sweep > 0:
            g.fillArc(x, y, side, side, 90, -sweep)
        inner = side - 2 * stroke
        g.setColor(s.getBgColor())
        g.fillArc(x + stroke, y + stroke, inner, inner, 0, 360)
        big = Font.createTrueTypeFont(Font.NATIVE_MAIN_BOLD, Font.NATIVE_MAIN_BOLD).derive(side * 0.26,
                                                                                           Font.STYLE_BOLD)
        small = Font.createTrueTypeFont(Font.NATIVE_MAIN_REGULAR, Font.NATIVE_MAIN_REGULAR).derive(
            side * 0.12, Font.STYLE_PLAIN)
        count = str(self._done) + "/" + str(self._total)
        caption = lang.tr("done")
        h = big.getHeight() + small.getHeight()
        top = y + (side - h) // 2
        g.setColor(s.getFgColor())
        g.setFont(big)
        g.drawString(count, x + (side - big.stringWidth(count)) // 2, top)
        g.setColor(UIManager.getInstance().getComponentStyle("FlRingCaption").getFgColor())
        g.setFont(small)
        g.drawString(caption, x + (side - small.stringWidth(caption)) // 2, top + big.getHeight())
