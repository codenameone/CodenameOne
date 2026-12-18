"""The level editor. A level is a sketch -- sixteen rows of characters under a
JSON header, the format the shipped levels are written in -- painted with
the game's own art, play-tested in the real view, and proven finishable by
the same solver the server trusts. A description typed in becomes a level
through the server's model; offline, the piece generator makes one."""
from java.com.codename1.appkit import Net
from java.com.codename1.components import SpanLabel
from java.com.codename1.gaming.platformer import LevelData
from java.com.codename1.io import Log, Storage
from java.com.codename1.ui import Button, CN, Component, Container, Dialog, FontImage, Form, TextField
from java.com.codename1.ui.geom import Dimension
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout, GridLayout
from java.com.codenameone.examples.ledge.api import GenerateDto
from java.com.codenameone.examples.ledge.levels import LevelGenerator, LevelSketch, Scoring
from java.java.util import Random

from ledge.net import api, session
from ledge.play.ledgeart import LedgeArt
from ledge.play.ledgeview import LedgeView
from ledge.ui import ui

STORE = "ledge-editor.sketch"
BUDGET = 20000000
TILES = "#=/\\H^~."
THEMES = ["meadow", "cavern", "foundry", "sky", "forge"]


def open():
    """Opens the editor on the level left in it last time, or a fresh one."""
    saved = None
    try:
        o = Storage.getInstance().readObject(STORE)
        saved = o if isinstance(o, str) else None
    except Exception:
        saved = None
    EditorForm(saved if saved is not None else blank()).show()


def blank():
    """A short field of grass with the start and the goal on it."""
    sb = ["{\"name\": \"My level\", \"theme\": \"meadow\", \"par\": 45, \"health\": 3, \"tuning\": {\"maxJumps\": 2},\n ",
          "\"abilities\": [\"move\", \"jump\", \"crouch\", \"dash\", \"walljump\", \"ladder\"]}\n---\n"]
    width = 60
    for r in range(LevelGenerator.ROWS):
        for c in range(width):
            ch = "."
            if r >= LevelGenerator.ROWS - 2:
                ch = "#"
            elif r == LevelGenerator.ROWS - 3 and c == 2:
                ch = "S"
            elif r == LevelGenerator.ROWS - 3 and c == width - 4:
                ch = "X"
            sb.append(ch)
        sb.append("\n")
    return "".join(sb)


class EditorForm(Form):
    def __init__(self, sketch):
        super().__init__("Level editor", BorderLayout())
        self._header = ""
        self._rows = []
        self._brush = "#"
        self._painting = True
        self._world = None
        self._art = None
        self._proof = None
        self._canvas = _Canvas(self)
        self._status = ui.text("", "EditorStatus")
        self._palette = Container(BoxLayout.x())
        self._modeButton = None
        self._watchButton = None
        self._generation = 0
        self._icons = {}
        self.setName("editor")
        self.setUIID("Form")
        self.getToolbar().setUIID("Toolbar")
        self.getToolbar().getTitleComponent().setUIID("Title")
        self.setTitle(ui.caps("Level editor"))
        self.setScrollable(False)
        ui.back(self, self._leave)
        self._load(sketch)
        self._canvas.setName("editorCanvas")
        self._palette.setScrollableX(True)
        self._palette.setName("palette")
        self._buildPalette()

        self._modeButton = self._tool(FontImage.MATERIAL_BRUSH, "Paint", "mode",
                                      lambda e: self._setPainting(not self._painting))
        theme = self._tool(FontImage.MATERIAL_PALETTE, "World", "theme", lambda e: self._nextTheme())
        wider = self._tool(FontImage.MATERIAL_ADD_BOX, "Wider", "wider", lambda e: self._widen(10))
        surprise = self._tool(FontImage.MATERIAL_CASINO, "Dice", "surprise", lambda e: self._surprise())
        ai = self._tool(FontImage.MATERIAL_AUTO_AWESOME, "Ask AI", "describe", lambda e: self._describe())
        check = self._tool(FontImage.MATERIAL_VERIFIED, "Check", "check", lambda e: self._check())
        self._watchButton = self._tool(FontImage.MATERIAL_SMART_DISPLAY, "Watch", "watch",
                                       lambda e: self._play(True))
        self._watchButton.setEnabled(False)
        play = self._tool(FontImage.MATERIAL_PLAY_ARROW, "Play", "playTest", lambda e: self._play(False))
        # Eight labelled tools in one row clip their labels on a phone; two
        # rows of four there.
        roomy = CN.getDisplayWidth() >= CN.convertToPixels(100)
        actions = Container(GridLayout(1, 8) if roomy else GridLayout(2, 4))
        actions.addAll(self._modeButton, theme, wider, surprise, ai, check, self._watchButton, play)

        self._status.setName("editorStatus")
        south = BoxLayout.encloseY(self._palette, actions, self._status)
        south.setUIID("EditorBar")
        self.add(BorderLayout.CENTER, self._canvas)
        self.add(BorderLayout.SOUTH, south)
        self._rebuild()
        self.say("Paint with the brushes; Check proves the level can be won")

    def _leave(self):
        from ledge.ui import nav
        self._save()
        nav.home()

    def _load(self, sketch):
        text = sketch.replace("\r\n", "\n")
        cut = text.find("\n---\n")
        if cut < 0:
            text = blank()
            cut = text.find("\n---\n")
        self._header = text[0:cut]
        self._rows = []
        body = text[cut + 5:]
        start = 0
        while start < len(body) and len(self._rows) < LevelGenerator.ROWS:
            nl = body.find("\n", start)
            self._rows.append(list(body[start:] if nl < 0 else body[start:nl]))
            start = len(body) if nl < 0 else nl + 1
        width = 0
        for r in self._rows:
            width = max(width, len(r))
        while len(self._rows) < LevelGenerator.ROWS:
            self._rows.append([])
        for r in self._rows:
            while len(r) < width:
                r.append(".")
        self._proof = None
        if self._watchButton is not None:
            self._watchButton.setEnabled(False)
        self._canvas.scroll = 0

    def sketch(self):
        """The sketch as text."""
        parts = [self._header, "\n---\n"]
        for r in self._rows:
            parts.append("".join(r))
            parts.append("\n")
        return "".join(parts)

    def theme(self):
        key = "\"theme\": \""
        at = self._header.find(key)
        if at < 0:
            return "meadow"
        end = self._header.find("\"", at + len(key))
        t = "meadow" if end < 0 else self._header[at + len(key):end]
        for known in THEMES:
            if known == t:
                return t
        return "meadow"

    def _nextTheme(self):
        now = self.theme()
        i = 0
        while i < len(THEMES) and THEMES[i] != now:
            i += 1
        nxt = THEMES[(i + 1) % len(THEMES)]
        key = "\"theme\": \""
        at = self._header.find(key)
        if at < 0:
            self._header = self._header[0:1] + key + nxt + "\", " + self._header[1:]
        else:
            end = self._header.find("\"", at + len(key))
            self._header = self._header[0:at + len(key)] + nxt + self._header[end:]
        self._art = None
        self._buildPalette()
        self._edited()
        self.say("World: " + ui.caps(nxt) + (" (2.5D)" if nxt == "sky" else ""))

    def _setPainting(self, on):
        self._painting = on
        self._modeButton.setText("Paint" if on else "Pan")
        FontImage.setMaterialIcon(self._modeButton,
                                  FontImage.MATERIAL_BRUSH if on else FontImage.MATERIAL_PAN_TOOL, 3.5)
        self._modeButton.getParent().revalidate()

    def _widen(self, cols):
        for r in range(len(self._rows)):
            fill = "#" if r >= len(self._rows) - 2 else "."
            for i in range(cols):
                self._rows[r].append(fill)
        self._edited()

    def put(self, c, r):
        """Puts the brush at a cell. Only one start and one goal may exist, so
        painting either moves it."""
        if r < 0 or r >= len(self._rows) or c < 0 or c >= len(self._rows[r]) or self._rows[r][c] == self._brush:
            return
        if self._brush == "S" or self._brush == "X":
            for row in self._rows:
                for i in range(len(row)):
                    if row[i] == self._brush:
                        row[i] = "."
        self._rows[r][c] = self._brush
        self._edited()

    def _edited(self):
        self._proof = None
        self._watchButton.setEnabled(False)
        self._rebuild()
        self._canvas.repaint()

    def _rebuild(self):
        """Recompiles the sketch into a world for drawing. A sketch the compiler
        refuses keeps the last world on screen and says why."""
        try:
            self._world = LevelData.parse(LevelSketch.compile(self.sketch())).createWorld(7)
        except Exception as e:
            self.say("Not a level yet: " + str(e.getMessage()))

    def art(self):
        if self._art is None:
            self._art = LedgeArt(self.theme())
        return self._art

    def world(self):
        return self._world

    def isPainting(self):
        return self._painting

    def rowCount(self):
        return len(self._rows)

    def colCount(self):
        return 0 if len(self._rows) == 0 else len(self._rows[0])

    def _buildPalette(self):
        self._palette.removeAll()
        allBrushes = TILES + LevelSketch.THINGS
        for i in range(len(allBrushes)):
            ch = allBrushes[i]
            b = Button("", "BrushOn" if ch == self._brush else "Brush")
            b.setName("brush-" + str(ord(ch)))
            icon = self._icon(ch)
            if icon is not None:
                b.setIcon(icon)
            elif ch == ".":
                FontImage.setMaterialIcon(b, FontImage.MATERIAL_BACKSPACE, ui.iconMm(4.5))
            else:
                b.setText(ch)
            b.addActionListener(self._brushPicked(ch, b))
            self._palette.add(b)
        self._palette.revalidate()

    def _brushPicked(self, ch, b):
        def picked(e):
            self._brush = ch
            self._setPainting(True)
            for k in range(self._palette.getComponentCount()):
                other = self._palette.getComponentAt(k)
                other.setUIID("BrushOn" if other == b else "Brush")
            self._palette.repaint()
        return picked

    def _icon(self, ch):
        """A brush's picture: the game's art for that tile, or for the thing the
        letter places, read out of a one-cell level holding just it."""
        key = self.theme() + ch
        if key not in self._icons:
            self._icons[key] = self._drawIcon(ch)
        return self._icons[key]

    def _drawIcon(self, ch):
        size = ui.mm(7)
        img = None
        a = self.art()
        t = TILES.find(ch)
        if t >= 0:
            cells = [1, 25, 16, 17, 26, 27, 29]
            img = a.cell(cells[t]) if t < len(cells) else None
        else:
            try:
                sb = [self._header, "\n---\n"]
                marks = "S...X" if (ch == "S" or ch == "X") else "S." + ch + ".X"
                # A full-height level: a tall thing such as a gate reaches
                # up from its cell, and in a four-row probe it reached past
                # the top and the level was refused.
                for r in range(13):
                    sb.append("......\n")
                sb.append(marks + ".\n######\n######\n")
                w = LevelData.parse(LevelSketch.compile("".join(sb))).createWorld(1)
                if ch == "S":
                    img = a.sheet(w.getPlayer()).getFrame(0)
                elif ch == "X":
                    img = a.goal(1, 1, 0)
                else:
                    for e in w.getEntities():
                        ei = a.entity(e, 0)
                        if ei is not None:
                            img = ei
                            break
                    if img is None:
                        for actor in w.getActors():
                            if actor != w.getPlayer():
                                img = a.sheet(actor).getFrame(0)
                                break
            except Exception as e:
                Log.p("Editor: no icon for '" + ch + "': " + str(e))
                img = None
        return None if img is None else img.scaled(size, size)

    def _tool(self, icon, text, name, go):
        b = Button(text, "EditorTool")
        b.setName(name)
        b.setTextPosition(Component.BOTTOM)
        FontImage.setMaterialIcon(b, icon, 3.5)
        b.addActionListener(go)
        return b

    def say(self, text):
        self._status.setText(text)
        if self._status.getParent() is not None:
            self._status.getParent().revalidate()

    def _check(self):
        """Runs the solver off the EDT; a later edit makes its answer stale, and a
        stale answer is dropped."""
        sk = self.sketch()
        self._generation += 1
        mine = self._generation
        self.say("Looking for a way through...")

        def landed(run):
            if mine != self._generation or sk != self.sketch():
                return
            if run is None:
                self.say("No way through was found; open a gap or lower a wall")
                return
            self._proof = run.encode()
            self._watchButton.setEnabled(True)
            self.say("It can be won: " + Scoring.time(run.length()) + " for the solver. Watch shows how")

        def solve():
            run = LevelGenerator.check(sk, BUDGET)
            CN.callSerially(lambda: landed(run))

        CN.startThread(solve, "solver").start()

    def _play(self, watch):
        from ledge.ui.playform import PlayForm
        self._save()
        try:
            level = LevelData.parse(LevelSketch.compile(self.sketch()))
        except Exception as e:
            self.say("Not a level yet: " + str(e.getMessage()))
            return
        keep = self.sketch()
        view = LedgeView(level, self.theme(), self.theme() == "sky", 7)
        if watch and self._proof is not None:
            view.setAutopilot(self._proof)
        PlayForm.test(view, "The solver's run" if watch else "Play-test",
                      lambda: EditorForm(keep).showBack()).show()

    def _surprise(self):
        self._generateOffline("", Random().nextInt(1 << 30))

    def _generateOffline(self, words, seed):
        self._generation += 1
        mine = self._generation
        self.say("Building a level...")

        def landed(sk):
            if mine != self._generation:
                return
            if sk is None:
                self.say("Nothing finishable came out of that; try again")
                return
            self._adopt(sk, "A new level, already proven finishable")

        def build():
            sk = LevelGenerator.solvable(words, seed, BUDGET)
            CN.callSerially(lambda: landed(sk))

        CN.startThread(build, "generator").start()

    def _adopt(self, sk, message):
        self._load(sk)
        self._art = None
        self._buildPalette()
        self._rebuild()
        self._canvas.repaint()
        self._save()
        self.say(message)

    def _describe(self):
        field = TextField("", "A long cave with ladders and spikes", 40, TextField.ANY)
        field.setName("describeField")
        # Built by hand rather than with Dialog.show(title, component, ...),
        # which gave the field no height: the request was typed into a
        # field nobody could see.
        dialog = Dialog("Describe a level", BorderLayout())
        field.setUIID("TextField")
        pref = field.getPreferredSize()
        field.setPreferredH(max(pref.getHeight(), CN.convertToPixels(9)))
        made = [False]

        def make_it(e):
            made[0] = True
            dialog.dispose()

        make = Button("Make it", "DialogAction")
        make.setName("describeMake")
        make.addActionListener(make_it)
        cancel = Button("Cancel", "DialogAction")
        cancel.addActionListener(lambda e: dialog.dispose())
        dialog.add(BorderLayout.CENTER, BoxLayout.encloseY(
            SpanLabel("Say what to build; the solver proves it before you get it.", "DialogBody"), field))
        dialog.add(BorderLayout.SOUTH, GridLayout.encloseIn(2, cancel, make))
        # Margins rather than show(): a packed dialog shrinks to the title
        # and clips both actions on a phone.
        side = CN.getDisplayWidth() // 12
        h = (dialog.getDialogComponent().getPreferredH() + dialog.getTitleComponent().getPreferredH()
             + CN.convertToPixels(14))
        top = max(0, (CN.getDisplayHeight() - h) // 2)
        dialog.show(top, top, side, side)
        if not made[0]:
            return
        words = field.getText()
        seed = Random().nextInt(1 << 30)
        if session.user() is None:
            self._generateOffline(words, seed)
            return
        self._generation += 1
        mine = self._generation
        self.say("Asking for a level...")

        def got(dto):
            if mine == self._generation:
                if dto.note() is not None:
                    note = dto.note()
                elif dto.source() == "ai":
                    note = "Drawn by the model and proven finishable"
                else:
                    note = "Built from your words and proven finishable"
                self._adopt(dto.sketch(), note)

        def failed(status, message):
            if mine == self._generation:
                self._generateOffline(words, seed)

        api.levels().generate(GenerateDto(words, seed),
                              Net.to(lambda dto: ui.later(lambda: got(dto)),
                                     lambda status, message: ui.later(lambda: failed(status, message))))

    def _save(self):
        Storage.getInstance().writeObject(STORE, self.sketch())


class _Canvas(Component):
    """The level, drawn cell by cell with the world's art; drag to paint or
    pan."""

    def __init__(self, editor):
        super().__init__()
        self._ed = editor
        self.scroll = 0
        self._lastX = 0
        self.setFocusable(True)
        self.setUIID("EditorCanvas")

    def cell(self):
        return max(8, self.getHeight() // LevelGenerator.ROWS)

    def calcPreferredSize(self):
        return Dimension(CN.getDisplayWidth(), CN.convertToPixels(6) * LevelGenerator.ROWS)

    def paint(self, g):
        x0 = self.getX()
        y0 = self.getY()
        ts = self.cell()
        g.setColor(self._sky())
        g.fillRect(x0, y0, self.getWidth(), self.getHeight())
        cols = self._ed.colCount()
        first = max(0, self.scroll // ts)
        last = min(cols - 1, (self.scroll + self.getWidth()) // ts + 1)
        a = self._ed.art()
        world = self._ed.world()
        grid = None if world is None else world.getGrid()
        g.setColor(0xffffff)
        g.setAlpha(40)
        for c in range(first, last + 1):
            g.drawLine(x0 + c * ts - self.scroll, y0, x0 + c * ts - self.scroll, y0 + ts * LevelGenerator.ROWS)
        for r in range(LevelGenerator.ROWS + 1):
            g.drawLine(x0, y0 + r * ts, x0 + self.getWidth(), y0 + r * ts)
        g.setAlpha(255)
        if grid is not None:
            for r in range(grid.getRows()):
                c = first
                while c <= last and c < grid.getCols():
                    img = a.tile(grid, c, r)
                    if img is not None:
                        g.drawImage(img, x0 + c * ts - self.scroll, y0 + r * ts, ts, ts)
                    c += 1
            k = ts / float(grid.getTileSize() >> 16)
            goal = world.getGoal()
            gi = a.goal(goal[2], goal[3], 0)
            if gi is not None:
                self._sprite(g, gi, goal[0], goal[1], goal[2], goal[3], k)
            for e in world.getEntities():
                ei = a.entity(e, 0)
                if ei is not None:
                    self._sprite(g, ei, e.x, e.y, e.w, e.h, k)
            for actor in world.getActors():
                b = actor.getBody()
                self._sprite(g, a.sheet(actor).getFrame(0), b.x, b.y, b.w, b.h, k)

    def _sprite(self, g, img, fx, fy, fw, fh, k):
        """Draws art over a fixed-point box: as wide as it is tall, standing on
        the box's bottom edge and centred on it, as the game draws it."""
        w = (fw >> 16) * k
        h = (fh >> 16) * k
        size = max(w, h) * 1.15
        x = int(self.getX() + (fx >> 16) * k + w / 2 - size / 2) - self.scroll
        y = int(self.getY() + (fy >> 16) * k + h - size)
        g.drawImage(img, x, y, int(size), int(size))

    def _sky(self):
        t = self._ed.theme()
        if t == "cavern":
            return 0x2b2540
        if t == "foundry":
            return 0x3a3236
        if t == "forge":
            return 0x40201c
        if t == "sky":
            return 0x9fd4f2
        return 0xa8dcf0

    def _touch(self, x, y):
        ts = self.cell()
        self._ed.put((x - self.getAbsoluteX() + self.scroll) // ts, (y - self.getAbsoluteY()) // ts)

    def pointerPressed(self, x, y):
        self._lastX = x
        if self._ed.isPainting():
            self._touch(x, y)

    def pointerDragged(self, x, y):
        if self._ed.isPainting():
            self._touch(x, y)
        else:
            mx = max(0, self._ed.colCount() * self.cell() - self.getWidth())
            self.scroll = max(0, min(mx, self.scroll + self._lastX - x))
            self._lastX = x
            self.repaint()
