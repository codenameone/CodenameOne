"""What is written over the page, as if in the margin with a felt pen: the
score, the multiplier, the quills and erasers left, and the two thumb
sticks while they are held.

It is a transparent component layered above the ``ArenaView`` and painted
with ``Graphics``, which is the simplest way to put text over a GPU view."""
import math

from java.com.codename1.ui import CN, Component, Display
from java.java.lang import System

from papercut.play import arena as ar
from papercut.play import art


def format(n):
    """1234567 as "1,234,567"."""
    s = str(int(n))
    b = []
    for i in range(len(s)):
        if i > 0 and (len(s) - i) % 3 == 0:
            b.append(",")
        b.append(s[i])
    return "".join(b)


def _ink(g, s, x, y, colour):
    """Text with a faint offset copy under it: felt pen soaking into paper."""
    g.setColor(colour)
    g.setAlpha(50)
    g.drawString(s, x + 1, y + 2)
    g.setAlpha(255)
    g.drawString(s, x, y)


class Hud(Component):
    def __init__(self, view):
        super().__init__()
        self._view = view
        self._big = None
        self._small = None
        self._tiny = None
        self._showSticks = Display.getInstance().isTouchScreenDevice() and not CN.isDesktop()
        self._banner = None
        self._bannerUntil = 0
        self.setFocusable(False)
        self.getAllStyles().setBgTransparency(0)

    def banner(self, text):
        """A word across the page for a second or two: "Daily sheet", "+1 quill"."""
        self._banner = text
        self._bannerUntil = System.currentTimeMillis() + 1800

    def setShowSticks(self, b):
        self._showSticks = b

    def paint(self, g):
        a = self._view.getArena()
        if a is None:
            return
        if self._big is None:
            self._big = art.title(5.2)
            self._small = art.title(3.4)
            self._tiny = art.body(2.6)
        big = self._big
        small = self._small
        tiny = self._tiny
        aa = g.isAntiAliased()
        g.setAntiAliased(True)
        x0 = self.getX()
        y0 = self.getY()
        f = self.getComponentForm()
        safe = None if f is None else f.getSafeArea()
        left = x0 + CN.convertToPixels(4)
        top = y0 + CN.convertToPixels(2.5)
        if safe is not None and safe.getWidth() > 0:
            left = max(left, safe.getX() + CN.convertToPixels(2))
            top = max(top, safe.getY() + CN.convertToPixels(1))

        # Score, in ink, with the multiplier circled beside it.
        score = format(a.score)
        g.setFont(big)
        _ink(g, score, left, top, 0x262c42)
        sw = big.stringWidth(score)
        g.setFont(small)
        mult = "x" + str(a.multiplier)
        mx = left + sw + CN.convertToPixels(3)
        my = top + (big.getHeight() - small.getHeight()) // 2
        mw = small.stringWidth(mult) + CN.convertToPixels(3)
        g.setColor(0xe0706a)
        g.setAlpha(220)
        for i in range(2):
            g.drawArc(mx - CN.convertToPixels(1.5) + i, my - CN.convertToPixels(0.6) + i, mw,
                      small.getHeight() + CN.convertToPixels(1.2), 0, 360)
        g.setAlpha(255)
        _ink(g, mult, mx, my, 0xc0443c)

        # Quills and erasers left, under the score.
        iy = top + big.getHeight() + CN.convertToPixels(0.5)
        icon = CN.convertToPixels(4.5)
        quill = art.get("quill")
        for i in range(min(a.lives, 8)):
            g.drawImage(quill, left + i * (icon + 4), iy, icon, icon)
        if a.mode != ar.FOLD:
            eraser = art.get("p_eraser")
            ex = left + min(a.lives, 8) * (icon + 4) + CN.convertToPixels(3)
            for i in range(min(a.bombs, 8)):
                g.drawImage(eraser, ex + i * (icon + 4), iy + icon // 6, icon, icon * 5 // 7)
        else:
            g.setFont(tiny)
            _ink(g, str(a.gates) + " gates", left + icon + CN.convertToPixels(3), iy, 0x2f6fa0)

        # The run's clock, top centre, small.
        g.setFont(tiny)
        secs = int(a.time)
        clock = str(secs // 60) + ":" + ("0" if secs % 60 < 10 else "") + str(secs % 60)
        _ink(g, clock, x0 + (self.getWidth() - tiny.stringWidth(clock)) // 2, top, 0x5a6070)

        if self._showSticks:
            self._drawEraserButton(g, a)
            self._drawStick(g, self._view.move, 0x6f9fd8)
            self._drawStick(g, self._view.aim, 0xe0706a)
        if self._banner is not None and System.currentTimeMillis() < self._bannerUntil:
            g.setFont(big)
            bw = big.stringWidth(self._banner)
            _ink(g, self._banner, x0 + (self.getWidth() - bw) // 2, y0 + self.getHeight() // 3, 0x262c42)
        g.setAntiAliased(aa)

    def _drawEraserButton(self, g, a):
        if a.mode == ar.FOLD:
            return
        b = self._view.eraserButton()
        r = int(b[2])
        cx = self.getX() + int(b[0])
        cy = self.getY() + int(b[1])
        g.setColor(0xfaf7ee)
        g.setAlpha(200 if a.bombs > 0 else 90)
        g.fillArc(cx - r, cy - r, r * 2, r * 2, 0, 360)
        g.setColor(0x262c42)
        g.drawArc(cx - r, cy - r, r * 2, r * 2, 0, 360)
        g.setAlpha(255 if a.bombs > 0 else 110)
        eraser = art.get("p_eraser")
        g.drawImage(eraser, cx - r * 2 // 3, cy - r // 2, r * 4 // 3, r)
        g.setAlpha(255)

    def _drawStick(self, g, s, colour):
        if not s.active:
            return
        r = int(self._view.stickRadius())
        cx = self.getX() + int(s.cx)
        cy = self.getY() + int(s.cy)
        g.setColor(colour)
        g.setAlpha(110)
        g.drawArc(cx - r, cy - r, r * 2, r * 2, 0, 360)
        g.drawArc(cx - r + 1, cy - r + 1, r * 2 - 2, r * 2 - 2, 0, 360)
        dx = s.x - s.cx
        dy = s.y - s.cy
        d = math.sqrt(dx * dx + dy * dy)
        if d > r:
            dx = dx / d * r
            dy = dy / d * r
        k = r // 3
        g.setAlpha(170)
        g.fillArc(cx + int(dx) - k, cy + int(dy) - k, k * 2, k * 2, 0, 360)
        g.setAlpha(255)
