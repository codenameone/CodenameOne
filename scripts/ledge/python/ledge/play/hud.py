"""The strip over a run: hearts on the left, coins, the gem and the clock on
the right, all drawn with the game's own art so it reads as part of the
world rather than a form laid over it."""
from java.com.codename1.ui import CN, Component, Font
from java.com.codename1.ui.geom import Dimension
from java.com.codenameone.examples.ledge.levels import LevelPack, Scoring
from java.java.lang import System

from ledge.play.ledgeart import LedgeArt
from ledge.ui import ui


def _half(n):
    # Java's int division truncates toward zero; Python's // floors.
    return int(n / 2)


class Hud(Component):
    def __init__(self, view):
        super().__init__()
        self._view = view
        self._font = None
        self._rightInset = 0
        self._banner = None
        self._bannerUntil = 0
        self._paintedTick = -1
        self._bannerShown = False
        self.setFocusable(False)
        self._heart = LedgeArt.image("item_heart")
        self._coin = LedgeArt.image("item_coin").subImage(0, 0, LedgeArt.CELL, LedgeArt.CELL, True)
        self._gem = LedgeArt.image("item_gem").subImage(0, 0, LedgeArt.CELL, LedgeArt.CELL, True)
        self._key = LedgeArt.image("item_key")
        self.setUIID("Hud")

    # The clock and the banner change with time, not with an event, so the strip
    # asks to be repainted whenever the shown tick moves or the banner expires.
    # Nothing else repaints it while the player stands still.
    def initComponent(self):
        super().initComponent()
        if self.getComponentForm() is not None:
            self.getComponentForm().registerAnimated(self)

    def deinitialize(self):
        if self.getComponentForm() is not None:
            self.getComponentForm().deregisterAnimated(self)
        super().deinitialize()

    def animate(self):
        w = self._view.getWorld()
        t = -1 if w is None else w.getTick()
        bannerNow = self._banner is not None and System.currentTimeMillis() < self._bannerUntil
        if t != self._paintedTick or bannerNow != self._bannerShown:
            self._paintedTick = t
            self._bannerShown = bannerNow
            return True
        return False

    def setRightInset(self, px):
        """Keeps the right-hand readouts clear of a button in that corner."""
        self._rightInset = px

    def banner(self, text):
        """Shows a line across the top for a few seconds, the level's name as it
        starts."""
        self._banner = text
        self._bannerUntil = System.currentTimeMillis() + 2600
        self.repaint()

    @staticmethod
    def format(n):
        """Formats a score with thin grouping, ``12 345``."""
        s = str(abs(n))
        b = ""
        for i in range(len(s)):
            if i > 0 and (len(s) - i) % 3 == 0:
                b += " "
            b += s[i]
        return ("-" if n < 0 else "") + b

    def _fontOf(self):
        if self._font is None:
            px = max(14, CN.convertToPixels(4.2))
            ttf = Font.createTrueTypeFont("Lilita One", "LilitaOne-Regular.ttf") if Font.isTrueTypeFileSupported() else None
            if ttf is not None:
                self._font = ttf.derive(float(px), Font.STYLE_PLAIN)
            else:
                self._font = Font.createSystemFont(Font.FACE_SYSTEM, Font.STYLE_BOLD, Font.SIZE_LARGE)
        return self._font

    def paint(self, g):
        w = self._view.getWorld()
        p = w.getPlayer()
        f = self._fontOf()
        g.setFont(f)
        g.setAntiAliased(True)
        g.setAntiAliasedText(True)
        icon = int(f.getHeight() * 1.15)
        pad = CN.convertToPixels(3.0)
        top = self.getY() + pad + self._safeTop()
        x = self.getX() + pad
        hp = p.getHealth().getCurrent() if p is not None and p.getHealth() is not None else 0
        mx = p.getHealth().max if p is not None and p.getHealth() is not None else 0
        for i in range(mx):
            g.setAlpha(255 if i < hp else 70)
            g.drawImage(self._heart, x, top, icon, icon)
            x += icon * 9 // 10
        g.setAlpha(255)
        x += icon // 2
        if w.getLives() > 0 and w.getLives() < 100:
            Hud._shadowed(g, "x" + str(w.getLives()), x, top + _half(icon - f.getHeight()))
        for i in range(w.getKeys().size()):
            g.drawImage(self._key, x + f.stringWidth("x00") + i * icon, top, icon, icon)
        # right side, laid out from the edge in; the clock gets a line of its
        # own, centred, so a phone held upright never runs the two sides into
        # each other
        time = Scoring.time(w.getTick())
        rx = self.getX() + self.getWidth() - pad - self._rightInset
        gems = LevelPack.GEMS[self._view.getLevelIndex()] if self._view.getLevelIndex() >= 0 else 0
        if gems > 0:
            rx -= icon
            g.setAlpha(255 if w.getSecrets() > 0 else 80)
            g.drawImage(self._gem, rx, top, icon, icon)
            g.setAlpha(255)
            rx -= pad
        coins = str(w.getCoins())
        rx -= f.stringWidth(coins) + pad
        Hud._shadowed(g, coins, rx, top + _half(icon - f.getHeight()))
        rx -= icon + pad // 3
        g.drawImage(self._coin, rx, top, icon, icon)
        clockY = top + icon + pad // 2
        Hud._shadowed(g, time, self.getX() + _half(self.getWidth() - f.stringWidth("0:00.00")), clockY)
        if self._banner is not None and System.currentTimeMillis() < self._bannerUntil:
            bw = f.stringWidth(self._banner)
            Hud._shadowed(g, self._banner, self.getX() + _half(self.getWidth() - bw), clockY + f.getHeight() + pad)
        else:
            self._banner = None
            lead = self.lead(w)
            if lead is not None:
                Hud._shadowed(g, lead, self.getX() + _half(self.getWidth() - f.stringWidth(lead)),
                              clockY + f.getHeight() + pad)

    def lead(self, w):
        """How far the hero is ahead of the ghost being raced, in tiles, or None
        when there is no race. Distance rather than time: the two runs share a
        clock, so the gap between them is where each one is now."""
        ghosts = self._view.getGhostWorlds()
        if ghosts.isEmpty() or w.getPlayer() is None:
            return None
        gw = ghosts.get(0)
        if gw.isComplete():
            return None if w.isComplete() else "Ghost is home"
        if gw.getPlayer() is None:
            return None
        tile = w.getGrid().getTileSize()
        gap = w.getPlayer().getBody().x - gw.getPlayer().getBody().x
        # tenths of a tile, rounded half away from zero
        tenths = (abs(gap) * 10 + tile // 2) // tile
        # a tile reads as a metre, the unit players think in
        n = str(tenths // 10) + "." + str(tenths % 10) + " m"
        if tenths == 0:
            return "Level with the ghost"
        return "Ahead of the ghost by " + n if gap > 0 else "Ghost leads by " + n

    def _safeTop(self):
        return 0 if self.getComponentForm() is None else self.getComponentForm().getSafeArea().getY()

    @staticmethod
    def _shadowed(g, s, x, y):
        # An outline and a drop shadow, both at least two pixels: a one
        # pixel shadow left white text unreadable over the skyway's light
        # clouds.
        o = max(2, ui.mm(0.4))
        g.setColor(0x2a1e30)
        for dx in (-1, 0, 1):
            for dy in (-1, 0, 1):
                if dx != 0 or dy != 0:
                    g.drawString(s, x + int(dx * o / 2), y + int(dy * o / 2))
        g.drawString(s, x + o, y + o)
        g.setColor(0xffffff)
        g.drawString(s, x, y)

    def calcPreferredSize(self):
        # icons, the clock and one line under it for the banner or the race,
        # below the safe area
        icon = self._fontOf().getHeight()
        return Dimension(CN.getDisplayWidth(), self._safeTop() + icon * 4 + CN.convertToPixels(4))
