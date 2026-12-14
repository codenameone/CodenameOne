"""The track in 3D. The simulation steps at a fixed rate through the driver;
this view interpolates between the last two steps to draw each frame, lays
out the city around the runner, builds the models of the obstacles and
pickups coming up, and moves the camera between the run's views: behind
the runner, from the side and from above."""
import math
import random

from java.com.codename1.gaming import GameView, Model, ParticleEmitter, TouchControls
from java.com.codename1.gpu import Material, Primitives, Texture
from java.com.codename1.io import Preferences
from java.com.codename1.ui import CN, Display
from java.com.codenameone.examples.dash.rules import Clearance, Input, PickupKind, Run, Track, ViewMode

from dash.run import glow, levels, meshes, sfx, theme as themes
from dash.run.outfit import mix, of as outfitOf
from dash.run.rig import Kit, Rig
from dash.run.signage import Signage
from dash.util import i32

TICK = 1.0 / Run.TICKS_PER_SECOND
BUTTONS_KEY = "dash.touchButtons"
_MAX_STEPS_PER_FRAME = 8
_LANE_W = 1.5
_SEGMENT = 10.0
_SEGMENTS = 16
_AHEAD = 90.0
_BEHIND = 12.0
_SIDE_BEHIND = 75.0
_SWIPE = 24
_TOWERS = 2
_DROP = 9.0
_GANTRY_PARTS = 6
_WHITE = i32(0xffffffff)


def _alpha(rgb, a):
    """``rgb`` with its alpha replaced by the top byte of ``a``."""
    return i32((rgb & 0x00ffffff) | a)


def _box(mesh, mat, x, y, z, sx, sy, sz):
    m = Model(mesh, mat)
    m.setScale(sx, sy, sz)
    m.setPosition(x, y, z)
    return m


_PICKUP_COLORS = {PickupKind.COIN: 0xffffcc33, PickupKind.GEM: 0xff3ce0ff, PickupKind.MAGNET: 0xffff3d9a,
                  PickupKind.SHIELD: 0xff8a7bff}


def _pickupColor(k):
    return i32(_PICKUP_COLORS.get(k, 0xffc8ff3d))


def _framing(mode, x, y, z):
    """Eye, target, field of view and up tilt for a view of the runner."""
    if mode == ViewMode.SIDE_2D:
        return [24.0, 0.9 + y * 0.3, -z - 1.3, 0.0, 4.6 + y * 0.3, -z - 1.3, 42.0, 0.0]
    if mode == ViewMode.TOP_DOWN:
        return [x * 0.4, 26.0, -z + 2.0, x * 0.4, 0.0, -z - 6.0, 40.0, -1.0]
    return [x * 0.6, 3.4 + y * 0.5, -z + 6.5, x * 0.6, 1.0 + y * 0.3, -z - 9.0, 62.0, 0.0]


def _jitter(seg, salt):
    """A stable pseudo random 0..1 for a segment of the city, the same
    32-bit hash the Java edition uses so both build the same skyline."""
    h = i32(i32(seg * 73856093) ^ i32(salt * 19349663))
    h ^= (h & 0xffffffff) >> 13
    h = i32(h * 0x5bd1e995)
    h ^= (h & 0xffffffff) >> 15
    return (h & 0xffff) / 65535.0


class RunView(GameView):
    def __init__(self, driver):
        super().__init__()
        self._driver = driver
        self._beforeTick = None
        self._hud = None
        self._device = None
        self._runnerIds = []
        self._shapes = {}
        self._entries = {}
        self._gemMaterials = {}
        self._firstEntry = 0
        self._accumulator = 0.0
        self._alpha = 0.0
        self._prevX = []
        self._prevY = []
        self._prevZ = []
        self._lastCoins = 0
        self._lastStumbles = 0
        self._lastAirborne = False
        self._endedSent = False
        self._time = 0.0
        self._pressX = -1
        self._pressY = -1
        self._keyWas = [False] * 4
        self._signage = None
        self._behind = _BEHIND
        self._buttons = []
        self._hudTick = -1
        self._runners = []
        self._ghostModels = []

    def setHud(self, hud):
        """``hud`` has ticked(run) and ended(run), called on the EDT."""
        self._hud = hud

    def setRunnerIds(self, ids):
        self._runnerIds = [] if ids is None else list(ids)

    def driver(self):
        return self._driver

    def setBeforeTick(self, hook):
        self._beforeTick = hook

    def onSetup(self, d):
        driver = self._driver
        self._device = d
        level = driver.run.level()
        t = themes.of(level.theme)
        self._theme = t
        self.setClearColor(t.skyHorizon)
        self.getLight().setDirection(-0.5, -1.0, -0.35).setColor(t.light).setAmbientColor(t.ambient)
        self.getCamera().setPerspective(60.0, 0.5, 400.0)
        self._touchButtons()
        cube = Primitives.cube(d, 1.0)
        quad = Primitives.quad(d, 1.0)
        sphere = Primitives.sphere(d, 0.5, 12, 18, False)
        self._cube = cube
        self._quad = quad
        self._gemMesh = meshes.gem(0.5, 1.0)
        self._coinMesh = meshes.coin(0.34, 0.1, 24)
        g = glow.Glow(d)
        self._glow = g
        self._kit = Kit(quad, g)

        skyTex = d.createTexture(4, 128, themes.skyTexture(t, 128))
        skyTex.setFilter(Texture.Filter.LINEAR)
        self._sky = Model(Primitives.sphere(d, 0.5, 16, 16, True), Material(Material.Type.UNLIT).setTexture(skyTex))
        self._sky.setScale(700.0)
        self.addModel(self._sky)
        hazeTex = d.createTexture(4, 64, themes.hazeTexture(t))
        hazeTex.setFilter(Texture.Filter.LINEAR)
        hazeMaterial = glow.blended(hazeTex, _WHITE)
        self._haze = []
        for i in range(3):
            h = glow.sprite(quad, hazeMaterial, 0.0, 28.0, 0.0, 900.0, 66.0)
            h.setRotation(0.0, 0.0 if i == 0 else 90.0 if i == 1 else -90.0, 0.0)
            self._haze.append(h)
            self.addModel(h)
        self._sun = Model(sphere, Material(Material.Type.UNLIT).setColor(t.sun))
        self._sun.setScale(46.0, 46.0, 1.0)
        self.addModel(self._sun)
        self._sunCorona = glow.sprite(quad, glow.additive(g.soft, _alpha(t.sun, 0xc0000000)), 0.0, 0.0, 0.0,
                                      120.0, 120.0)
        self._sunHalo = glow.sprite(quad, glow.additive(g.soft, _alpha(t.sun, 0x60000000)), 0.0, 0.0, 0.0,
                                    320.0, 220.0)
        self.addModel(self._sunHalo)
        self.addModel(self._sunCorona)

        lanes = max(1, level.lanes)
        half = lanes * _LANE_W / 2.0 + 0.3
        lane = d.createTexture(128, 128, themes.laneTexture(t, lanes))
        lane.setFilter(Texture.Filter.LINEAR)
        floorMaterial = Material(Material.Type.PHONG).setTexture(lane).setShininess(70.0)
        curb = meshes.roundedBox(0.38, 0.26, _SEGMENT - 0.25, 0.1, 3)
        curbMaterial = Material(Material.Type.PHONG).setColor(themes.shade(t.tower, 0.55)).setShininess(90.0)
        self._floor = []
        self._curbs = []
        for i in range(_SEGMENTS):
            m = Model(quad, floorMaterial)
            m.setRotation(-90.0, 0.0, 0.0)
            m.setScale(lanes * _LANE_W + 0.6, _SEGMENT, 1.0)
            self._floor.append(m)
            self.addModel(m)
            for s in range(2):
                r = Model(curb, curbMaterial)
                self._curbs.append(r)
                self.addModel(r)
        tube = Material(Material.Type.UNLIT).setColor(mix(t.rail, _WHITE, 0.3))
        tubeHalo = glow.additive(g.streak, _alpha(t.rail, 0x90000000))
        tubeShine = glow.additive(g.streak, _alpha(t.rail, 0x58000000))
        self._neon = [None] * 6
        for s in range(2):
            self._neon[s] = _box(cube, tube, 0.0, 0.0, 0.0, 0.07, 0.07, _AHEAD + _SIDE_BEHIND)
            self._neon[2 + s] = glow.sprite(quad, tubeHalo, 0.0, 0.0, 0.0, _AHEAD + _SIDE_BEHIND, 0.7)
            self._neon[2 + s].setRotation(0.0, 90.0, 0.0)
            self._neon[4 + s] = glow.sprite(quad, tubeShine, 0.0, 0.0, 0.0, _AHEAD + _SIDE_BEHIND, 1.5)
            self._neon[4 + s].setRotation(-90.0, 90.0, 0.0)
        for n in self._neon:
            self.addModel(n)
        deckTex = d.createTexture(64, 64, themes.deckTexture(t))
        deckTex.setFilter(Texture.Filter.LINEAR)
        deckMaterial = Material(Material.Type.LAMBERT).setTexture(deckTex)
        self._decks = []
        for i in range(_SEGMENTS):
            m = Model(cube, deckMaterial)
            m.setVisible(False)
            self._decks.append(m)
            self.addModel(m)
        self._ground = Model(quad, Material(Material.Type.LAMBERT).setColor(t.ground))
        self._ground.setRotation(-90.0, 0.0, 0.0)
        self._ground.setScale(800.0, 800.0, 1.0)
        self._ground.setPosition(0.0, -0.05, 0.0)
        self._ground.setUserData("ground")
        self.addModel(self._ground)
        nearTower = self._towerMaterial(d, 0.08)
        midTower = self._towerMaterial(d, 0.42)
        farTower = self._towerMaterial(d, 0.7)
        beacon = glow.additive(g.soft, _alpha(t.rail, 0xe0000000))
        self._towers = []
        self._crowns = []
        self._beacons = []
        for i in range(_SEGMENTS * _TOWERS):
            self._towers.append(Model(cube, nearTower))
            self._crowns.append(Model(cube, nearTower))
            self._beacons.append(glow.sprite(quad, beacon, 0.0, 0.0, 0.0, 1.6, 1.6))
            self.addModel(self._towers[i])
            self.addModel(self._crowns[i])
            self.addModel(self._beacons[i])
        self._midTowers = []
        for i in range(_SEGMENTS):
            self._midTowers.append(Model(cube, midTower))
            self.addModel(self._midTowers[i])
        self._farTowers = []
        for i in range(_SEGMENTS * 2):
            self._farTowers.append(Model(cube, farTower))
            self.addModel(self._farTowers[i])
        span = half * 2.0 + 0.8
        legMesh = meshes.roundedBox(0.3, 4.6, 0.3, 0.1, 3)
        beamMesh = meshes.capsule(0.14, span, 4, 12)
        leg = Material(Material.Type.PHONG).setColor(themes.shade(t.tower, 0.6)).setShininess(80.0)
        beamLight = Material(Material.Type.UNLIT).setColor(mix(t.line, _WHITE, 0.3))
        beamHalo = glow.additive(g.streak, _alpha(t.line, 0xa0000000))
        pool = glow.additive(g.soft, _alpha(t.line, 0x48000000))
        self._gantries = []
        for gi in range(_SEGMENTS // 2):
            parts = [Model(legMesh, leg), Model(legMesh, leg), Model(beamMesh, leg),
                     _box(cube, beamLight, 0.0, 0.0, 0.0, span - 0.4, 0.06, 0.08),
                     glow.sprite(quad, beamHalo, 0.0, 0.0, 0.0, span + 2.5, 1.8),
                     glow.sprite(quad, pool, 0.0, 0.0, 0.0, span, 4.0)]
            parts[2].setRotation(0.0, 0.0, 90.0)
            parts[5].setRotation(-90.0, 0.0, 0.0)
            for p in parts:
                self._gantries.append(p)
                self.addModel(p)

        self._hurdleFrame = Material(Material.Type.PHONG).setColor(i32(0xff2a2f3d)).setShininess(80.0)
        self._hurdleBar = Material(Material.Type.UNLIT).setColor(i32(0xffff6d88))
        self._hurdleHalo = glow.additive(g.streak, 0xc0ff3d6d)
        holoTex = d.createTexture(64, 64, themes.holoTexture(0xe0ffd23a, 0x5014141c))
        holoTex.setFilter(Texture.Filter.LINEAR)
        self._holo = glow.blended(holoTex, _WHITE)
        self._warning = Material(Material.Type.UNLIT).setColor(i32(0xffff5a5a))
        self._warningHalo = glow.additive(g.streak, 0xc0ff3b3b)
        podTex = d.createTexture(64, 64, themes.podTexture(0xff9aa3c0, 0xff35e8ff))
        podTex.setFilter(Texture.Filter.LINEAR)
        self._pod = Material(Material.Type.PHONG).setTexture(podTex).setShininess(110.0)
        self._podGlow = Material(Material.Type.UNLIT).setColor(i32(0xff5af0ff))
        self._podHalo = glow.additive(g.soft, 0x9035e8ff)
        self._pit = Material(Material.Type.UNLIT).setColor(i32(0xff05050a))
        self._pitRim = Material(Material.Type.UNLIT).setColor(i32(0xffffb44a))
        self._pitHalo = glow.additive(g.streak, 0xd0ff8a2a)
        self._pitDepth = glow.additive(g.soft, 0x70ff5a1a)
        self._coinMaterial = Material(Material.Type.PHONG).setColor(i32(0xffffc93a)).setShininess(128.0)
        self._coinGlint = glow.additive(g.glint, 0xd0fff0b0)
        city = levels.cityRoute(level.id)
        if city is not None:
            self._signage = Signage(d, city, cube, quad, legMesh, half)
            for m in self._signage.models():
                self.addModel(m)

        run = driver.run
        self._runners = []
        for i in range(run.runnerCount()):
            id = self._runnerIds[i] if i < len(self._runnerIds) else None
            self._runners.append(self._rig(outfitOf(id, 0 if i == driver.me else i + 1)))
        self._ghostModels = [self._rig(outfitOf(None, i + 2).ghost()) for i in range(len(driver.ghosts()))]
        count = len(self._runners) + len(self._ghostModels)
        self._prevX = [0.0] * count
        self._prevY = [0.0] * count
        self._prevZ = [0.0] * count
        self._remember()

        self._sparks = (ParticleEmitter(d, 160).setColor(i32(0xffffd65a)).setAdditive(True)
                        .setSpeed(1.5, 4.0).setLifetime(0.15, 0.4).setSize(0.25, 0.05)
                        .setGravity(-6.0).setDrag(1.0))
        self._dust = (ParticleEmitter(d, 120).setColor(_alpha(mix(t.ground, _WHITE, 0.6), 0x80000000))
                      .setAdditive(False).setSpeed(0.6, 1.8).setLifetime(0.3, 0.7).setSize(0.3, 0.8)
                      .setGravity(0.4).setDrag(3.0).setDirection(0.0, 0.3, 0.0, 85.0))
        self._streaks = (ParticleEmitter(d, 200).setColor(_alpha(mix(t.line, _WHITE, 0.5), 0x70000000))
                         .setAdditive(True).setSpeed(26.0, 40.0).setLifetime(0.18, 0.32).setSize(0.07, 0.02)
                         .setGravity(0.0).setDrag(0.0).setDirection(0.0, 0.0, 1.0, 4.0))
        self._trail = (ParticleEmitter(d, 160).setColor(self._runnerTrim()).setAdditive(True)
                       .setSpeed(0.4, 1.2).setLifetime(0.2, 0.45).setSize(0.14, 0.02)
                       .setGravity(0.5).setDrag(2.0).setDirection(0.0, 0.2, 1.0, 50.0))
        self._dust.addTo(self)
        self._sparks.addTo(self)
        self._streaks.addTo(self)
        self._trail.addTo(self)
        sfx.load()

    def _rig(self, o):
        r = Rig(self._kit, o)
        r.addTo(self)
        return r

    def _towerMaterial(self, d, hazeK):
        tex = d.createTexture(themes.TOWER_TEX_W, themes.TOWER_TEX_H, themes.towerTexture(self._theme, hazeK))
        tex.setFilter(Texture.Filter.LINEAR)
        return Material(Material.Type.UNLIT if hazeK > 0.5 else Material.Type.LAMBERT).setTexture(tex)

    def _rounded(self, w, h, d, r):
        key = "b" + str(int(w * 100)) + "," + str(int(h * 100)) + "," + str(int(d * 100)) + "," + str(int(r * 100))
        m = self._shapes.get(key)
        if m is None:
            m = meshes.roundedBox(w, h, d, r, 3)
            self._shapes[key] = m
        return m

    def _capsule(self, r, length):
        key = "c" + str(int(r * 100)) + "," + str(int(length * 100))
        m = self._shapes.get(key)
        if m is None:
            m = meshes.capsule(r, max(0.01, length), 4, 12)
            self._shapes[key] = m
        return m

    def _runnerTrim(self):
        me = self._driver.me
        id = self._runnerIds[me] if me < len(self._runnerIds) else None
        return _alpha(outfitOf(id, 0).trim, 0xb0000000)

    def update(self, dt):
        if self._device is None or self.getWidth() <= 0 or self.getHeight() <= 0:
            return
        driver = self._driver
        self._time += dt
        self._input()
        if driver.countdownTicks() > 0:
            self._accumulator = 0.0
        else:
            self._accumulator += dt * driver.speedPercent() / 100.0
        steps = 0
        while self._accumulator >= TICK and steps < _MAX_STEPS_PER_FRAME:
            if not driver.canStep():
                self._accumulator = min(self._accumulator, TICK)
                break
            self._remember()
            if self._beforeTick is not None:
                self._beforeTick()
            driver.step()
            self._events()
            self._accumulator -= TICK
            steps += 1
        self._alpha = min(1.0, self._accumulator / TICK)
        self._draw(dt)
        self._notifyHud(steps > 0)

    def _remember(self):
        run = self._driver.run
        for i in range(len(self._runners)):
            self._keep(i, run.runner(i))
        ghosts = self._driver.ghosts()
        for i in range(min(len(self._ghostModels), len(ghosts))):
            self._keep(len(self._runners) + i, ghosts[i].runner(0))

    def _keep(self, k, r):
        self._prevX[k] = self._laneX(r)
        self._prevY[k] = r.y / Track.UNIT
        self._prevZ[k] = r.z / Track.UNIT

    def _laneX(self, r):
        lanes = max(1, self._driver.run.level().lanes)
        return (r.laneX - (lanes - 1) * 500) / Track.UNIT * _LANE_W

    def _events(self):
        me = self._driver.run.runner(self._driver.me)
        x = self._laneX(me)
        z = -me.z / Track.UNIT
        if me.coins != self._lastCoins:
            self._sparks.burst(x, 1.2 + me.y / Track.UNIT, z, 10)
            sfx.coin()
        if me.stumbles != self._lastStumbles:
            self._dust.burst(x, 0.2, z, 18)
            if me.alive:
                sfx.stumble()
            else:
                sfx.crash()
        air = me.airborne()
        if air and not self._lastAirborne:
            sfx.jump()
        elif not air and self._lastAirborne:
            self._dust.burst(x, 0.1, z, 8)
        self._lastAirborne = air
        self._lastCoins = me.coins
        self._lastStumbles = me.stumbles

    def _lerp(self, a, b):
        return a + (b - a) * self._alpha

    def _draw(self, dt):
        driver = self._driver
        run = driver.run
        meI = driver.me
        me = run.runner(meI)
        meZ = self._lerp(self._prevZ[meI], me.z / Track.UNIT)
        meX = self._lerp(self._prevX[meI], self._laneX(me))
        meY = self._lerp(self._prevY[meI], me.y / Track.UNIT)
        for i, rig in enumerate(self._runners):
            self._pose(rig, run.runner(i), i, dt)
        ghosts = driver.ghosts()
        for i in range(min(len(self._ghostModels), len(ghosts))):
            self._pose(self._ghostModels[i], ghosts[i].runner(0), len(self._runners) + i, dt)
        self._scenery(run, meX, meZ)
        self._entries_(run, me, meZ)
        self._camera(run, me, meX, meY, meZ)
        cam = self.getCamera()
        self._sparks.update(dt, cam)
        self._streaks.update(dt, cam)
        self._trail.update(dt, cam)
        self._dust.update(dt, cam)

    def _pose(self, rig, r, k, dt):
        x = self._lerp(self._prevX[k], self._laneX(r))
        y = self._lerp(self._prevY[k], r.y / Track.UNIT)
        z = self._lerp(self._prevZ[k], r.z / Track.UNIT)
        rig.pose(x, y, -z, r.alive, r.finished, r.airborne(), r.sliding(), r.speed / 12000.0, dt)

    def _scenery(self, run, meX, meZ):
        if self._signage is not None:
            self._signage.update(meZ)
        lanes = max(1, run.level().lanes)
        half = lanes * _LANE_W / 2.0 + 0.3
        mz = run.runner(self._driver.me).z
        side = run.track().viewAt(mz) == ViewMode.SIDE_2D and run.track().blendAt(mz) > 500
        cam = self.getCamera()
        sink = max(0.0, min(1.0, (cam.getEyeX() - 6.0) / 12.0))
        drop = _DROP * sink
        self._behind = _BEHIND + (_SIDE_BEHIND - _BEHIND) * sink
        first = int(math.floor((meZ - self._behind) / _SEGMENT))
        self._ground.setPosition(0.0, -0.05 - drop, 0.0)
        for i in range(_SEGMENTS):
            seg = first + i
            cz = -(seg * _SEGMENT + _SEGMENT / 2.0)
            deck = self._decks[i]
            deck.setVisible(sink > 0.02)
            deck.setScale(0.4, drop + 0.1, _SEGMENT)
            deck.setPosition(half + 0.5, (0.1 - drop) / 2.0, cz)
            self._floor[i].setPosition(0.0, 0.0, cz)
            self._curbs[i * 2].setPosition(-half - 0.12, 0.12, cz)
            self._curbs[i * 2 + 1].setPosition(half + 0.12, 0.12, cz)
            for t in range(_TOWERS):
                k = i * _TOWERS + t
                h = (6.0 + _jitter(seg, 31 + t) * 22.0) * (1.0 - 0.5 * sink)
                w = 3.5 + _jitter(seg, 41 + t) * 4.0
                tx = -half - 7.0 - t * 9.0 - _jitter(seg, 3 + t) * 5.0
                tz = -(seg * _SEGMENT + _jitter(seg, 5 + t) * _SEGMENT)
                self._towers[k].setScale(w, h, w)
                self._towers[k].setPosition(tx, h / 2.0 - drop, tz)
                ch = h * (0.2 + _jitter(seg, 51 + t) * 0.3)
                cw = w * (0.45 + _jitter(seg, 61 + t) * 0.25)
                crowned = _jitter(seg, 71 + t) > 0.25
                crown = self._crowns[k]
                crown.setVisible(crowned)
                crown.setScale(cw, ch, cw)
                crown.setPosition(tx + (w - cw) * 0.25, h + ch / 2.0 - drop, tz)
                top = h + ch if crowned else h
                beacon = self._beacons[k]
                beacon.setVisible(_jitter(seg, 81 + t) > 0.35)
                beacon.setPosition(tx + ((w - cw) * 0.25 if crowned else 0.0), top + 0.5 - drop, tz)
                glow.face(beacon, cam)
            mh = (14.0 + _jitter(seg, 91) * 32.0) * (1.0 - 0.4 * sink)
            mw = 6.0 + _jitter(seg, 92) * 8.0
            self._midTowers[i].setScale(mw, mh, mw)
            self._midTowers[i].setPosition(-half - 32.0 - _jitter(seg, 93) * 12.0, mh / 2.0 - drop,
                                           -(seg * _SEGMENT + _jitter(seg, 94) * _SEGMENT))
            for f in range(2):
                fh = 24.0 + _jitter(seg, 101 + f) * 50.0
                fw = 9.0 + _jitter(seg, 103 + f) * 12.0
                fx = -half - 62.0 - _jitter(seg, 105) * 25.0 if f == 0 else 88.0 + _jitter(seg, 106) * 25.0
                far = self._farTowers[i * 2 + f]
                far.setScale(fw, fh, fw)
                far.setPosition(fx, fh / 2.0 - drop, -(seg * _SEGMENT + _jitter(seg, 107 + f) * _SEGMENT))
        mid = -meZ - (_AHEAD - _SIDE_BEHIND) / 2.0
        for s in range(2):
            sx = -1.0 if s == 0 else 1.0
            self._neon[s].setPosition(sx * (half + 0.12), 0.27, mid)
            self._neon[2 + s].setPosition(sx * (half + 0.12), 0.3, mid)
            self._neon[4 + s].setPosition(sx * (half - 0.45), 0.012, mid)
        for gi in range(_SEGMENTS // 2):
            seg = first + gi * 2 + (first & 1)
            gz = -(seg * _SEGMENT)
            o = gi * _GANTRY_PARTS
            gs = self._gantries
            gs[o].setPosition(-half - 0.45, 2.3, gz)
            gs[o + 1].setPosition(half + 0.45, 2.3, gz)
            gs[o + 2].setPosition(0.0, 4.6, gz)
            gs[o + 3].setPosition(0.0, 4.43, gz)
            gs[o + 4].setPosition(0.0, 4.45, gz + 0.1)
            gs[o + 5].setPosition(0.0, 0.015, gz)
            for p in range(_GANTRY_PARTS):
                gs[o + p].setVisible(not side)
        self._sky.setPosition(cam.getEyeX(), 0.0, cam.getEyeZ())
        sunZ = -meZ - 300.0
        self._sun.setPosition(0.0, 22.0, sunZ)
        self._sunCorona.setPosition(0.0, 22.0, sunZ + 2.0)
        self._sunHalo.setPosition(0.0, 20.0, sunZ + 4.0)
        self._haze[0].setPosition(0.0, 26.0, -meZ - 250.0)
        self._haze[1].setPosition(-150.0, 26.0, -meZ - 60.0)
        self._haze[2].setPosition(150.0, 26.0, -meZ - 60.0)
        me = run.runner(self._driver.me)
        if me.alive and not me.finished and me.speed > 0:
            fast = min(1.0, me.speed / 16000.0)
            n = int(fast * 3.0 + (1 if random.random() < fast else 0))
            for i in range(n):
                a = random.random() * math.pi * 2
                rr = 2.0 + random.random() * 3.0
                self._streaks.burst(meX + math.cos(a) * rr, 1.6 + math.sin(a) * rr * 0.6,
                                    -meZ - 14.0 - random.random() * 10.0, 1)
            y = me.y / Track.UNIT
            self._trail.burst(meX, 0.15 + y, -meZ + 0.25, 1 if me.airborne() else 2)

    def _entries_(self, run, me, meZ):
        track = run.track()
        entries = self._entries
        while self._firstEntry < track.size():
            e = track.get(self._firstEntry)
            if (e.z + e.depth) / Track.UNIT < meZ - self._behind:
                gone = entries.pop(self._firstEntry, None)
                if gone is not None:
                    self._remove(gone)
                self._firstEntry += 1
            else:
                break
        cam = self.getCamera()
        for i in range(self._firstEntry, track.size()):
            e = track.get(i)
            if e.z / Track.UNIT > meZ + _AHEAD:
                break
            m = entries.get(i)
            if m is None:
                m = self._model(run, e)
                entries[i] = m
                for p in m:
                    self.addModel(p)
            if e.pickup is not None:
                taken = me.took(e.index)
                for p in m:
                    p.setVisible(not taken)
                if not taken:
                    bob = math.sin(self._time * 3.0 + i) * 0.12
                    for p in m:
                        p.setPosition(p.getX(), 1.0 + bob, p.getZ())
                    coin = e.pickup.kind == PickupKind.COIN
                    m[0].setRotation(90.0 if coin else 0.0, self._time * 140.0 + i * 20.0, 0.0)
                    glow.face(m[1], cam)
                    pulse = 0.75 + 0.35 * math.sin(self._time * 9.0 + i * 1.7) if coin else 1.0
                    m[1].setScale(pulse if coin else 1.7, pulse if coin else 1.7, 1.0)
        for k in [k for k in entries if k < self._firstEntry]:
            self._remove(entries.pop(k))

    def _remove(self, parts):
        for p in parts:
            self.removeModel(p)

    def _model(self, run, e):
        lanes = max(1, run.level().lanes)
        quad = self._quad
        width = lanes * _LANE_W if e.spansAllLanes() else _LANE_W * 0.85
        x = 0.0 if e.spansAllLanes() else (e.lane * 1000 - (lanes - 1) * 500) / Track.UNIT * _LANE_W
        depth = max(0.2, e.depth / Track.UNIT)
        z = -(e.z / Track.UNIT + depth / 2.0)
        if e.pickup is not None:
            pz = -(e.z / Track.UNIT)
            if e.pickup.kind == PickupKind.COIN:
                m = Model(self._coinMesh, self._coinMaterial)
                m.setPosition(x, 1.0, pz)
                return [m, glow.sprite(quad, self._coinGlint, x, 1.0, pz + 0.05, 1.0, 1.0)]
            mats = self._gemMaterials.get(e.pickup.kind)
            if mats is None:
                c = _pickupColor(e.pickup.kind)
                mats = [Material(Material.Type.PHONG).setColor(mix(c, _WHITE, 0.15)).setShininess(110.0),
                        glow.additive(self._glow.soft, _alpha(c, 0xa0000000))]
                self._gemMaterials[e.pickup.kind] = mats
            m = Model(self._gemMesh, mats[0])
            m.setScale(0.55, 0.8, 0.55)
            m.setPosition(x, 1.0, pz)
            return [m, glow.sprite(quad, mats[1], x, 1.0, pz, 1.0, 1.0)]
        c = e.obstacle.clearance
        frame = self._hurdleFrame
        if c == Clearance.JUMP and e.obstacle.height == 0:
            w = width + 0.1
            hole = _box(quad, self._pit, x, 0.02, z, w, depth, 1.0)
            heat = _box(quad, self._pitDepth, x, 0.03, z, w * 0.9, depth * 0.8, 1.0)
            near = _box(self._capsule(0.06, w - 0.12), self._pitRim, x, 0.06, z + depth / 2.0, 1.0, 1.0, 1.0)
            far = _box(self._capsule(0.06, w - 0.12), self._pitRim, x, 0.06, z - depth / 2.0, 1.0, 1.0, 1.0)
            nearHalo = _box(quad, self._pitHalo, x, 0.04, z + depth / 2.0, w + 0.8, 0.9, 1.0)
            farHalo = _box(quad, self._pitHalo, x, 0.04, z - depth / 2.0, w + 0.8, 0.9, 1.0)
            for flat in (hole, heat, nearHalo, farHalo):
                flat.setRotation(-90.0, 0.0, 0.0)
            near.setRotation(0.0, 0.0, 90.0)
            far.setRotation(0.0, 0.0, 90.0)
            return [hole, heat, near, far, nearHalo, farHalo]
        if c == Clearance.JUMP:
            h = e.obstacle.height / Track.UNIT
            post = 0.12
            postMesh = self._rounded(post, h, post, 0.05)
            bar = _box(self._capsule(0.075, width - 0.15), self._hurdleBar, x, h - 0.075, z, 1.0, 1.0, 1.0)
            bar.setRotation(0.0, 0.0, 90.0)
            return [_box(postMesh, frame, x - width / 2.0 + post, h / 2.0, z, 1.0, 1.0, 1.0),
                    _box(postMesh, frame, x + width / 2.0 - post, h / 2.0, z, 1.0, 1.0, 1.0),
                    _box(self._rounded(width - post * 2.0, h * 0.45, 0.06, 0.03), frame, x, h * 0.42, z,
                         1.0, 1.0, 1.0),
                    bar,
                    glow.sprite(quad, self._hurdleHalo, x, h - 0.075, z + 0.1, width + 1.0, 0.9)]
        if c == Clearance.SLIDE:
            d = min(depth, 0.3)
            edge = _box(self._capsule(0.05, width - 0.1), self._warning, x, 1.25, z, 1.0, 1.0, 1.0)
            edge.setRotation(0.0, 0.0, 90.0)
            top = _box(self._capsule(0.07, width), frame, x, 2.0, z, 1.0, 1.0, 1.0)
            top.setRotation(0.0, 0.0, 90.0)
            postMesh = self._rounded(0.12, 2.2, 0.12, 0.05)
            return [_box(self._rounded(width, 0.7, d, 0.06), self._holo, x, 1.63, z, 1.0, 1.0, 1.0),
                    edge,
                    top,
                    _box(postMesh, frame, x - width / 2.0, 1.1, z, 1.0, 1.0, 1.0),
                    _box(postMesh, frame, x + width / 2.0, 1.1, z, 1.0, 1.0, 1.0),
                    glow.sprite(quad, self._warningHalo, x, 1.25, z + d / 2.0 + 0.05, width + 1.0, 0.8)]
        pw = width * 0.92
        under = _box(quad, self._podHalo, x, 0.02, z, pw * 1.5, depth * 1.3, 1.0)
        under.setRotation(-90.0, 0.0, 0.0)
        return [_box(self._rounded(pw, 2.1, depth, 0.36), self._pod, x, 1.4, z, 1.0, 1.0, 1.0),
                _box(self._rounded(width * 0.8, 0.32, depth * 0.9, 0.1), frame, x, 0.2, z, 1.0, 1.0, 1.0),
                _box(self._rounded(pw + 0.04, 0.08, depth + 0.04, 0.04), self._podGlow, x, 0.62, z,
                     1.0, 1.0, 1.0),
                under,
                glow.sprite(quad, self._podHalo, x, 1.9, z + depth / 2.0 + 0.08, pw * 1.1, 0.9)]

    def _camera(self, run, me, x, y, z):
        t = run.track()
        mz = me.z
        k = t.blendAt(mz) / 1000.0
        k = k * k * (3.0 - 2.0 * k)
        a = _framing(t.previousViewAt(mz), x, y, z)
        b = _framing(t.viewAt(mz), x, y, z)
        v = [a[i] + (b[i] - a[i]) * k for i in range(8)]
        cam = self.getCamera()
        cam.setPerspective(v[6], 0.5, 400.0)
        cam.setPosition(v[0], v[1], v[2])
        cam.setTarget(v[3], v[4], v[5])
        cam.setUp(0.0, 1.0 + v[7], v[7])

    def _input(self):
        driver = self._driver
        if not driver.interactive():
            return
        inp = self.getInput()
        bits = 0
        if inp.wasPointerPressed():
            button = self._onButton(inp.getPointerX(), inp.getPointerY())
            self._pressX = -1 if button else inp.getPointerX()
            self._pressY = inp.getPointerY()
        if inp.wasPointerReleased() and self._pressX >= 0:
            dx = inp.getPointerX() - self._pressX
            dy = inp.getPointerY() - self._pressY
            least = CN.convertToPixels(_SWIPE / 8.0)
            if abs(dx) < least and abs(dy) < least:
                bits |= Input.JUMP
            elif abs(dx) > abs(dy):
                bits |= Input.LEFT if dx < 0 else Input.RIGHT
            else:
                bits |= Input.JUMP if dy < 0 else Input.SLIDE
            self._pressX = -1
        bits |= self._edge(0, inp.isGameKeyDown(Display.GAME_LEFT) or self._key(inp, "aA"), Input.LEFT)
        bits |= self._edge(1, inp.isGameKeyDown(Display.GAME_RIGHT) or self._key(inp, "dD"), Input.RIGHT)
        bits |= self._edge(2, inp.isGameKeyDown(Display.GAME_UP) or self._key(inp, "wW "), Input.JUMP)
        bits |= self._edge(3, inp.isGameKeyDown(Display.GAME_DOWN) or self._key(inp, "sS"), Input.SLIDE)
        if bits != 0:
            driver.input(bits)

    @staticmethod
    def _key(inp, chars):
        for ch in chars:
            if inp.isKeyDown(ord(ch)):
                return True
        return False

    def _touchButtons(self):
        if (not self._driver.interactive() or not Display.getInstance().isTouchScreenDevice() or CN.isDesktop()
                or not Preferences.get(BUTTONS_KEY, True)):
            return
        c = self.getControls()
        r = float(CN.convertToPixels(6.5))
        gap = float(CN.convertToPixels(3))
        inner = gap + r * 1.6
        self._buttons = [_button(c, Display.GAME_LEFT, "<", r, TouchControls.LEFT, gap),
                         _button(c, Display.GAME_DOWN, "v", r, TouchControls.LEFT, inner),
                         _button(c, Display.GAME_RIGHT, ">", r, TouchControls.RIGHT, gap),
                         _button(c, Display.GAME_UP, "^", r, TouchControls.RIGHT, inner)]

    def _onButton(self, x, y):
        for b in self._buttons:
            dx = x - b.getCenterX()
            dy = y - b.getCenterY()
            r = b.getRadius() * 1.15
            if dx * dx + dy * dy <= r * r:
                return True
        return False

    def _edge(self, key, down, bit):
        was = self._keyWas[key]
        self._keyWas[key] = down
        return bit if down and not was else 0

    def _notifyHud(self, stepped):
        run = self._driver.run
        if self._hud is None:
            return
        if stepped and run.tick() // 6 != self._hudTick:
            self._hudTick = run.tick() // 6
            CN.callSerially(lambda: self._hud is not None and self._hud.ticked(run))
        if run.over() and not self._endedSent:
            self._endedSent = True
            CN.callSerially(lambda: self._hud is not None and self._hud.ended(run))


def _button(c, action, label, r, h, margin):
    b = c.addButton(Display.getInstance().getKeyCode(action), r, h, TouchControls.BOTTOM, margin)
    b.setLabel(label)
    b.setColor(0x662ee6ff)
    return b
