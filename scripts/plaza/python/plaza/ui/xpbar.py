"""The reader's level and how far it is to the next, in the home screen's title
bar: a chip with the level, a track that fills, and the points as they arrive
rising out of it.

The fill eases to its new length rather than jumping, so a stream of small
gains reads as the bar growing; reaching a level runs it to the end, starts it
again from empty and makes the chip glow for a moment."""
import time

from java.com.codename1.ui import CN, Component
from java.com.codename1.ui.geom import Dimension

from plaza.feed import network
from plaza.ui import lang, xp

_EASE_MILLIS = 650
_RISE_MILLIS = 1100


def _now():
    return int(time.time() * 1000)


class XpBar(Component):
    def __init__(self):
        super().__init__()
        self.setUIID("PzXp")
        self.setName("xp")
        self._shown = -1.0
        self._from = 0.0
        self._to = 0.0
        self._easing = 0
        self._wrap = False
        self._risen = 0
        self._rising = 0
        self._glowing = 0
        self._listener = self._changed

    def initComponent(self):
        super().initComponent()
        xp.listen(self._listener)
        f = self.getComponentForm()
        if f is not None:
            f.registerAnimated(self)

    def deinitialize(self):
        xp.forget(self._listener)
        f = self.getComponentForm()
        if f is not None:
            f.deregisterAnimated(self)
        super().deinitialize()

    def _changed(self, gained, levelled):
        now = _now()
        self._from = self._current(now)
        self._to = xp.progress(xp.points())
        self._wrap = levelled
        self._easing = now
        self._risen = gained
        self._rising = now
        if levelled:
            self._glowing = now

    def _current(self, now):
        if self._shown < 0:
            self._shown = xp.progress(xp.points())
            self._from = self._shown
            self._to = self._shown
            return self._shown
        if self._easing == 0:
            return self._to
        t = min(1.0, (now - self._easing) / float(_EASE_MILLIS))
        eased = 1.0 - (1.0 - t) * (1.0 - t) * (1.0 - t)
        if self._wrap:
            # To the end of the old level in the first half, then from empty.
            if eased < 0.5:
                return self._from + (1.0 - self._from) * eased * 2.0
            return self._to * (eased - 0.5) * 2.0
        return self._from + (self._to - self._from) * eased

    def animate(self):
        now = _now()
        moving = ((self._easing != 0 and now - self._easing < _EASE_MILLIS + 50)
                  or (self._rising != 0 and now - self._rising < _RISE_MILLIS)
                  or (self._glowing != 0 and now - self._glowing < 1600))
        if not moving:
            self._easing = 0
        return moving

    def calcPreferredSize(self):
        style = self.getStyle()
        return Dimension(CN.convertToPixels(34.0) + style.getHorizontalPadding(),
                         CN.convertToPixels(7.5) + style.getVerticalPadding())

    def paint(self, g):
        style = self.getStyle()
        now = _now()
        self._shown = self._current(now)
        x = self.getX() + style.getPaddingLeftNoRTL()
        y = self.getY() + style.getPaddingTop()
        w = self.getWidth() - style.getHorizontalPadding()
        h = self.getHeight() - style.getVerticalPadding()
        if w <= 0 or h <= 0:
            return
        points = xp.points()
        level = xp.level(points)
        primary = network.primary()
        alpha = g.getAlpha()
        g.setAntiAliased(True)
        font = style.getFont()
        g.setFont(font)
        # The chip: the level number in a disc of the network's colour, at the
        # start of the line -- the right in Hebrew, where the track fills from
        # the right as well.
        rtl = self.isRTL()
        chip = h
        chipX = x + w - chip if rtl else x
        glow = 0.0 if self._glowing == 0 else max(0.0, 1.0 - (now - self._glowing) / 1600.0)
        if glow > 0.0:
            halo = int(chip * (1.0 + 0.5 * glow))
            g.setColor(0xffc83d)
            g.setAlpha(int(160 * glow))
            g.fillArc(chipX + chip // 2 - halo // 2, y + chip // 2 - halo // 2, halo, halo, 0, 360)
            g.setAlpha(alpha)
        g.setColor(0xf5a400 if glow > 0.0 else primary)
        g.fillArc(chipX, y, chip, chip, 0, 360)
        g.setColor(0xffffff)
        number = str(level)
        g.drawString(number, chipX + (chip - font.stringWidth(number)) // 2, y + (chip - font.getHeight()) // 2)
        # The name and the points, over a track that fills.
        gap = chip + CN.convertToPixels(1.6)
        left = x if rtl else x + gap
        width = max(1, w - gap)
        track = max(4, CN.convertToPixels(1.4))
        trackY = y + h - track - CN.convertToPixels(0.6)
        if glow > 0.0:
            words = lang.tr("Level up!") + " " + xp.name(level)
        elif xp.next(points) <= points:
            # The top level has no next one to count towards.
            words = xp.name(level) + "  " + str(points) + " XP"
        else:
            words = xp.name(level) + "  " + str(points) + " / " + str(xp.next(points)) + " XP"
        g.setColor(style.getFgColor())
        g.drawString(words, left + width - font.stringWidth(words) if rtl else left,
                     trackY - font.getHeight() - CN.convertToPixels(0.4))
        g.setColor(0xe2e8f0)
        g.fillRoundRect(left, trackY, width, track, track, track)
        filled = int(width * max(0.0, min(1.0, self._shown)))
        if filled > 0:
            g.setColor(0xf5a400 if glow > 0.0 else primary)
            bar = max(track, filled)
            g.fillRoundRect(left + width - bar if rtl else left, trackY, bar, track, track, track)
        # The points just earned, rising from the end of the fill and fading.
        if self._rising != 0 and now - self._rising < _RISE_MILLIS:
            t = (now - self._rising) / float(_RISE_MILLIS)
            plus = "+" + str(self._risen)
            g.setColor(0x16a34a)
            g.setAlpha(int(255 * (1.0 - t)))
            if rtl:
                px = max(left, left + width - filled - font.stringWidth(plus))
            else:
                px = min(left + filled, x + w - font.stringWidth(plus))
            g.drawString(plus, px, trackY - font.getHeight() - int(CN.convertToPixels(4.0) * t))
            g.setAlpha(alpha)
