"""The game's drawn pieces: the animated city behind the menus, the runner on
its stage, the burst behind a reward, stars, currency pills, the side rail's
tiles, the bottom bar and the shop's art. Everything is painted with
``Graphics``; there is not one bitmap in the app's resources.
"""
import math

from java.com.codename1.ui import Button, CN, Component, Container, Font, FontImage, Image, Label
from java.com.codename1.ui.geom import Dimension
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout, FlowLayout, GridLayout
from java.com.codename1.ui.util import UITimer
from java.java.lang import System

from dash.util import i32 as _i32, idiv


def hash(i, salt):
    """A stable 0..1 from two numbers: where a star, a window or a building
    goes, the same every frame."""
    h = _i32(_i32(i * 73856093) ^ _i32(salt * 19349663))
    h ^= (h & 0xFFFFFFFF) >> 13
    h = _i32(h * 0x5bd1e995)
    h ^= (h & 0xFFFFFFFF) >> 15
    return (h & 0xffff) / 65535.0


def mix(a, b, k):
    r = int(((a >> 16) & 0xff) * (1 - k) + ((b >> 16) & 0xff) * k)
    g = int(((a >> 8) & 0xff) * (1 - k) + ((b >> 8) & 0xff) * k)
    bl = int((a & 0xff) * (1 - k) + (b & 0xff) * k)
    return (r << 16) | (g << 8) | bl


class _Animated(Component):
    """A component that repaints every frame while it is on a form."""

    def __init__(self):
        super().__init__()
        self._start = System.currentTimeMillis()
        self.setUIID("Container")

    def initComponent(self):
        super().initComponent()
        self.getComponentForm().registerAnimated(self)

    def deinitialize(self):
        if self.getComponentForm() is not None:
            self.getComponentForm().deregisterAnimated(self)
        super().deinitialize()

    def animate(self):
        return True

    def seconds(self):
        return (System.currentTimeMillis() - self._start) / 1000.0


# ------------------------------------------------------------------ backdrop

class Backdrop(_Animated):
    """A synthwave city at dusk: the sky, sun and skyline are painted once into
    an image, and the lane markings and windows over it move each frame, at
    thirty frames a second."""

    def __init__(self):
        super().__init__()
        self._still = None
        self._last = 0
        self.setFocusable(False)

    def animate(self):
        now = System.currentTimeMillis()
        if now - self._last < 33:
            return False
        self._last = now
        return True

    def calcPreferredSize(self):
        return Dimension(CN.getDisplayWidth(), CN.getDisplayHeight())

    def paint(self, g):
        w = self.getWidth()
        h = self.getHeight()
        if w <= 0 or h <= 0:
            return
        if self._still is None or self._still.getWidth() != w or self._still.getHeight() != h:
            self._still = _paintStill(w, h)
        g.drawImage(self._still, self.getX(), self.getY())
        t = self.seconds()
        horizon = h * 44 // 100
        cx = self.getX() + w // 2
        marks = 9
        for lane in (-1, 1):
            for k in range(marks):
                s0 = math.fmod(k + t * 0.9, marks) / marks
                s1 = s0 + 0.035
                y0 = self.getY() + horizon + int((h - horizon) * s0 * s0)
                y1 = self.getY() + horizon + int((h - horizon) * s1 * s1)
                x0 = cx + int(lane * w * 0.11 * s0)
                x1 = cx + int(lane * w * 0.11 * s1)
                wd = max(1, int(w * 0.012 * s1))
                g.setColor(0x7cf2ff)
                g.setAlpha(int(60 + 160 * s0))
                g.fillPolygon([x0 - wd // 2, x0 + wd // 2, x1 + wd, x1 - wd], [y0, y0, y1, y1], 4)
        for i in range(18):
            a = math.sin(t * (0.7 + i * 0.13) + i)
            if a < 0.4:
                continue
            x = self.getX() + int(hash(i, 3) * w)
            y = self.getY() + horizon - int(hash(i, 5) * h * 0.18) - 4
            g.setColor(0xffd98a)
            g.setAlpha(int(a * 200))
            g.fillRect(x, y, max(2, w // 220), max(2, w // 220))
        g.setAlpha(255)


def backdrop():
    return Backdrop()


def thumb(theme, w, h):
    """A level's theme as a small still: the backdrop, tinted."""
    img = _paintStill(w, h)
    g = img.getGraphics()
    tint = 0xff9a3c if theme == "daybreak" else 0xff3c1e if theme == "ember" else 0x2ee6ff
    g.setColor(tint)
    g.setAlpha(46)
    g.fillRect(0, 0, w, h)
    g.setAlpha(255)
    return img


def _paintStill(w, h):
    img = Image.createImage(w, h, 0xff0b0e1d)
    g = img.getGraphics()
    g.setAntiAliased(True)
    horizon = h * 44 // 100
    g.fillLinearGradient(0x070a1c, 0x3a1460, 0, 0, w, horizon * 3 // 4, False)
    g.fillLinearGradient(0x3a1460, 0xb83a7a, 0, horizon * 3 // 4, w, horizon // 4 + 1, False)
    for i in range(70):
        g.setColor(0xffffff)
        g.setAlpha(int(40 + hash(i, 11) * 140))
        s = 3 if hash(i, 13) > 0.9 else 2
        g.fillRect(int(hash(i, 7) * w), int(hash(i, 9) * horizon * 0.7), s, s)
    sr = w * 17 // 100
    sx = w // 2
    sy = horizon - sr // 3
    r = sr * 3
    while r > sr:
        g.setColor(0xff4f9a)
        g.setAlpha(max(4, 40 - 36 * (r - sr) // (sr * 2)))
        g.fillArc(sx - r, sy - r, r * 2, r * 2, 0, 360)
        r -= max(2, sr // 12)
    g.setAlpha(255)
    for y in range(-sr, sr):
        half = int(math.sqrt(float(sr) * sr - float(y) * y))
        k = (y + sr) / (2.0 * sr)
        g.setColor(mix(0xffe39a, 0xff4f8a, k))
        g.fillRect(sx - half, sy + y, half * 2, 1)
    _skyline(g, w, horizon, 0x4a2468, 0.20, 31, False)
    _skyline(g, w, horizon, 0x160f2e, 0.30, 17, True)
    g.setAlpha(255)
    g.fillLinearGradient(0x1a1236, 0x06070f, 0, horizon, w, h - horizon, False)
    cx = w // 2
    g.setColor(0x141633)
    g.fillPolygon([cx - w // 40, cx + w // 40, cx + w * 62 // 100, cx - w * 62 // 100], [horizon, horizon, h, h], 4)
    for side in (-1, 1):
        color = 0xff3d9a if side < 0 else 0x2ee6ff
        for glow in range(5, -1, -1):
            spread = glow * max(1, w // 260)
            g.setColor(color)
            g.setAlpha(255 if glow == 0 else 26)
            top = cx + side * (w // 40)
            bottom = cx + side * (w * 62 // 100)
            g.fillPolygon([top - spread // 4, top + spread // 4 + 1, bottom + spread + 2, bottom - spread - 2],
                          [horizon, horizon, h, h], 4)
    r = w // 3
    while r >= 5:
        g.setColor(0xff7ab8)
        g.setAlpha(10)
        g.fillArc(cx - r, horizon - r // 5, r * 2, r * 2 // 5, 0, 360)
        r -= max(2, w // 60)
    g.setAlpha(255)
    return img


def _skyline(g, w, horizon, color, maxH, salt, windows):
    x = idiv(-w, 30)
    i = 0
    while x < w:
        bw = int(w * (0.05 + hash(i, salt) * 0.08))
        bh = int(horizon * maxH * (0.35 + hash(i, salt + 1) * 0.65))
        mid = abs((x + bw / 2.0) - w / 2.0) / (w / 2.0)
        bh = int(bh * (0.35 + 0.65 * min(1.0, mid * 1.6)))
        top = horizon - bh
        g.setColor(color)
        g.setAlpha(255)
        g.fillRect(x, top, bw, bh)
        if hash(i, salt + 2) > 0.5:
            sw = bw // 2
            shh = bh // 6
            g.fillRect(x + bw // 4, top - shh, sw, shh)
            g.setColor(0xff3d5a)
            g.fillRect(x + bw // 2 - 1, top - shh - 3, 3, 3)
        if windows:
            cell = max(3, w // 120)
            wy = top + cell
            while wy < horizon - cell:
                wx = x + cell
                while wx < x + bw - cell:
                    lit = hash(wx * 31 + wy, salt)
                    if lit > 0.72:
                        g.setColor(0x7cf2ff if lit > 0.9 else 0xffcf7a)
                        g.setAlpha(150 if lit > 0.9 else 110)
                        g.fillRect(wx, wy, cell, cell)
                    wx += cell * 2
                wy += cell * 2
            g.setAlpha(255)
        x += bw + int(hash(i, salt + 3) * w * 0.012)
        i += 1


# ---------------------------------------------------------------- the stage

class _Stage(_Animated):
    def __init__(self, figure):
        super().__init__()
        self._figure = figure

    def calcPreferredSize(self):
        return Dimension(self._figure.getWidth() * 3 // 2, self._figure.getHeight() * 23 // 20)

    def paint(self, g):
        figure = self._figure
        t = self.seconds()
        cx = self.getX() + self.getWidth() // 2
        base = self.getY() + self.getHeight() - self.getHeight() // 12
        rw = self.getWidth() * 3 // 4
        rh = rw // 4
        pulse = 0.5 + 0.5 * math.sin(t * 2.2)
        for i in range(6, -1, -1):
            ww = rw + i * rw // 12
            hh = rh + i * rh // 12
            g.setColor(0x2ee6ff)
            g.setAlpha(120 if i == 0 else int(14 + pulse * 10))
            g.fillArc(cx - ww // 2, base - hh // 2, ww, hh, 0, 360)
        g.setColor(0x0b0e1d)
        g.setAlpha(200)
        g.fillArc(cx - rw * 4 // 10, base - rh * 4 // 10, rw * 8 // 10, rh * 8 // 10, 0, 360)
        g.setAlpha(255)
        bob = int(math.sin(t * 3.1) * self.getHeight() / 90)
        g.drawImage(figure, cx - figure.getWidth() // 2, base - figure.getHeight() + rh // 4 + bob)


def stage(figure):
    """The runner standing on a glowing disc, breathing."""
    return _Stage(figure)


class _Burst(_Animated):
    def __init__(self, art, color):
        super().__init__()
        self._art = art
        self._color = color

    def calcPreferredSize(self):
        s = max(self._art.getWidth(), self._art.getHeight()) * 9 // 5
        return Dimension(s, s)

    def paint(self, g):
        art = self._art
        t = self.seconds()
        cx = self.getX() + self.getWidth() // 2
        cy = self.getY() + self.getHeight() // 2
        r = min(self.getWidth(), self.getHeight()) // 2
        rays = 12
        g.setAntiAliased(True)
        for i in range(rays):
            a = t * 0.35 + i * math.pi * 2 / rays
            b = a + math.pi / rays * 0.55
            g.setColor(self._color)
            g.setAlpha(46)
            g.fillPolygon([cx, cx + int(math.cos(a) * r), cx + int(math.cos(b) * r)],
                          [cy, cy + int(math.sin(a) * r), cy + int(math.sin(b) * r)], 3)
        for i in range(5, 0, -1):
            rr = r * i // 7
            g.setAlpha(18)
            g.fillArc(cx - rr, cy - rr, rr * 2, rr * 2, 0, 360)
        g.setAlpha(255)
        pop = min(1.0, t * 4)
        s = 0.6 + 0.5 * pop if pop < 1 else 1 + 0.03 * math.sin(t * 3)
        aw = int(art.getWidth() * s)
        ah = int(art.getHeight() * s)
        g.drawImage(art, cx - aw // 2, cy - ah // 2, aw, ah)


def burst(art, color):
    """A reward popping in front of turning rays."""
    return _Burst(art, color)


class _Stars(_Animated):
    def __init__(self, earned, of, mm):
        super().__init__()
        self._earned = earned
        self._of = of
        self._mm = mm

    def animate(self):
        return System.currentTimeMillis() - self._start < 2500

    def calcPreferredSize(self):
        s = CN.convertToPixels(self._mm)
        return Dimension(s * self._of + s // 2, s * 6 // 5)

    def paint(self, g):
        of = self._of
        t = self.seconds()
        s = self.getHeight() * 5 // 6
        gap = idiv(self.getWidth() - s * of, max(1, of + 1))
        g.setAntiAliased(True)
        for i in range(of):
            x = self.getX() + gap + i * (s + gap) + s // 2
            middle = of == 3 and i == 1
            size = s if middle else s * 4 // 5
            y = self.getY() + self.getHeight() // 2 + (idiv(-s, 10) if middle else s // 12)
            _star(g, x, y, size // 2, 0x2a3060, 255)
            if i < self._earned:
                k = max(0.0, min(1.0, (t - 0.3 - i * 0.35) * 4))
                if k > 0:
                    over = k * 1.25 if k < 1 else 1.0
                    for gl in range(3, 0, -1):
                        _star(g, x, y, int(size / 2 * over) + gl * size // 14, 0xffd23a, 40)
                    _star(g, x, y, int(size / 2 * over), 0xffd23a, 255)
                    _star(g, x, y - size // 14, int(size / 2 * over * 0.55), 0xfff2a8, 200)
        g.setAlpha(255)


def stars(earned, of, mm=12.0):
    """``earned`` of ``of`` stars, each landing in turn."""
    return _Stars(earned, of, mm)


def starsImage(earned, height):
    img = Image.createImage(height * 3 + height // 2, height, 0)
    g = img.getGraphics()
    g.setAntiAliased(True)
    for i in range(3):
        cx = height // 2 + i * (height + height // 4)
        _star(g, cx, height // 2 + height // 20, height // 2, 0xffd23a if i < earned else 0x2a3060, 255)
    return img


def _star(g, cx, cy, r, color, alpha):
    xs = []
    ys = []
    for i in range(10):
        a = -math.pi / 2 + i * math.pi / 5
        rr = r if i % 2 == 0 else r * 45 // 100
        xs.append(cx + int(math.cos(a) * rr))
        ys.append(cy + int(math.sin(a) * rr))
    g.setColor(color)
    g.setAlpha(alpha)
    g.fillPolygon(xs, ys, 10)


def countUp(prefix, to, uiid):
    """A label that counts up to its number, easing out."""
    l = Label(prefix + str(to), uiid)
    start = System.currentTimeMillis()
    l.setPreferredSize(l.getPreferredSize())
    l.setText(prefix + "0")

    def step():
        if l.getComponentForm() is None:
            l.setText(prefix + str(to))
            return
        k = min(1.0, (System.currentTimeMillis() - start) / 1100.0)
        k = 1 - (1 - k) * (1 - k)
        l.setText(prefix + str(int(to * k)))
        l.repaint()
        if k < 1:
            UITimer.timer(30, False, l.getComponentForm(), step)

    CN.callSerially(step)
    return l


# ------------------------------------------------------------- the chrome

def pill(icon, amount, uiid, name, plus):
    """A currency count, with a plus that opens the shop when given."""
    c = Container(BorderLayout())
    c.setUIID("CurrencyPill")
    l = Label(str(amount), uiid)
    l.setMaterialIcon(icon, 3.0)
    l.setName(name)
    c.add(BorderLayout.CENTER, l)
    if plus is not None:
        b = Button("", "PillPlus")
        b.setMaterialIcon(FontImage.MATERIAL_ADD, 2.4)
        b.addActionListener(plus)
        c.add(BorderLayout.EAST, FlowLayout.encloseMiddle(b))
    return c


class _Tile(Button):
    def __init__(self, text, badge):
        super().__init__(text, "RailTile")
        self._badge = badge

    def paint(self, g):
        super().paint(g)
        if self._badge <= 0:
            return
        d = CN.convertToPixels(3.4)
        x = self.getX() + self.getWidth() - d - self.getStyle().getPaddingRightNoRTL() // 2
        y = self.getY() + self.getStyle().getPaddingTop() // 2
        g.setAntiAliased(True)
        g.setColor(0xff3b5c)
        g.fillArc(x, y, d, d, 0, 360)
        g.setColor(0xffffff)
        g.setFont(Font.createSystemFont(Font.FACE_SYSTEM, Font.STYLE_BOLD, Font.SIZE_SMALL))
        s = "9+" if self._badge > 9 else str(self._badge)
        g.drawString(s, x + idiv(d - g.getFont().stringWidth(s), 2), y + idiv(d - g.getFont().getHeight(), 2))


def tile(text, icon, name, badge, go):
    """One of the side rail's buttons, with a red count when ``badge`` > 0."""
    b = _Tile(text, badge)
    b.setName(name)
    b.setMaterialIcon(icon, 3.4)
    b.setTextPosition(Component.BOTTOM)
    if go is not None:
        b.addActionListener(go)
    return b


def navBar(active, admin):
    """The bar along the bottom of the main screens."""
    from dash.forge import forgehome
    from dash.ui import levelsform, nav, shopform
    bar = Container(GridLayout(1, 5 if admin else 4))
    bar.setUIID("NavBar")
    bar.setSafeArea(True)
    bar.add(_navItem("Home", FontImage.MATERIAL_HOME, "homeNav", active, lambda e: nav.home()))
    bar.add(_navItem("Levels", FontImage.MATERIAL_ROUTE, "levelsNav", active, lambda e: levelsform.show()))
    bar.add(_navItem("Editor", FontImage.MATERIAL_EDIT_ROAD, "forgeButton", active, lambda e: forgehome.show()))
    bar.add(_navItem("Shop", FontImage.MATERIAL_STOREFRONT, "shopButton", active, lambda e: shopform.show()))
    if admin:
        bar.add(_navItem("Admin", FontImage.MATERIAL_ADMIN_PANEL_SETTINGS, "adminButton", active,
                         lambda e: nav.adminConsole()))
    return bar


def _navItem(text, icon, name, active, go):
    on = name == active
    b = Button(text, "NavItemOn" if on else "NavItem")
    b.setName(name)
    b.setMaterialIcon(icon, 4.4)
    b.setTextPosition(Component.BOTTOM)
    if not on:
        b.addActionListener(go)
    return b


class _XpRing(Component):
    def __init__(self, face, value, max_):
        super().__init__()
        self._face = face
        self._value = value
        self._max = max_
        self.setUIID("Container")

    def calcPreferredSize(self):
        s = self._face.getWidth() + CN.convertToPixels(2.4)
        return Dimension(s, s)

    def paint(self, g):
        face = self._face
        s = min(self.getWidth(), self.getHeight())
        x = self.getX() + (self.getWidth() - s) // 2
        y = self.getY() + (self.getHeight() - s) // 2
        th = CN.convertToPixels(0.9)
        g.setAntiAliased(True)
        g.setColor(0x232a4d)
        g.fillArc(x, y, s, s, 0, 360)
        g.setColor(0xd4ff3a)
        sweep = 0 if self._max <= 0 else 360 * max(0, min(self._value, self._max)) // self._max
        g.fillArc(x, y, s, s, 90, -sweep)
        g.setColor(0x0b0e1d)
        g.fillArc(x + th, y + th, s - th * 2, s - th * 2, 0, 360)
        g.drawImage(face, x + (s - face.getWidth()) // 2, y + (s - face.getHeight()) // 2)


def xpRing(face, value, max_):
    """The player's face inside the ring their experience fills."""
    return _XpRing(face, value, max_)


def rail(*tiles):
    c = Container(BoxLayout.y())
    c.setUIID("Rail")
    for t in tiles:
        c.add(t)
    return c


def shopArt(id, size):
    """A shop item's picture: a runner's face, a trail's comet or gems."""
    if "pass" in id:
        id = "trail-gold"
    from dash.ui import portraits
    img = Image.createImage(size, size, 0)
    g = img.getGraphics()
    g.setAntiAliased(True)
    glow = _trailColor(id) if id.startswith("trail-") else 0x2ee6ff if id.startswith("gems-") else 0xb56cff
    g.setColor(0x161a3a)
    g.fillRoundRect(0, 0, size, size, size // 3, size // 3)
    r = size // 2
    while r > size // 8:
        g.setColor(glow)
        g.setAlpha(14)
        g.fillArc(size // 2 - r, size // 2 - r, r * 2, r * 2, 0, 360)
        r -= max(1, size // 24)
    g.setAlpha(255)
    if id.startswith("runner-"):
        face = portraits.face(id, size * 3 // 4)
        g.drawImage(face, (size - face.getWidth()) // 2, (size - face.getHeight()) // 2)
    elif id.startswith("trail-"):
        for i in range(14):
            x = size * 3 // 4 - i * size // 22
            y = size // 4 + i * size // 22
            rr = max(2, size // 7 - i * size // 120)
            g.setColor(glow)
            g.setAlpha(max(20, 230 - i * 16))
            g.fillArc(x - rr, y - rr, rr * 2, rr * 2, 0, 360)
        g.setColor(0xffffff)
        g.setAlpha(255)
        g.fillArc(size * 3 // 4 - size // 14, size // 4 - size // 14, size // 7, size // 7, 0, 360)
    else:
        n = 5 if id.endswith("500") else 2
        for i in range(n):
            cx = size // 2 + idiv((i - idiv(n - 1, 2)) * size, 6) + (i % 2) * size // 20
            cy = size // 2 + (size // 10 if i % 2 == 0 else idiv(-size, 14))
            _gem(g, cx, cy, size // 5)
    g.setAlpha(255)
    return img


def _trailColor(id):
    if id.endswith("gold"):
        return 0xffd23a
    if id.endswith("comet"):
        return 0x7cf2ff
    if id.endswith("spark"):
        return 0xff5ab4
    return 0xd4ff3a


def _gem(g, cx, cy, r):
    g.setAlpha(255)
    g.setColor(0x1aa8d8)
    g.fillPolygon([cx - r, cx + r, cx], [cy - r // 3, cy - r // 3, cy + r], 3)
    g.setColor(0x7cf2ff)
    g.fillPolygon([cx - r, cx - r // 2, cx + r // 2, cx + r], [cy - r // 3, cy - r, cy - r, cy - r // 3], 4)
    g.setColor(0xd8fdff)
    g.fillPolygon([cx - r // 2, cx, cx - r // 4], [cy - r, cy - r // 3, cy - r // 3], 3)
