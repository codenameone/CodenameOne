"""The writing over the table: each seat's name plate with its stack and what
it just did, the bets, the pot, speech bubbles, the line across the middle at
a showdown, and a strip along the top for the blinds.

It is a transparent component layered over the ``TableView`` and painted
with ``Graphics``, which is the simplest way to put crisp text over a GPU
view. Positions come from the view, which projects its 3D seats to the
screen every frame."""
import math

from java.com.codename1.ui import CN, Component
from java.java.lang import System

from tells.play import art


def format(n):
    """1234567 as "1,234,567"."""
    s = str(int(n))
    b = ""
    for i in range(len(s)):
        if i > 0 and (len(s) - i) % 3 == 0 and s[i - 1] != "-":
            b += ","
        b += s[i]
    return b


def wrap(text, f, width):
    out = []
    line = ""
    for word in text.split(" "):
        tryLine = word if len(line) == 0 else line + " " + word
        if f.stringWidth(tryLine) > width and len(line) > 0:
            out.append(line)
            line = word
        else:
            line = tryLine
    if len(line) > 0:
        out.append(line)
    return out


def _shadowed(g, s, x, y, color):
    g.setColor(0x000000)
    g.setAlpha(170)
    g.drawString(s, x + 2, y + 2)
    g.setAlpha(255)
    g.setColor(color)
    g.drawString(s, x, y)


def _statusColor(status):
    if status.startswith("FOLD"):
        return 0x3a4150
    if status.startswith("ALL"):
        return art.DANGER
    if status.startswith("RAISE") or status.startswith("BET"):
        return art.GOLD
    if status.startswith("WIN"):
        return art.GOOD
    return 0x34507a


def _px(mm):
    return CN.convertToPixels(float(mm))


class Hud(Component):
    def __init__(self, view):
        super().__init__()
        self._view = view
        self._big = None
        self._mid = None
        self._name = None
        self._small = None
        self._top = None
        self._banner = None
        self._bannerUntil = 0
        # Something more to paint: a callable (g, width, height), the
        # trainer's face meter.
        self._overlay = None
        self.setFocusable(False)
        self.getAllStyles().setBgTransparency(0)

    def setTop(self, top):
        """The strip along the top: "Blinds 10/20   Hand 7"."""
        self._top = top

    def banner(self, text):
        """A word across the table for a couple of seconds."""
        self._banner = text
        self._bannerUntil = System.currentTimeMillis() + 2000

    def setOverlay(self, overlay):
        self._overlay = overlay

    def paint(self, g):
        if self._big is None:
            # A desktop window is read from arm's length, not a hand's.
            k = 1.45 if CN.isDesktop() else 1.0
            self._big = art.title(4.4 * k)
            self._mid = art.title(3.3 * k)
            self._name = art.title(2.3 * k)
            self._small = art.body(2.3 * k)
        g.setAntiAliased(True)
        g.setAntiAliasedText(True)
        ox = self.getX()
        oy = self.getY()
        g.translate(ox, oy)
        try:
            self._paintSeats(g)
            self._paintCenter(g)
            self._paintBubbles(g)
            small = self._small
            if self._top is not None:
                g.setFont(small)
                w = small.stringWidth(self._top) + _px(4)
                x = (self.getWidth() - w) // 2
                y = _px(1.5)
                th = small.getHeight() + _px(1.2)
                g.setColor(art.SURFACE)
                g.setAlpha(190)
                g.fillRoundRect(x, y, w, th, th, th)
                g.setAlpha(255)
                g.setColor(art.LINE)
                g.drawRoundRect(x, y, w - 1, th - 1, th, th)
                g.setColor(art.MUTED)
                g.drawString(self._top, x + _px(2), y + (th - small.getHeight()) // 2)
            if self._banner is not None and System.currentTimeMillis() < self._bannerUntil:
                g.setFont(self._big)
                _shadowed(g, self._banner, (self.getWidth() - self._big.stringWidth(self._banner)) // 2,
                          self.getHeight() // 9, art.TEXT)
            if self._overlay is not None:
                self._overlay(g, self.getWidth(), self.getHeight())
        finally:
            g.translate(-ox, -oy)

    def _paintSeats(self, g):
        name = self._name
        small = self._small
        pad = _px(1.2)
        width = self.getWidth()
        height = self.getHeight()
        for i in range(len(self._view.seats)):
            s = self._view.seats[i]
            if not s.present or s.name is None:
                continue
            label = "You" if i == 0 else s.name
            chips = format(s.chips)
            g.setFont(name)
            w = max(name.stringWidth(label), small.stringWidth(chips)) + pad * 2
            h = name.getHeight() + small.getHeight() + pad
            x = int(s.plateX) - w // 2
            y = int(s.plateY) - h // 2 if i == 0 else int(s.plateY) - h // 10
            x = max(2, min(width - w - 2, x))
            y = max(2, min(height - h - 2, y))
            r = _px(2)
            g.setAlpha(130 if s.folded or s.away else 215)
            g.setColor(art.SURFACE)
            g.fillRoundRect(x, y, w, h, r, r)
            g.setAlpha(255)
            if s.turn:
                # A gold ring that breathes while they think.
                g.setColor(art.GOLD)
                g.setAlpha(170 + int(math.sin(System.currentTimeMillis() / 220.0) * 70))
                g.drawRoundRect(x - 2, y - 2, w + 3, h + 3, r + 2, r + 2)
                g.drawRoundRect(x - 1, y - 1, w + 1, h + 1, r + 1, r + 1)
                g.setAlpha(255)
            else:
                g.setColor(art.LINE)
                g.drawRoundRect(x, y, w - 1, h - 1, r, r)
            g.setAlpha(120 if s.folded or s.away else 255)
            g.setColor(art.TEXT)
            g.drawString(label, x + (w - name.stringWidth(label)) // 2, y + pad // 2)
            g.setFont(small)
            g.setColor(art.GOLD)
            g.drawString(chips, x + (w - small.stringWidth(chips)) // 2, y + pad // 2 + name.getHeight())
            g.setAlpha(255)
            status = "AWAY" if s.away else s.status
            if status is not None:
                g.setFont(small)
                sw = small.stringWidth(status) + pad
                sx = x + (w - sw) // 2
                sy = y + h + 2
                sh = small.getHeight()
                g.setColor(_statusColor(status))
                g.setAlpha(230)
                g.fillRoundRect(sx, sy, sw, sh, sh, sh)
                g.setAlpha(255)
                g.setColor(art.BG if status.startswith("RAISE") or status.startswith("BET") else art.TEXT)
                g.drawString(status, sx + pad // 2, sy)
            if s.bet > 0:
                b = format(s.bet)
                g.setFont(small)
                _shadowed(g, b, int(s.betX) - small.stringWidth(b) // 2, int(s.betY), art.TEXT)

    def _paintCenter(self, g):
        view = self._view
        small = self._small
        if view.pot > 0:
            p = "Pot " + format(view.pot)
            g.setFont(small)
            _shadowed(g, p, int(view.potX) - small.stringWidth(p) // 2, int(view.potY), art.GOLD_LIGHT)
        line = view.headline
        if line is not None:
            # The biggest face that fits across the screen with a margin.
            f = self._big
            room = self.getWidth() - _px(8)
            if f.stringWidth(line) > room:
                f = self._mid
            if f.stringWidth(line) > room:
                f = self._name
            g.setFont(f)
            w = f.stringWidth(line) + _px(4)
            x = (self.getWidth() - w) // 2
            y = self.getHeight() * 2 // 5
            lh = f.getHeight() + _px(2)
            g.setColor(art.BG)
            g.setAlpha(200)
            g.fillRoundRect(x, y, w, lh, lh, lh)
            g.setAlpha(255)
            g.setColor(art.GOLD)
            g.drawRoundRect(x, y, w - 1, lh - 1, lh, lh)
            g.setColor(art.TEXT)
            g.drawString(line, x + _px(2), y + (lh - f.getHeight()) // 2)

    def _paintBubbles(self, g):
        name = self._name
        pad = _px(1.4)
        mx = max(_px(30), self.getWidth() // 2)
        for i in range(1, len(self._view.seats)):
            s = self._view.seats[i]
            text = s.bubble
            if text is None or not s.present:
                continue
            g.setFont(name)
            lines = wrap(text, name, mx - pad * 2)
            w = 0
            for ln in lines:
                w = max(w, name.stringWidth(ln))
            w += pad * 2
            h = len(lines) * name.getHeight() + pad
            x = max(4, min(self.getWidth() - w - 4, int(s.plateX) - w // 2))
            y = max(4, int(s.plateY) - h - _px(9))
            g.setColor(0xf6f5f2)
            g.fillRoundRect(x, y, w, h, pad * 2, pad * 2)
            tail = int(max(x + 12, min(x + w - 12, s.plateX)))
            g.fillTriangle(tail - 8, y + h - 1, tail + 8, y + h - 1, tail, y + h + 12)
            g.setColor(art.BG)
            for k in range(len(lines)):
                g.drawString(lines[k], x + pad, y + pad // 2 + k * name.getHeight())
