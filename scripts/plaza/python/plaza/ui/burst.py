"""The reward for a tap: a few copies of an icon fly out of the button that was
pressed, a ring opens around it and everything fades, in about half a second.

It is painted on the form's glass pane, like ``Confetti``, so it covers the
screen without moving a single component -- the bar below stays exactly where
it was, which is what keeps a feed from twitching under the thumb."""
import math
import random
import time

from java.com.codename1.ui import Display, Font, FontImage, Painter
from java.com.codename1.ui.animations import Animation

_DURATION = 650


def _now():
    return int(time.time() * 1000)


class _Tick(Animation):
    """The Java original is one class that is a Painter and an Animation; a
    Python class can be only one Java interface (GAPS.md), so the clock is an
    object of its own."""

    def __init__(self, burst):
        super().__init__()
        self._burst = burst

    def animate(self):
        return self._burst.step()

    def paint(self, g):
        pass


class Burst(Painter):
    def __init__(self, form, icon, color, cx, cy, count, hero):
        super().__init__()
        self._form = form
        self._previous = form.getGlassPane()
        self._icon = icon
        self._color = color
        self._cx = cx
        self._cy = cy
        self._hero = hero
        self._start = _now()
        self._finished = False
        self.tick = _Tick(self)
        self._dx = []
        self._dy = []
        self._spin = []
        reach = Display.getInstance().convertToPixels(14.0 if hero else 7.0)
        for i in range(count):
            angle = -math.pi / 2 + (random.random() - 0.5) * math.pi * 1.5
            distance = reach * (0.55 + random.random() * 0.45)
            self._dx.append(math.cos(angle) * distance)
            self._dy.append(math.sin(angle) * distance)
            self._spin.append((random.random() - 0.5) * 0.6)
        material = FontImage.getMaterialDesignFont()
        self._small = material.derive(Display.getInstance().convertToPixels(4.0 if hero else 2.4), Font.STYLE_PLAIN)
        self._big = material.derive(Display.getInstance().convertToPixels(22.0 if hero else 5.0), Font.STYLE_PLAIN)

    def step(self):
        if self._finished:
            return False
        if _now() - self._start >= _DURATION:
            self._finished = True
            self._form.deregisterAnimated(self.tick)
            if self._form.getGlassPane() is self:
                self._form.setGlassPane(self._previous)
        self._form.repaint()
        return False

    def paint(self, g, rect=None):
        if self._previous is not None:
            self._previous.paint(g, rect)
        t = min(1.0, (_now() - self._start) / float(_DURATION))
        # Out fast, then drift: an ease-out cubic.
        out = 1.0 - (1.0 - t) * (1.0 - t) * (1.0 - t)
        alpha = g.getAlpha()
        aa = g.isAntiAliased()
        g.setAntiAliased(True)
        g.setColor(self._color)
        glyph = str(self._icon)
        cx = self._cx
        cy = self._cy
        # The ring.
        ring = int(Display.getInstance().convertToPixels(18.0 if self._hero else 5.0) * out)
        g.setAlpha(int(160 * (1.0 - t)))
        g.drawArc(cx - ring, cy - ring, ring * 2, ring * 2, 0, 360)
        # The swell: bigger than life, then back and gone.
        swell = t / 0.35 * 1.15 if t < 0.35 else 1.15 - (t - 0.35) * 0.4
        g.setAlpha(int(255 * (1.0 - t) * (0.9 if self._hero else 0.75)))
        g.setFont(self._big)
        w = self._big.stringWidth(glyph)
        h = self._big.getHeight()
        if self._hero:
            scale = max(0.05, swell)
            g.scale(scale, scale)
            g.drawString(glyph, int(cx / scale - w / 2.0), int(cy / scale - h / 2.0))
            g.resetAffine()
        g.setFont(self._small)
        sw = self._small.stringWidth(glyph)
        sh = self._small.getHeight()
        for i in range(len(self._dx)):
            px = int(cx + self._dx[i] * out + self._spin[i] * 40 * t)
            py = int(cy + self._dy[i] * out + t * t * Display.getInstance().convertToPixels(3.0))
            g.setAlpha(int(255 * (1.0 - t)))
            g.drawString(glyph, px - sw // 2, py - sh // 2)
        g.setAlpha(alpha)
        g.setAntiAliased(aa)


def _start(burst):
    burst._form.setGlassPane(burst)
    burst._form.registerAnimated(burst.tick)
    burst._form.repaint()


def fromComponent(source, icon, color):
    """Fires out of a component, in its colour."""
    f = None if source is None else source.getComponentForm()
    if f is None:
        return
    x = source.getAbsoluteX() - f.getAbsoluteX() + source.getWidth() // 4
    y = source.getAbsoluteY() - f.getAbsoluteY() + source.getHeight() // 2
    _start(Burst(f, icon, color, x, y, 7, False))


def over(target, icon, color):
    """The big one: an icon that swells in the middle of a component and goes,
    as a double tap on a picture does."""
    f = None if target is None else target.getComponentForm()
    if f is None:
        return
    x = target.getAbsoluteX() - f.getAbsoluteX() + target.getWidth() // 2
    y = target.getAbsoluteY() - f.getAbsoluteY() + target.getHeight() // 2
    _start(Burst(f, icon, color, x, y, 10, True))
