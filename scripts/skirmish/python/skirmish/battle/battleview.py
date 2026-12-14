"""The arena in 3D, drawn with ``com.codename1.gaming``: animated glTF
characters (``actor``), glTF towers and scenery, and particle effects
(``effects``) under a perspective camera that looks down the field from
behind the player's king.

The simulation advances in fixed 50 ms ticks -- the rules' clock -- while the
screen redraws as fast as the device allows. Between two ticks every unit is
drawn part of the way from where it was to where it is, so a 20 Hz simulation
still moves smoothly at 60 or 120 Hz.

Nothing here decides anything. Units, hits and deaths all come from the
``Match`` the driver steps; this class only turns them into models,
animation, effects and sound. Placing a card is the one input: a card chosen
in the hand (a styled ``Button`` under the arena) and a press, drag and
release on the field. The press is turned into a point on the ground by
casting a ray from the camera through it."""
import math

from java.com.codename1.gaming import AnimatedModel, GameView, Model
from java.com.codename1.gpu import Material, Matrix4, Primitives, RenderState, Texture
from java.com.codename1.ui import CN
from java.com.codenameone.examples.skirmish.rules import Arena, CardDef, Cards, Event, Match
from java.java.util import Random

from skirmish.battle import actor as actors_mod, art, models, sfx
from skirmish.battle.actor import Actor
from skirmish.battle.effects import Effects
from skirmish.util import i32

TICK = 1.0 / Match.TICKS_PER_SECOND
_MAX_STEPS_PER_FRAME = 12
_FOV = 34.0
_FINALE_SECONDS = 3.4


def _round(v):
    return int(math.floor(v + 0.5))


class BattleView(GameView):
    """``hud`` (see ``setHud``) has ticked(match), placed(card) and
    ended(match)."""

    def __init__(self, driver):
        super().__init__()
        self._driver = driver
        self._actors = {}
        self._orbs = {}
        self._ruins = []
        self._fx = Random(7)
        self._inverse = Matrix4.identity()
        self._hud = None
        self._device = None
        self._effects = None
        self._quad = None
        self._sphere = None
        self._ringTexture = None
        self._ghost = None
        self._zone = None
        self._accumulator = 0.0
        self._alpha = 0.0
        self._selected = None
        self._hudTick = -1
        self._lastTick = -1
        self._ended = False
        self._cheered = False
        # Seconds into the finishing camera sweep, or -1 before the match
        # ends.
        self._finale = -1.0
        self._finaleX = 0.0
        self._finaleZ = 0.0
        self._sign = 1.0
        self.setClearColor(i32(0xff8fc4e8))
        self.setFocusable(True)

    def setHud(self, hud):
        self._hud = hud

    def driver(self):
        return self._driver

    def select(self, card):
        """The card the next press on the field places, or None."""
        self._selected = card

    def selected(self):
        return self._selected

    def onSetup(self, d):
        self._device = d
        self._sign = 1.0 if self._driver.me() == 0 else -1.0
        self.getLight().setDirection(-0.35, -1.0, -0.45).setColor(i32(0xfffff4e0)).setAmbientColor(i32(0xff8a8f9a))
        cam = self.getCamera()
        cam.setPerspective(_FOV, 1.0, 200.0)
        cam.setPosition(0.0, 33.0, 30.0)
        cam.setTarget(0.0, 0.0, 1.6)

        self._quad = Primitives.quad(d, 1.0)
        self._sphere = Primitives.sphere(d, 0.45, 10, 14, False)
        self._ringTexture = d.createTexture(64, 64, art.ring(64))
        self._ringTexture.setFilter(Texture.Filter.LINEAR)

        # The world beyond the field, then the field itself.
        meadow = d.createTexture(art.meadow())
        meadow.setWrap(Texture.Wrap.REPEAT)
        outside = self._flat(Material(Material.Type.LAMBERT).setTexture(meadow), 120.0, 120.0)
        outside.setPosition(0.0, -0.05, 0.0)
        self.addModel(outside)
        fw = self._arena().width() / Arena.TILE
        fh = self._arena().height() / Arena.TILE
        fieldTexture = d.createTexture(art.field(self._arena()))
        fieldTexture.setFilter(Texture.Filter.LINEAR)
        field = self._flat(Material(Material.Type.LAMBERT).setTexture(fieldTexture), fw, fh)
        field.setRotation(-90.0, 0.0 if self._sign > 0 else 180.0, 0.0)
        self.addModel(field)
        if fh > 32.0 or fw > 18.0:
            # A bigger Forge arena: step back until all of it is in view.
            k = max(fh / 32.0, fw / 18.0)
            cam.setPosition(0.0, 33.0 * k, 30.0 * k)

        self._scenery(fw, fh)
        self._obstacles()

        river = self._arena().riverTop() / Arena.TILE
        self._zone = self._flat(Material(Material.Type.UNLIT).setColor(i32(0x50e0302a))
                                .setRenderState(RenderState.transparent()), fw, river)
        self._zone.setPosition(0.0, 0.04, -fh / 2.0 + river / 2.0)
        self._zone.setVisible(False)
        self.addModel(self._zone)
        self._ghost = actors_mod.ringModel(self._quad, self._ringTexture, True, 1.0)
        self._ghost.setVisible(False)
        self.addModel(self._ghost)
        self._effects = Effects(d, self)

    def _flat(self, m, w, h):
        """A flat rectangle lying on the ground, ``w`` by ``h`` world
        units."""
        model = Model(self._quad, m)
        model.setRotation(-90.0, 0.0, 0.0)
        model.setScale(w, h, 1.0)
        return model

    def _prop(self, name, x, y, z, footprint):
        m = AnimatedModel(self._device, models.scene(name))
        b = actors_mod.bounds(m)
        s = footprint / max(0.01, max(b[3] - b[0], b[5] - b[2]))
        m.setScale(s)
        m.setPosition(x, y - b[1] * s, z)
        m.addTo(self)
        return m

    def _scenery(self, fw, fh):
        """Trees, hills and rocks around the field, the same every match."""
        r = Random(42)
        kinds = ["trees", "tree", "rock", "hill", "trees", "tree"]
        for i in range(26):
            side = -1.0 if i % 2 == 0 else 1.0
            x = side * (fw / 2.0 + 1.5 + r.nextFloat() * 6.0)
            z = -fh / 2.0 - 2.0 + r.nextFloat() * (fh + 4.0)
            kind = kinds[i % len(kinds)]
            size = 5.0 if kind == "hill" else 1.4 if kind == "rock" else 2.6 + r.nextFloat()
            m = self._prop(kind, x, 0.0, z, size)
            m.setRotation(0.0, r.nextFloat() * 360.0, 0.0)
        across = int(fw / 2.0) + 1
        for i in range(across):
            x = -fw / 2.0 + i * 2.0
            self._prop("trees" if i % 3 == 0 else "tree", x, 0.0, -fh / 2.0 - 3.5 - (i % 2), 2.8)

    def _obstacles(self):
        """A Forge arena's rocks and trees. The rules make them solid; these
        are only what a player sees of them."""
        lst = self._arena().obstacles()
        for i in range(lst.size()):
            o = lst.get(i)
            kind = "tree" if o.kind == "tree" else "rock"
            m = self._prop(kind, self._wx(o.x, o.y), 0.0, self._wz(o.x, o.y), 2.2 * o.radius / Arena.TILE)
            m.setRotation(0.0, float((o.x * 7 + o.y * 13) % 360), 0.0)

    def _arena(self):
        """The field this match is played on: the classic one, or a Forge
        arena."""
        return self._driver.match().arena()

    def _wx(self, ax, ay):
        """Rules coordinates to world: the player's own side is toward the
        camera."""
        return self._sign * (ax - self._arena().width() // 2) / Arena.TILE

    def _wz(self, ax, ay):
        return self._sign * (ay - self._arena().height() // 2) / Arena.TILE

    def update(self, dt):
        if self._effects is None or self.getWidth() <= 0 or self.getHeight() <= 0:
            return
        driver = self._driver
        self._accumulator += dt * driver.speedPercent() / 100.0
        steps = 0
        while self._accumulator >= TICK and steps < _MAX_STEPS_PER_FRAME:
            if not driver.canStep():
                # Online and waiting for the server: hold at the last tick.
                self._accumulator = min(self._accumulator, TICK)
                break
            driver.step()
            self._sync()
            self._events(driver.match().events())
            self._accumulator -= TICK
            steps += 1
        self._alpha = min(1.0, self._accumulator / TICK)
        if self._lastTick < 0:
            self._sync()
        self._frame(dt)
        self._input()
        self._notifyHud()

    def _sync(self):
        """One tick happened: every live unit gets its new position, a unit
        the match no longer has starts to die."""
        m = self._driver.match()
        self._lastTick = m.tick()
        live = m.units()
        for i in range(live.size()):
            u = live.get(i)
            card = u.card()
            if card.kind == CardDef.SPELL:
                continue
            key = u.id()
            a = self._actors.get(key)
            if a is None:
                a = self._create(u)
                self._actors[key] = a
            a.seen = self._lastTick
            a.moveTo(self._wx(u.x(), u.y()), self._wz(u.x(), u.y()))
        for a in list(self._actors.values()):
            if a.seen != self._lastTick and a.dying < 0.0:
                self._kill(a)

    def _create(self, u):
        card = u.card()
        mine = u.owner() == self._driver.me()
        look = models.of(card)
        footprint = 2.0
        if u.isKing() or Cards.KING_TOWER == card.id:
            name = "castle_blue" if mine else "castle_red"
            footprint = 3.6
        elif card.kind == CardDef.TOWER:
            name = "tower_blue" if mine else "tower_red"
            footprint = 2.5
        else:
            name = "knight" if look is None else look.model
            footprint = 2.0 if look is None else look.size
        model = AnimatedModel(self._device, models.scene(name))
        radius = max(0.35, card.radius() / Arena.TILE)
        ring = actors_mod.ringModel(self._quad, self._ringTexture, mine, radius)
        a = Actor(u, mine, model, look, ring, footprint)
        if a.structure:
            b = actors_mod.bounds(model)
            model.setPosition(0.0, -b[1] * a.scale, 0.0)
        self.addModel(ring)
        model.addTo(self)
        self.getScene().add(a.barBack)
        self.getScene().add(a.bar)
        if not a.structure and self._lastTick > 0:
            self._effects.spawn(self._wx(u.x(), u.y()), self._wz(u.x(), u.y()), mine)
        return a

    def _kill(self, a):
        a.die()
        if a.structure:
            self._effects.explosion(a.toX, 1.5, a.toZ, 3.0)
            a.model.setVisible(False)
            self._ruins.append(self._prop("ruin", a.toX, 0.0, a.toZ, 3.0))
            sfx.boom()

    def _events(self, events):
        m = self._driver.match()
        fx = self._effects
        for i in range(events.size()):
            e = events.get(i)
            x = self._wx(e.x, e.y)
            z = self._wz(e.x, e.y)
            kind = e.kind
            if kind == Event.ATTACK:
                attacker = self._actors.get(e.source)
                target = self._actors.get(e.target)
                if attacker is not None:
                    attacker.attacked(x, z)
                if target is not None:
                    target.hit()
                    fx.hit(target.toX, min(1.2, target.height * 0.6), target.toZ)
                else:
                    fx.hit(x, 0.6, z)
                sfx.hit()
            elif kind == Event.SPELL:
                spell = m.unit(e.source)
                sd = None if spell is None else spell.card()
                size = 2.5 if sd is None else sd.splash() / Arena.TILE
                if sd is not None and sd.id == "arrow-rain":
                    fx.volley(x, z, size * 0.7, 30, self._fx)
                    fx.dust(x, z)
                else:
                    fx.explosion(x, 0.4, z, size)
                orb = self._orbs.pop(e.source, None)
                if orb is not None:
                    self.removeModel(orb)
                sfx.boom()
            elif kind == Event.DEATH:
                a = self._actors.get(e.source)
                if a is not None and a.dying < 0.0:
                    self._kill(a)
            elif kind == Event.TOWER_DOWN:
                fx.explosion(x, 1.5, z, 3.5)

    def _frame(self, dt):
        """Everything that moves between ticks: actors, falling spells,
        effects."""
        m = self._driver.match()
        for key, a in list(self._actors.items()):
            u = m.unit(a.id) if a.dying < 0.0 else None
            a.frame(u, self._alpha, dt)
            if a.gone():
                a.model.removeFrom(self)
                self.removeModel(a.ring)
                self.getScene().remove(a.barBack)
                self.getScene().remove(a.bar)
                del self._actors[key]
        self._spells(m)
        if m.isOver() and not self._cheered:
            self._cheered = True
            self.previewFinale(m.result())
            winner = m.result()
            me = self._driver.me()
            for a in self._actors.values():
                if (a.mine and winner == me) or (not a.mine and winner >= 0 and winner != me):
                    a.cheer()
        if self._finale >= 0.0:
            self._finaleStep(dt)
        self._effects.update(dt, self.getCamera())

    def previewFinale(self, winner):
        """The finishing move: once the match is decided the camera leaves
        its fixed battle view, swings around the field and comes down low
        beside the fallen king tower, so the last blow is seen from the
        ground. The rules are already over, so this is purely the renderer's
        -- a replay or a spectator sees the same sweep.

        Runs the sweep toward ``winner``'s victory (or a draw) without the
        match being over: the screenshot tests use it to photograph the
        finale."""
        loser = -1 if winner < 0 else 1 - winner
        if loser < 0:
            # A draw: look at the bridge between the two sides.
            self._finaleX = 0.0
            self._finaleZ = 0.0
        else:
            king = self._arena().king(loser)
            self._finaleX = self._wx(king.x, king.y)
            self._finaleZ = self._wz(king.x, king.y)
        self._finale = 0.0

    def _finaleStep(self, dt):
        self._finale = min(_FINALE_SECONDS, self._finale + dt)
        t = self._finale / _FINALE_SECONDS
        # Ease in and out, so the sweep starts and settles without a jolt.
        e = t * t * (3.0 - 2.0 * t)
        # Orbit from straight behind the player's side to a three-quarter
        # view beside the tower, dropping from the battle height to eye
        # level.
        angle = math.radians(e * 125.0)
        radius = 42.0 - e * 22.0
        height = 33.0 - e * 24.0
        cx = self._finaleX * e
        cz = 1.6 + (self._finaleZ - 1.6) * e
        ex = cx + math.sin(angle) * radius
        ez = cz + math.cos(angle) * radius * (30.0 / 42.0 + e * (1.0 - 30.0 / 42.0)) - 1.6 * (1.0 - e)
        cam = self.getCamera()
        cam.setPosition(ex, height, ez)
        cam.setTarget(cx, 1.6 * e, cz)

    def finaleRunning(self):
        """True while the finishing sweep still has frames to show."""
        return self._finale >= 0.0 and self._finale < _FINALE_SECONDS

    def _spells(self, m):
        """A fire orb arcs from its caster's king tower to where it will
        land; arrows start falling as the volley is about to hit."""
        live = m.units()
        for i in range(live.size()):
            u = live.get(i)
            card = u.card()
            if card.kind != CardDef.SPELL or not u.isDeploying():
                continue
            tx = self._wx(u.x(), u.y())
            tz = self._wz(u.x(), u.y())
            total = max(1, card.deployTicks())
            p = 1.0 - max(0.0, u.deployTimer() - self._alpha) / total
            if card.id == "arrow-rain":
                if p > 0.5 and self._fx.nextInt(3) == 0:
                    self._effects.volley(tx, tz, card.splash() / Arena.TILE * 0.7, 2, self._fx)
                continue
            key = u.id()
            orb = self._orbs.get(key)
            if orb is None:
                orb = Model(self._sphere, Material(Material.Type.UNLIT).setColor(i32(0xffffb040)))
                self._orbs[key] = orb
                self.addModel(orb)
            mine = u.owner() == self._driver.me()
            sz = 13.0 if mine else -13.0
            x = tx * p
            z = sz + (tz - sz) * p
            y = 3.0 + (0.3 - 3.0) * p + 9.0 * p * (1.0 - p)
            orb.setPosition(x, y, z)
            self._effects.trail(x, y, z)

    def _input(self):
        driver = self._driver
        inp = self.getInput()
        card = self._selected
        holding = card is not None and driver.interactive() and not driver.match().isOver()
        px = inp.getPointerX()
        py = inp.getPointerY()
        inside = px >= 0 and py >= 0 and px < self.getWidth() and py < self.getHeight()
        ground = self.pick(px, py) if holding and inside else None
        if holding and inp.isPointerDown() and ground is not None:
            d = driver.match().cards().get(card)
            ax = self._ax(ground[0], ground[1])
            ay = self._ay(ground[0], ground[1])
            ok = driver.match().canPlay(driver.me(), card, ax, ay)
            r = max(d.radius(), d.splash()) / Arena.TILE
            self._ghost.setScale(max(1.0, r * 2.0 + 0.4))
            self._ghost.setPosition(ground[0], 0.06, ground[1])
            self._ghost.getMaterial().setColor(i32(0xe0ffffff if ok else 0xe0ff4040))
            self._ghost.setVisible(True)
            self._zone.setVisible(d.kind != CardDef.SPELL)
        else:
            self._ghost.setVisible(False)
            self._zone.setVisible(False)
        if holding and inp.wasPointerReleased() and ground is not None:
            x = self._ax(ground[0], ground[1])
            y = self._ay(ground[0], ground[1])
            if driver.match().canPlay(driver.me(), card, x, y):
                driver.play(card, x, y)
                sfx.deploy()
                self._selected = None
                CN.callSerially(lambda: self._placed(card))

    def _placed(self, card):
        if self._hud is not None:
            self._hud.placed(card)

    def _ax(self, x, z):
        return _round(x * self._sign * Arena.TILE) + self._arena().width() // 2

    def _ay(self, x, z):
        return _round(z * self._sign * Arena.TILE) + self._arena().height() // 2

    def _viewProjection(self):
        c = self.getCamera()
        aspect = self.getWidth() / max(1, self.getHeight())
        proj = Matrix4.perspective(math.radians(c.getFov()), aspect, 1.0, 200.0)
        view = Matrix4.lookAt(c.getEyeX(), c.getEyeY(), c.getEyeZ(),
                              c.getTargetX(), c.getTargetY(), c.getTargetZ(), 0.0, 1.0, 0.0)
        # A Java array: multiply writes into it.
        vp = Matrix4.identity()
        Matrix4.multiply(proj, view, vp)
        return vp

    def pick(self, px, py):
        """Where the ray from the camera through screen point ``(px, py)``
        meets the ground, as ``[x, z]``, or None when it misses."""
        vp = self._viewProjection()
        if not Matrix4.invert(vp, self._inverse):
            return None
        nx = 2.0 * (px + 0.5) / self.getWidth() - 1.0
        ny = 1.0 - 2.0 * (py + 0.5) / self.getHeight()
        near = self._unproject(nx, ny, -1.0)
        far = self._unproject(nx, ny, 1.0)
        dy = far[1] - near[1]
        if abs(dy) < 1e-6:
            return None
        t = -near[1] / dy
        if t < 0.0:
            return None
        return [near[0] + (far[0] - near[0]) * t, near[2] + (far[2] - near[2]) * t]

    def screenPoint(self, ax, ay):
        """Where arena point ``(ax, ay)`` appears on the screen, in absolute
        coordinates, or None before the first frame. The tutorial points at
        the field with it."""
        if self.getWidth() <= 0 or self.getHeight() <= 0 or self._effects is None:
            return None
        m = self._viewProjection()
        x = self._wx(ax, ay)
        z = self._wz(ax, ay)
        cx = m[0] * x + m[8] * z + m[12]
        cy = m[1] * x + m[9] * z + m[13]
        cw = m[3] * x + m[11] * z + m[15]
        if cw <= 0.0:
            return None
        px = _round((cx / cw + 1.0) * 0.5 * self.getWidth())
        py = _round((1.0 - cy / cw) * 0.5 * self.getHeight())
        return [self.getAbsoluteX() + px, self.getAbsoluteY() + py]

    def _unproject(self, x, y, z):
        m = self._inverse
        rx = m[0] * x + m[4] * y + m[8] * z + m[12]
        ry = m[1] * x + m[5] * y + m[9] * z + m[13]
        rz = m[2] * x + m[6] * y + m[10] * z + m[14]
        rw = m[3] * x + m[7] * y + m[11] * z + m[15]
        if rw == 0.0:
            rw = 1e-6
        return [rx / rw, ry / rw, rz / rw]

    def _notifyHud(self):
        m = self._driver.match()
        if self._hud is None:
            return
        if m.isOver() and not self._ended:
            if self.finaleRunning():
                # The result screen waits for the camera to land.
                return
            self._ended = True
            CN.callSerially(lambda: self._finish(m))
            return
        # The widgets are refreshed four times a second, which is all an
        # elixir bar and a clock need.
        if m.tick() // 5 != self._hudTick:
            self._hudTick = m.tick() // 5
            CN.callSerially(lambda: self._hud.ticked(m))

    def _finish(self, m):
        self._driver.finished()
        self._hud.ended(m)
