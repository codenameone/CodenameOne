"""Draws an arena as cut paper on a notebook page, and feeds it the player's
thumbs, keys or gamepad.

Everything is a ``Sprite`` from ``com.codename1.gaming``: the ruled lines are
stretched one-pixel sprites strung between the points of the sheet, so
they ripple when the sheet does; every creature is drawn twice, the first
time tinted black and offset, which is the shadow that makes it read as a
cut-out lying on the page; and every kill leaves an ink stain, so a long
run turns the page into a mess of colour.

The arena is stepped at a fixed 60 Hz from ``update``, on the render
thread. The HUD reads it from the EDT; it only reads numbers, and a frame
that shows a score one step old is not worth a lock."""
import math

from java.com.codename1.gaming import Gamepad, Gamepads, GameView, Sprite
from java.com.codename1.ui import CN, Display

from papercut.play import arena as ar
from papercut.play import art, sfx
from papercut.play import enemy as en

# The paper colours: ruled lines, the margin, graphite.
RULE = 0x6f9fd8
MARGIN = 0xe0706a
GRAPHITE = 0x3a3f4a
DESK = 0x8f6e4c
_MAX_STAINS = 170
_MAX_SCRAPS = 520


def argb(alpha, rgb):
    """``alpha`` (0 to 255) over ``rgb``, as the signed int Java takes."""
    v = ((int(alpha) & 0xff) << 24) | (int(rgb) & 0xffffff)
    return v - (1 << 32) if v >= (1 << 31) else v


class Host:
    """What the screen around the arena wants to hear. PlayForm and the menu
    implement it; it is called through Python only."""

    def runOver(self, arena):
        """The run ended; called on the EDT."""

    def hudChanged(self):
        """Something on the HUD changed; called on the render thread."""


class Stick:
    """One floating thumb stick, in view pixels."""

    def __init__(self):
        self.active = False
        self.cx = 0.0
        self.cy = 0.0
        self.x = 0.0
        self.y = 0.0

    def axisX(self, radius):
        return _clampUnit((self.x - self.cx) / radius) if self.active else 0.0

    def axisY(self, radius):
        return _clampUnit((self.y - self.cy) / radius) if self.active else 0.0


def _clampUnit(v):
    return 1.0 if v > 1 else -1.0 if v < -1 else v


class _Scrap:
    """A torn bit of paper or a drop of ink, flying."""

    def __init__(self):
        self.image = None
        self.x = 0.0
        self.y = 0.0
        self.vx = 0.0
        self.vy = 0.0
        self.rot = 0.0
        self.spin = 0.0
        self.life = 0.0
        self.max = 0.0
        self.size = 0.0
        self.colour = 0
        self.ink = False


class _Pool:
    """A set of sprites sharing one image and layer, handed out each frame;
    the ones not handed out this frame are hidden, never removed, so the
    scene is not re-sorted every frame."""

    def __init__(self, view, image, z):
        self._view = view
        self.image = image
        self.z = z
        self.sprites = []
        self.used = 0

    def take(self):
        if self.used < len(self.sprites):
            s = self.sprites[self.used]
        else:
            s = Sprite(art.get(self.image))
            s.setZOrder(self.z)
            self.sprites.append(s)
            self._view.getScene().add(s)
        self.used += 1
        s.setVisible(True)
        s.setRotation(0.0)
        s.setAnchor(0.5, 0.5)
        s.setColor(-1)
        return s

    def end(self):
        for i in range(self.used, len(self.sprites)):
            self.sprites[i].setVisible(False)
        self.used = 0


class ArenaView(GameView):
    def __init__(self, arena):
        super().__init__()
        self.setName("arena")
        self._arena = None
        self._autopilot = None
        self._host = None
        self._zoom = 1.0
        self._camX = ar.WIDTH / 2
        self._camY = ar.HEIGHT / 2
        self._shake = 0.0
        self._time = 0.0
        self._overSent = False
        self._hudTick = 0
        self._bombTapped = False
        # The two floating sticks: a thumb lands anywhere on its half and the
        # stick is centred where it landed. Written on the EDT by the pointer
        # callbacks, read on the render thread.
        self.move = Stick()
        self.aim = Stick()
        self._pools = []
        self._layered = {}
        self._lines = self._pool("fx_px", 1)
        self._paper = self._pool("tex_sheet", 0)
        self._desk = self._pool("tex_kraft", -2)
        self._slab = self._pool("fx_px", -1)
        self._stains = [self._pool("ink_" + str(i), 2) for i in range(6)]
        self._flat = self._pool("fx_px", 9)
        # A stain is (x, y, rotation, scale, colour, variant); a ring buffer,
        # so the oldest soak away when the page is full.
        self._stainData = [None] * _MAX_STAINS
        self._stainNext = 0
        self._scraps = []
        self.setFixedTimestep(ar.STEP)
        self.setArena(arena)

    def _pool(self, image, z):
        p = _Pool(self, image, z)
        self._pools.append(p)
        return p

    def _cut(self, image, z):
        """The shadow pool (layer ``z``) and the paper pool (``z + 1``) for an image."""
        key = image + "@" + str(z)
        p = self._layered.get(key)
        if p is None:
            p = (self._pool(image, z), self._pool(image, z + 1))
            self._layered[key] = p
        return p

    def setHost(self, host):
        self._host = host

    def setArena(self, arena):
        """Replaces the run being drawn: a new game, or the menu's background run."""
        self._arena = arena
        arena.setListener(self)
        self._overSent = False
        self._stainNext = 0
        for i in range(len(self._stainData)):
            self._stainData[i] = None
        self._scraps.clear()
        self._camX = arena.shipX
        self._camY = arena.shipY

    def getArena(self):
        return self._arena

    def setAutopilot(self, bot):
        """Lets the bot fly instead of the player; None hands control back."""
        self._autopilot = bot

    def getZoom(self):
        return self._zoom

    def onSetup(self, d):
        self.setClearColor(argb(255, DESK))

    # ---- the frame ----

    def update(self, deltaSeconds):
        dt = float(deltaSeconds)
        self._time += dt
        arena = self._arena
        if self._autopilot is not None:
            self._autopilot.think(arena, dt)
        else:
            self._readControls()
        arena.step(dt)
        if arena.over and not self._overSent and self._host is not None:
            self._overSent = True
            host = self._host
            CN.callSerially(lambda: host.runOver(arena))
        self._stepScraps(dt)
        self._layout(dt)
        self._draw()
        self._hudTick += 1
        if self._host is not None and self._hudTick % 4 == 0:
            self._host.hudChanged()

    def _layout(self, dt):
        """Fits about 1150 by 700 sheet units on screen, whatever its shape, and
        follows the quill, but never so far that the page leaves the screen
        by more than a margin of desk."""
        a = self._arena
        w = max(1, self.getWidth())
        h = max(1, self.getHeight())
        self._zoom = max(w / 1150.0, h / 700.0)
        halfW = w / self._zoom / 2
        halfH = h / self._zoom / 2
        m = 70.0
        tx = a.shipX if a.shipAlive else ar.WIDTH / 2
        ty = a.shipY if a.shipAlive else ar.HEIGHT / 2
        tx = ar.WIDTH / 2 if halfW * 2 > ar.WIDTH + 2 * m else ar.clamp(tx, halfW - m, ar.WIDTH - halfW + m)
        ty = ar.HEIGHT / 2 if halfH * 2 > ar.HEIGHT + 2 * m else ar.clamp(ty, halfH - m, ar.HEIGHT - halfH + m)
        k = min(1.0, dt * 5)
        self._camX += (tx - self._camX) * k
        self._camY += (ty - self._camY) * k
        self._shake = max(0.0, self._shake - dt * 30)

    def _sx(self, x):
        jitter = math.sin(self._time * 91) * self._shake if self._shake > 0 else 0.0
        return (x - self._camX + jitter) * self._zoom + self.getWidth() / 2.0

    def _sy(self, y):
        jitter = math.cos(self._time * 73) * self._shake if self._shake > 0 else 0.0
        return (y - self._camY + jitter) * self._zoom + self.getHeight() / 2.0

    def _draw(self):
        self._drawPage()
        self._drawStains()
        self._drawDrops()
        self._drawEnemies()
        self._drawShots()
        self._drawQuill()
        self._drawScraps()
        self._drawFlash()
        for p in self._pools:
            p.end()

    def _drawPage(self):
        zoom = self._zoom
        vw = self.getWidth()
        vh = self.getHeight()
        # The desk: kraft paper tiles under everything.
        tile = 512 * zoom
        ox = self._sx(0.0) % tile
        if ox > 0:
            ox -= tile
        oy = self._sy(0.0) % tile
        if oy > 0:
            oy -= tile
        y = oy
        while y < vh:
            x = ox
            while x < vw:
                s = self._desk.take()
                s.setAnchor(0.0, 0.0)
                s.setPosition(x, y)
                s.setSize(tile + 1, tile + 1)
                s.setColor(argb(0xff, 0xd8c8b0))
                x += tile
            y += tile
        # The page's shadow on the desk, then the page.
        sh = self._slab.take()
        sh.setAnchor(0.0, 0.0)
        sh.setPosition(self._sx(0.0) + 10 * zoom, self._sy(0.0) + 14 * zoom)
        sh.setSize(ar.WIDTH * zoom, ar.HEIGHT * zoom)
        sh.setColor(argb(0x50, 0))
        tx = 4
        ty = 3
        pw = ar.WIDTH / tx
        ph = ar.HEIGHT / ty
        for j in range(ty):
            for i in range(tx):
                s = self._paper.take()
                s.setAnchor(0.0, 0.0)
                s.setPosition(self._sx(i * pw), self._sy(j * ph))
                s.setSize(pw * zoom + 1, ph * zoom + 1)
        # The ruled lines, strung between the sheet's points.
        sheet = self._arena.sheet
        thick = max(1.0, 1.6 * zoom)
        rule = argb(0xa0, RULE)
        for r in range(1, sheet.rows - 1):
            yr = self._sy(r * sheet.spacing)
            if yr < -80 or yr > vh + 80:
                continue
            for c in range(sheet.cols - 1):
                x0 = self._sx(sheet.x(c, r))
                x1 = self._sx(sheet.x(c + 1, r))
                if x1 < -10 or x0 > vw + 10:
                    continue
                self._segment(x0, self._sy(sheet.y(c, r)), x1, self._sy(sheet.y(c + 1, r)), thick, rule)
        mc = 3
        margin = argb(0xb0, MARGIN)
        for r in range(sheet.rows - 1):
            self._segment(self._sx(sheet.x(mc, r)), self._sy(sheet.y(mc, r)), self._sx(sheet.x(mc, r + 1)),
                          self._sy(sheet.y(mc, r + 1)), thick * 1.4, margin)

    def _segment(self, x0, y0, x1, y1, thick, colour):
        dx = x1 - x0
        dy = y1 - y0
        ln = math.sqrt(dx * dx + dy * dy)
        if ln < 0.5:
            return
        s = self._lines.take()
        s.setAnchor(0.0, 0.5)
        s.setPosition(x0, y0)
        s.setSize(ln + 0.5, thick)
        s.setRotation(ar.deg(dx, dy))
        s.setColor(colour)

    def _drawStains(self):
        zoom = self._zoom
        w = self.getWidth()
        h = self.getHeight()
        for st in self._stainData:
            if st is None:
                continue
            x = self._sx(st[0])
            y = self._sy(st[1])
            size = st[3] * zoom
            if x < -size or y < -size or x > w + size or y > h + size:
                continue
            s = self._stains[int(st[5])].take()
            s.setPosition(x, y)
            s.setSize(size, size)
            s.setRotation(st[2])
            s.setColor(argb(0x78, int(st[4])))

    def _drawDrops(self):
        p = self._cut("p_drop", 3)
        for d in self._arena.drops:
            if d.life < 1.6 and int(d.life * 8) % 2 == 0:
                continue
            bob = math.sin(self._time * 6 + d.x) * 2
            self._put(p, self._sx(d.x), self._sy(d.y) + bob * self._zoom, 22.0, 22.0, 0.0, -1, 3.0)

    def _drawEnemies(self):
        for e in self._arena.enemies:
            if e.dead:
                continue
            if e.kind == en.GATE:
                self._drawGate(e)
                continue
            drawn = min(1.0, e.age / ar.SPAWN_TIME)
            size = e.r * (2.6 if e.kind == en.INKWELL else 2.9)
            scale = 0.3 + 0.7 * drawn
            alpha = int(255 * drawn)
            wob = 1 + math.sin(self._time * 5) * 0.06 if e.kind == en.INKWELL else 1.0
            p = self._cut(art.enemyImage(e), 5)
            self._put(p, self._sx(e.x), self._sy(e.y), size * scale * wob, size * scale / wob, e.angle,
                      argb(alpha, 0xffffff), 1.0 if drawn < 1 else 5.0)
            if drawn < 1:
                # The pencil circle it is being drawn inside.
                ring = self._cut("fx_ring", 4)[1].take()
                rs = size * (2 - drawn) * self._zoom
                ring.setPosition(self._sx(e.x), self._sy(e.y))
                ring.setSize(rs, rs)
                ring.setColor(argb(160 * (1 - drawn), GRAPHITE))

    def _drawGate(self, g):
        zoom = self._zoom
        drawn = min(1.0, g.age / ar.SPAWN_TIME)
        rad = math.radians(g.angle)
        hx = math.cos(rad) * g.r
        hy = math.sin(rad) * g.r
        a = int(230 * drawn)
        strip = self._flat.take()
        strip.setPosition(self._sx(g.x), self._sy(g.y))
        strip.setSize(g.r * 2 * zoom, 7 * zoom)
        strip.setRotation(g.angle)
        strip.setColor(argb(a, 0x9fd0e8))
        p = self._cut("fx_dot", 6)
        for s in (-1, 1):
            self._put(p, self._sx(g.x + hx * s), self._sy(g.y + hy * s), 22.0, 22.0, 0.0, argb(a, 0x2f6fa0), 3.0)

    def _drawShots(self):
        p = self._cut("fx_stroke", 7)
        colour = argb(0xff, GRAPHITE)
        for s in self._arena.shots:
            self._put(p, self._sx(s.x), self._sy(s.y), 26.0, 8.0, s.angle, colour, 2.0)

    def _drawQuill(self):
        a = self._arena
        if not a.shipAlive:
            return
        zoom = self._zoom
        p = self._cut("quill", 9)
        bank = 1 - min(0.25, abs(a.shipVx * a.shipVy) / 400000.0)
        self._put(p, self._sx(a.shipX), self._sy(a.shipY), 50.0, 50 * bank, a.shipAngle, -1, 7.0)
        # Where the pencil points.
        rad = math.radians(a.aimAngle)
        dot = self._cut("fx_dot", 11)[1].take()
        dot.setPosition(self._sx(a.shipX + math.cos(rad) * 46), self._sy(a.shipY + math.sin(rad) * 46))
        dot.setSize(7 * zoom, 7 * zoom)
        dot.setColor(argb(0x90, GRAPHITE))
        if a.shield > 0:
            ring = self._cut("fx_ring", 11)[1].take()
            rs = (64 + math.sin(self._time * 14) * 4) * zoom
            ring.setPosition(self._sx(a.shipX), self._sy(a.shipY))
            ring.setSize(rs, rs)
            ring.setColor(argb(200 * min(1.0, a.shield), RULE))

    def _put(self, p, x, y, w, h, rot, colour, lift):
        """Draws one cut-out: its shadow ``lift`` sheet units down and right, then
        the paper."""
        zoom = self._zoom
        s = p[0].take()
        s.setPosition(x + lift * zoom * 0.7, y + lift * zoom)
        s.setSize(w * zoom, h * zoom)
        s.setRotation(rot)
        s.setColor(argb(((colour >> 24) & 0xff) * 80 // 255, 0))
        f = p[1].take()
        f.setPosition(x, y)
        f.setSize(w * zoom, h * zoom)
        f.setRotation(rot)
        f.setColor(colour)

    def _drawScraps(self):
        zoom = self._zoom
        for s in self._scraps:
            a = min(1.0, s.life / (s.max * 0.5))
            p = self._cut(s.image, 12)
            if s.ink:
                d = p[1].take()
                d.setPosition(self._sx(s.x), self._sy(s.y))
                d.setSize(s.size * zoom, s.size * zoom)
                d.setColor(argb(230 * a, s.colour))
            else:
                self._put(p, self._sx(s.x), self._sy(s.y), s.size, s.size, s.rot, argb(255 * a, s.colour), 4.0)

    def _drawFlash(self):
        f = self._arena.eraseFlash()
        if f <= 0:
            return
        s = self._flat.take()
        s.setAnchor(0.0, 0.0)
        s.setPosition(0.0, 0.0)
        s.setSize(float(self.getWidth()), float(self.getHeight()))
        s.setColor(argb(f / 0.6 * 220, 0xfff6ee))

    # ---- effects ----

    def _stepScraps(self, dt):
        scraps = self._scraps
        for i in range(len(scraps) - 1, -1, -1):
            s = scraps[i]
            s.life -= dt
            if s.life <= 0:
                del scraps[i]
                continue
            drag = 1 - min(1.0, dt * (4 if s.ink else 2.2))
            s.vx *= drag
            s.vy *= drag
            s.x += s.vx * dt
            s.y += s.vy * dt
            s.rot += s.spin * dt
            s.spin *= drag

    def _scrap(self, x, y, colour, speed, ink):
        if len(self._scraps) >= _MAX_SCRAPS:
            return
        rnd = self._arena.rnd
        s = _Scrap()
        a = rnd() * 6.2832
        v = speed * (0.3 + rnd())
        s.x = x
        s.y = y
        s.vx = math.cos(a) * v
        s.vy = math.sin(a) * v
        s.rot = rnd() * 360
        s.spin = (rnd() - 0.5) * 1400
        s.max = 0.5 + rnd() * 0.4 if ink else 0.7 + rnd() * 0.8
        s.life = s.max
        s.size = 5 + rnd() * 7 if ink else 9 + rnd() * 10
        s.colour = colour
        s.ink = ink
        s.image = "fx_dot" if ink else "fx_scrap"
        self._scraps.append(s)

    def _stain(self, x, y, colour, size):
        rnd = self._arena.rnd
        self._stainData[self._stainNext] = (x, y, rnd() * 360, size * (0.8 + rnd() * 0.6), colour, int(rnd() * 6))
        self._stainNext = (self._stainNext + 1) % _MAX_STAINS

    # ---- what the arena reports ----

    def burst(self, x, y, colour, size, big):
        n = 30 if big else 12
        for i in range(n):
            self._scrap(x, y, colour, 420 if big else 280, False)
        for i in range(n // 2):
            self._scrap(x, y, colour, 520 if big else 340, True)
        self._stain(x, y, colour, size * (4.5 if big else 3.2))
        if big:
            self._shake = max(self._shake, 7.0)
        a = self._arena
        sfx.play(sfx.SPLASH if big else (sfx.POP if a.kills % 2 == 0 else sfx.POP2), 1.0 if big else 0.7,
                 0.85 + a.rnd() * 0.3)

    def fired(self, streams):
        sfx.play(sfx.SHOT, 0.35, 1.1 + self._arena.rnd() * 0.2)

    def hit(self, x, y):
        self._scrap(x, y, GRAPHITE, 200, True)
        sfx.play(sfx.HIT, 0.5, 1.2)

    def spawned(self, e):
        if e.kind == en.INKWELL or e.kind == en.GATE:
            sfx.play(sfx.FLIP, 0.6, 1.0)

    def picked(self, x, y, multiplier):
        sfx.play(sfx.SPRING, 0.35, 0.9 + multiplier * 0.04)

    def quillLost(self, x, y, livesLeft):
        for i in range(46):
            self._scrap(x, y, 0xfaf7ee, 520, False)
        self._stain(x, y, GRAPHITE, 150.0)
        self._shake = 16.0
        sfx.play(sfx.TEAR, 1.0, 0.8)
        sfx.play(sfx.BOOM, 0.7, 1.0)
        _rumble(0.9, 400)

    def erased(self, x, y):
        self._shake = 12.0
        sfx.play(sfx.FLIP2, 1.0, 0.7)
        _rumble(0.6, 250)

    def extraLife(self):
        sfx.play(sfx.BELL, 0.8, 1.0)

    def over(self):
        sfx.play(sfx.TEAR, 1.0, 0.6)

    # ---- controls ----

    def stickRadius(self):
        """The stick radius in pixels: how far a thumb travels for full speed."""
        return float(CN.convertToPixels(9))

    def _readControls(self):
        """Thumbs, keys and gamepad, whichever is pushing hardest, become the
        arena's controls.

        - Touch: a floating stick on each half -- left moves, right aims and
          fires while held. The eraser is the button the HUD draws top right.
        - Keyboard: WASD moves, the arrow keys aim and fire, Space erases.
        - Mouse (desktop): the pencil follows the pointer and fires while the
          button is held.
        - Gamepad: left stick moves, right stick aims and fires, A or either
          shoulder erases."""
        a = self._arena
        inp = self.getInput()
        r = self.stickRadius()
        mx = self.move.axisX(r)
        my = self.move.axisY(r)
        ax = self.aim.axisX(r)
        ay = self.aim.axisY(r)
        fire = self.aim.active and (ax * ax + ay * ay) > 0.09

        kx = (1 if _key(inp, "d") else 0) - (1 if _key(inp, "a") else 0)
        ky = (1 if _key(inp, "s") else 0) - (1 if _key(inp, "w") else 0)
        if kx != 0 or ky != 0:
            mx = float(kx)
            my = float(ky)
        akx = (1 if inp.isGameKeyDown(Display.GAME_RIGHT) else 0) - (1 if inp.isGameKeyDown(Display.GAME_LEFT) else 0)
        aky = (1 if inp.isGameKeyDown(Display.GAME_DOWN) else 0) - (1 if inp.isGameKeyDown(Display.GAME_UP) else 0)
        if akx != 0 or aky != 0:
            ax = float(akx)
            ay = float(aky)
            fire = True
        if CN.isDesktop() and not self.aim.active and not self.move.active and akx == 0 and aky == 0:
            ax = inp.getPointerX() - self._sx(a.shipX)
            ay = inp.getPointerY() - self._sy(a.shipY)
            fire = inp.isPointerDown()
        g = Gamepads.getGamepad(0)
        bomb = inp.wasKeyPressed(ord(" ")) or self._bombTapped
        self._bombTapped = False
        if g is not None and g.isConnected():
            gx = g.getAxis(Gamepad.AXIS_LEFT_X)
            gy = g.getAxis(Gamepad.AXIS_LEFT_Y)
            if gx * gx + gy * gy > 0.02:
                mx = gx
                my = gy
            rx = g.getAxis(Gamepad.AXIS_RIGHT_X)
            ry = g.getAxis(Gamepad.AXIS_RIGHT_Y)
            if rx * rx + ry * ry > 0.09:
                ax = rx
                ay = ry
                fire = True
            bomb = (bomb or inp.wasGamepadButtonPressed(Gamepad.BUTTON_A)
                    or inp.wasGamepadButtonPressed(Gamepad.BUTTON_LEFT_SHOULDER)
                    or inp.wasGamepadButtonPressed(Gamepad.BUTTON_RIGHT_SHOULDER))
        a.moveX = mx
        a.moveY = my
        a.aimX = ax
        a.aimY = ay
        a.firing = fire
        if bomb:
            a.bombPressed = True

    def eraserButton(self):
        """The eraser button, in view pixels: centre x, centre y, radius. The HUD
        draws it here and the touch handling keeps thumbs off it."""
        r = float(CN.convertToPixels(6))
        return (self.getWidth() - r * 1.6, r * 1.9, r)

    # The single-point pointer callbacks share these names with the
    # multi-touch ones, and a Python override answers both. GameView turns a
    # single point into the multi-touch call, so a scalar is passed on to it
    # and comes back here as arrays.

    def pointerPressed(self, x, y):
        if isinstance(x, int):
            super().pointerPressed(x, y)
            return
        super().pointerPressed(x, y)
        b = self.eraserButton()
        ax0 = self.getAbsoluteX()
        ay0 = self.getAbsoluteY()
        for i in range(len(x)):
            lx = float(x[i] - ax0)
            ly = float(y[i] - ay0)
            dx = lx - b[0]
            dy = ly - b[1]
            if dx * dx + dy * dy < b[2] * b[2] * 1.4:
                self._bombTapped = True
                continue
            s = self.move if lx < self.getWidth() / 2.0 else self.aim
            if not s.active:
                s.active = True
                s.cx = lx
                s.cy = ly
            s.x = lx
            s.y = ly

    def pointerDragged(self, x, y):
        if isinstance(x, int):
            super().pointerDragged(x, y)
            return
        super().pointerDragged(x, y)
        left = False
        right = False
        ax0 = self.getAbsoluteX()
        ay0 = self.getAbsoluteY()
        for i in range(len(x)):
            lx = float(x[i] - ax0)
            ly = float(y[i] - ay0)
            s = self._nearest(lx, ly)
            if s is None:
                continue
            s.x = lx
            s.y = ly
            left = left or s is self.move
            right = right or s is self.aim
        # A thumb missing from a multi-touch drag has lifted.
        if len(x) > 1:
            self.move.active = self.move.active and left
            self.aim.active = self.aim.active and right

    def pointerReleased(self, x, y):
        if isinstance(x, int):
            super().pointerReleased(x, y)
            return
        super().pointerReleased(x, y)
        if len(x) == 1:
            s = self._nearest(float(x[0] - self.getAbsoluteX()), float(y[0] - self.getAbsoluteY()))
            if s is not None:
                s.active = False
        else:
            self.move.active = False
            self.aim.active = False

    def _nearest(self, x, y):
        """The active stick a touch at (x, y) belongs to: the one whose thumb was
        last nearest, so a thumb that strays over the middle keeps its stick."""
        best = None
        bd = 3.4e38
        for s in (self.move, self.aim):
            if not s.active:
                continue
            dx = x - s.x
            dy = y - s.y
            d = dx * dx + dy * dy
            if d < bd:
                bd = d
                best = s
        return best

    def screenX(self, x):
        """Screen position of a sheet point, for the HUD."""
        return self._sx(x)

    def screenY(self, y):
        return self._sy(y)


def _key(inp, c):
    return inp.isKeyDown(ord(c)) or inp.isKeyDown(ord(c.upper()))


def _rumble(strength, ms):
    g = Gamepads.getGamepad(0)
    if g is not None and g.isConnected():
        g.rumble(strength, strength * 0.6, ms)
