"""The arena editor: the field drawn as a battle draws it, with towers, rocks
and trees placed by a tap. Only the player's own half is edited; the
enemy's is its mirror."""
from java.com.codename1.ui import Button, CN, Component, Container, FontImage
from java.com.codename1.ui.geom import Dimension
from java.com.codename1.ui.layouts import GridLayout
from java.com.codenameone.examples.skirmish.rules import Arena, CardDef, Cards
from java.java.util import ArrayList

from skirmish.battle import art
from skirmish.forge import fields, packeditor
from skirmish.ui import ui

_TOOLS = ["King", "Tower", "Rock", "Tree", "Erase"]
# An icon over a short word: five words side by side do not fit a phone.
_TOOL_ICONS = [FontImage.MATERIAL_CASTLE, FontImage.MATERIAL_FORT, FontImage.MATERIAL_LANDSCAPE,
               FontImage.MATERIAL_PARK, FontImage.MATERIAL_BACKSPACE]
_THEMES = ["meadow", "frost", "desert"]
_HALF = Arena.TILE // 2


def create():
    c = Arena.CLASSIC
    aid = _unique("arena")
    a = Arena(aid, "New arena", "meadow", c.width(), c.height(), c.riverTop(), c.riverBottom(),
              [c.laneX(0), c.laneX(1)], c.bridgeHalfWidth(), c.towers(), c.obstacles())
    packeditor.pack.arenas.add(a)
    _Editor(packeditor.pack.arenas.size() - 1, a).show()


def edit(index):
    _Editor(index, packeditor.pack.arenas.get(index)).show()


def _unique(base):
    aid = base
    n = 2
    while packeditor.pack.arena(aid) is not None:
        aid = "%s-%d" % (base, n)
        n += 1
    return aid


def _sq(v):
    return v * v


class _Canvas(Component):
    """The field, drawn as the battle draws it, with the pieces on top."""

    def __init__(self, editor):
        super().__init__()
        self._editor = editor
        self._field = None
        self.setUIID("Container")
        self.setFocusable(True)

    def clearField(self):
        self._field = None

    def calcPreferredSize(self):
        a = packeditor.pack.arenas.get(self._editor._index)
        w = min(CN.getDisplayWidth() - CN.convertToPixels(6), CN.convertToPixels(90))
        return Dimension(w, w * a.height() // a.width())

    def _scale(self, v):
        return v * self.getWidth() // packeditor.pack.arenas.get(self._editor._index).width()

    def paint(self, g):
        a = packeditor.pack.arenas.get(self._editor._index)
        if self._field is None:
            self._field = art.field(a)
        w = self.getWidth()
        h = w * a.height() // a.width()
        x0 = self.getX()
        y0 = self.getY()
        g.drawImage(self._field, x0, y0, w, h)
        g.setAntiAliased(True)
        for o in a.obstacles():
            r = max(3, self._scale(o.radius))
            g.setColor(0x2f6b2a if o.kind == "tree" else 0x8a8a8a)
            g.fillArc(x0 + self._scale(o.x) - r, y0 + self._scale(o.y) - r, r * 2, r * 2, 0, 360)
        for t in a.towers():
            r = self._scale(Arena.TILE * 3 // 2 if t.king else Arena.TILE)
            g.setColor(0x2f6fd0 if t.owner == 0 else 0xd03a2f)
            g.fillRect(x0 + self._scale(t.x) - r, y0 + self._scale(t.y) - r, r * 2, r * 2)
            g.setColor(0xffffff)
            g.drawRect(x0 + self._scale(t.x) - r, y0 + self._scale(t.y) - r, r * 2, r * 2)
            if t.king:
                g.drawString("K", x0 + self._scale(t.x) - g.getFont().stringWidth("K") // 2,
                             y0 + self._scale(t.y) - g.getFont().getHeight() // 2)

    def pointerReleased(self, x, y):
        super().pointerReleased(x, y)
        a = packeditor.pack.arenas.get(self._editor._index)
        if self.getWidth() <= 0:
            return
        self._editor._tap((x - self.getAbsoluteX()) * a.width() // self.getWidth(),
                          (y - self.getAbsoluteY()) * a.width() // self.getWidth())


class _Editor:
    def __init__(self, index, a):
        self._index = index
        self._mine = []
        self._obstacles = []
        self._undo = []
        self._tool = 1
        self._mirror = True
        self._towerCard = Cards.PRINCESS_TOWER
        self._canvas = None
        self._load(a)

    def _load(self, a):
        self._name = a.name()
        self._theme = a.theme()
        self._cols = a.width() // Arena.TILE
        self._rows = a.height() // Arena.TILE
        self._lanes = a.laneCount()
        self._riverTiles = max(1, (a.riverBottom() - a.riverTop()) // Arena.TILE)
        self._mine = [t for t in a.towers() if t.owner == 0]
        self._obstacles = list(a.obstacles())

    def _build(self):
        """The arena as the editor holds it now."""
        old = packeditor.pack.arenas.get(self._index)
        w = self._cols * Arena.TILE
        h = self._rows * Arena.TILE
        lanes = self._lanes
        # Evenly spread, on a half tile, like the classic field's lanes.
        x = [(w * (2 * i + 1) // (2 * lanes)) // _HALF * _HALF for i in range(lanes)]
        towers = ArrayList()
        for t in self._mine:
            Arena.mirrored(towers, h, t.card, min(t.x, w - _HALF), min(t.y, h - _HALF), t.king)
        obs = ArrayList()
        for o in self._obstacles:
            if o.x < w and o.y < h:
                obs.add(o)
        river = self._riverTiles * Arena.TILE
        return Arena(old.id(), self._name, self._theme, w, h, (h - river) // 2, (h + river) // 2, x,
                     old.bridgeHalfWidth(), Arena.sortByOwner(towers), obs)

    def _changed(self, remember):
        if remember:
            self._undo.append(packeditor.pack.arenas.get(self._index))
            if len(self._undo) > 40:
                self._undo.pop(0)
        packeditor.pack.arenas.set(self._index, self._build())
        self._canvas.clearField()
        self._canvas.setShouldCalcPreferredSize(True)
        self._canvas.getParent().revalidate()

    def show(self):
        f = ui.form("Arena", "arenaEditor")
        ui.back(f, packeditor.show)
        canvas = _Canvas(self)
        self._canvas = canvas
        canvas.setName("arenaCanvas")

        def setName(v):
            self._name = v
            packeditor.pack.arenas.set(self._index, self._build())

        f.add(fields.text("Name", "arenaName", self._name, 40, setName))
        tools = Container(GridLayout(1, len(_TOOLS)))
        buttons = []

        def chooser(t):
            def choose(e):
                self._tool = t
                for j in range(len(buttons)):
                    buttons[j].setUIID("ForgeToolOn" if j == t else "ForgeTool")
                    FontImage.setMaterialIcon(buttons[j], _TOOL_ICONS[j], 4)
                buttons[t].getParent().revalidate()
            return choose

        for i in range(len(_TOOLS)):
            b = ui.button(_TOOLS[i], "ForgeToolOn" if i == self._tool else "ForgeTool", "tool-" + _TOOLS[i],
                          chooser(i))
            buttons.append(b)
            FontImage.setMaterialIcon(b, _TOOL_ICONS[i], 4)
            b.setTextPosition(Component.BOTTOM)
            tools.add(b)
        f.add(tools)
        f.add(canvas)
        f.add(fields.help("Tap your half of the field (the bottom) to place; the enemy's half gets the same. "
                          "Troops walk around rocks and trees."))

        def undo(e):
            if self._undo:
                prev = self._undo.pop()
                packeditor.pack.arenas.set(self._index, prev)
                self._load(prev)
                canvas.clearField()
                canvas.repaint()

        f.add(ui.row(ui.stone("Undo", "arenaUndo", undo), ui.stone("Done", "arenaDone", lambda e: packeditor.show())))

        def setMirror(v):
            self._mirror = v

        f.add(fields.check("Mirror rocks and trees", "arenaMirror", self._mirror, setMirror))
        towerCards = [c for c in packeditor.pack.cardSet().all()
                      if c.kind == CardDef.TOWER and c.id != Cards.KING_TOWER]
        towerNames = [c.name for c in towerCards]

        def setTowerCard(v):
            self._towerCard = towerCards[v].id

        f.add(fields.choice("Tower card", "arenaTowerCard", towerNames, 0, setTowerCard))

        def setTheme(v):
            self._theme = _THEMES[v]
            self._changed(True)

        def setCols(v):
            self._cols = v
            self._changed(True)

        def setRows(v):
            self._rows = v
            self._changed(True)

        def setLanes(v):
            self._lanes = v
            self._changed(True)

        def setRiver(v):
            self._riverTiles = v
            self._changed(True)

        f.add(fields.choice("Look", "arenaTheme", _THEMES, fields.indexOf(_THEMES, self._theme), setTheme))
        f.add(fields.stepper("Width", "arenaWidth", self._cols, Arena.MIN_TILES_WIDE, Arena.MAX_TILES_WIDE, 1,
                             " tiles", setCols))
        f.add(fields.stepper("Length", "arenaHeight", self._rows, Arena.MIN_TILES_TALL, Arena.MAX_TILES_TALL, 2,
                             " tiles", setRows))
        f.add(fields.stepper("Lanes", "arenaLanes", self._lanes, 1, Arena.MAX_LANES, 1, "", setLanes))
        f.add(fields.stepper("River", "arenaRiver", self._riverTiles, 1, 6, 1, " tiles", setRiver))

        def delete(e):
            packeditor.pack.arenas.remove(self._index)
            packeditor.show()

        f.add(ui.stone("Delete arena", "arenaDelete", delete))
        f.show()

    def _tap(self, x, y):
        """A tap at (x, y) in rules coordinates."""
        a = packeditor.pack.arenas.get(self._index)
        x = max(_HALF, min(a.width() - _HALF, (x + _HALF // 2) // _HALF * _HALF))
        y = max(_HALF, min(a.height() - _HALF, (y + _HALF // 2) // _HALF * _HALF))
        t = _TOOLS[self._tool]
        if t == "Erase":
            self._erase(a, x, y)
            return
        if t == "King" or t == "Tower":
            if not a.ownHalf(0, y):
                ui.toast("Towers go on your half; the other side mirrors them")
                return
            king = t == "King"
            if king:
                self._mine = [m for m in self._mine if not m.king]
            if not king and len(self._mine) >= Arena.MAX_TOWERS // 2:
                ui.toast("That is enough towers")
                return
            self._mine.append(Arena.Tower(0, Cards.KING_TOWER if king else self._towerCard, x, y, king))
        else:
            if len(self._obstacles) + (2 if self._mirror else 1) > Arena.MAX_OBSTACLES:
                ui.toast("That is enough obstacles")
                return
            kind = "tree" if t == "Tree" else "rock"
            r = 500 if t == "Tree" else 700
            self._obstacles.append(Arena.Obstacle(kind, x, y, r))
            my = a.height() - y
            if self._mirror and abs(my - y) > _HALF:
                self._obstacles.append(Arena.Obstacle(kind, x, my, r))
        self._changed(True)

    def _erase(self, a, x, y):
        near = Arena.TILE * Arena.TILE
        ty = y if a.ownHalf(0, y) else a.height() - y
        for i in range(len(self._mine) - 1, -1, -1):
            t = self._mine[i]
            if _sq(t.x - x) + _sq(t.y - ty) <= near * 2:
                self._mine.pop(i)
                self._changed(True)
                return
        for i in range(len(self._obstacles) - 1, -1, -1):
            o = self._obstacles[i]
            if _sq(o.x - x) + _sq(o.y - y) <= near * 2:
                self._obstacles.pop(i)
                self._changed(True)
                return
