"""The map: one card per world, painted with that world's far backdrop, and
a tile per level showing its stars. A level opens once the one before it
is cleared."""
from java.com.codename1.ui import Button, CN, Component, Container, FontImage, Label
from java.com.codename1.ui.geom import Dimension, GeneralPath
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout, FlowLayout, GridLayout
from java.com.codename1.ui.plaf import Style, UIManager
from java.com.codenameone.examples.ledge.levels import LevelPack

from ledge.play.ledgeart import LedgeArt
from ledge.ui import ui

WORLD_NAMES = ["Meadow", "Cavern", "Foundry", "Sky", "Forge"]
WORLD_THEMES = ["meadow", "cavern", "foundry", "sky", "forge"]


def show():
    from ledge.ui import nav, runs
    f = ui.form("Worlds", "worlds")
    ui.back(f, nav.home)
    total = Label(str(runs.totalStars()) + " / " + str(len(LevelPack.IDS) * 3), "Accent")
    FontImage.setMaterialIcon(total, FontImage.MATERIAL_STAR, ui.iconMm(3.5))
    f.add(FlowLayout.encloseRight(total))
    for w in range(len(WORLD_THEMES)):
        f.add(_world(w))
    ui.desktopColumn(f)
    f.show()


class _WorldCard(Container):
    def __init__(self, bg):
        super().__init__(BoxLayout.y(), "WorldCard")
        self._bg = bg

    def paint(self, g):
        # Drawn here rather than in paintBackground: a style with a
        # rounded border paints the background itself and the
        # component never calls paintBackground, so the world's art
        # was never seen.
        bg = self._bg
        if bg is not None:
            cw = self.getWidth()
            ch = self.getHeight()
            s = max(cw / float(bg.getWidth()), ch / float(bg.getHeight()))
            iw = int(bg.getWidth() * s)
            ih = int(bg.getHeight() * s)
            r = ui.mm(3)
            x = self.getX()
            y = self.getY()
            clip = g.getClip()
            shaped = g.isShapeClipSupported()
            if shaped:
                p = GeneralPath()
                p.moveTo(x + r, y)
                p.lineTo(x + cw - r, y)
                p.quadTo(x + cw, y, x + cw, y + r)
                p.lineTo(x + cw, y + ch - r)
                p.quadTo(x + cw, y + ch, x + cw - r, y + ch)
                p.lineTo(x + r, y + ch)
                p.quadTo(x, y + ch, x, y + ch - r)
                p.lineTo(x, y + r)
                p.quadTo(x, y, x + r, y)
                p.closePath()
                g.setClip(p)
            else:
                g.clipRect(x + r // 2, y + r // 2, cw - r, ch - r)
            # Bottom-aligned: a backdrop's horizon is near its foot.
            g.drawImage(bg, x + (cw - iw) // 2, y + ch - ih, iw, ih)
            # A scrim, so the title and the tiles keep their contrast.
            alpha = g.getAlpha()
            g.setColor(0x120e28)
            g.setAlpha(110)
            g.fillRect(x, y, cw, ch)
            g.setAlpha(alpha)
            g.setClip(clip)
        super().paint(g)


def _world(w):
    bg = LedgeArt.image("bg_" + WORLD_THEMES[w] + "_0")
    card = _WorldCard(bg)
    card.setName("world-" + WORLD_THEMES[w])
    card.add(Label(str(w + 1) + "  " + WORLD_NAMES[w], "WorldTitle"))
    tiles = Container(GridLayout(1, 4))
    for i in range(len(LevelPack.IDS)):
        if WORLD_THEMES[w] == LevelPack.THEMES[i]:
            tiles.add(_tile(i))
    # Keep tiles the same width in a world with fewer levels.
    while tiles.getComponentCount() < 4:
        tiles.add(Label())
    card.add(tiles)
    return card


def _tile(index):
    from ledge.ui import runs
    opened = runs.unlocked(index)
    stars = runs.stars(index)
    b = Button(LevelPack.IDS[index] if opened else "", "LevelTile" if opened else "LevelTileLocked")
    b.setName("level-" + LevelPack.IDS[index])
    if not opened:
        b.setIcon(FontImage.createMaterial(FontImage.MATERIAL_LOCK, clear(b.getUnselectedStyle()),
                                           ui.mm(4) * 25.4 / CN.convertToPixels(25.4)))
        b.setDisabledIcon(b.getIcon())
        b.setEnabled(False)
    b.addActionListener(lambda e: runs.play(LevelPack.IDS[index]))
    stack = BoxLayout.encloseY(b, _StarStrip(stars))
    stack.setUIID("LevelCell")
    return stack


def clear(style):
    """A copy of ``style`` with no background, so an icon drawn with it is the
    glyph alone and never a square of the style's colour."""
    s = Style(style)
    s.setBgTransparency(0)
    s.setBorder(None)
    return s


class _StarStrip(Component):
    """Three small stars under a tile, drawn rather than laid out so the row
    stays the tile's width at every density."""

    def __init__(self, stars):
        super().__init__()
        self._stars = stars
        self._cachedSize = -1
        self._on = None
        self._off = None
        # A bare Component takes the theme's opaque default background,
        # which drew a white box behind the stars on the dark card.
        self.setUIID("MapStars")

    def paint(self, g):
        size = min(self.getHeight(), self.getWidth() // 3)
        if size <= 0:
            return
        if size != self._cachedSize:
            # Made once per size, not on every paint.
            self._cachedSize = size
            mm = size * 25.4 / CN.convertToPixels(25.4)
            m = UIManager.getInstance()
            self._on = FontImage.createMaterial(FontImage.MATERIAL_STAR, clear(m.getComponentStyle("StarOn")), mm)
            self._off = FontImage.createMaterial(FontImage.MATERIAL_STAR, clear(m.getComponentStyle("MapStarOff")), mm)
        x = self.getX() + (self.getWidth() - size * 3) // 2
        for i in range(3):
            g.drawImage(self._on if i < self._stars else self._off, x + i * size, self.getY())

    def calcPreferredSize(self):
        return Dimension(ui.mm(12), ui.mm(3.5))
