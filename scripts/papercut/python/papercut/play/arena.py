"""The whole game, as state and one ``step``.

The arena knows nothing of the screen: positions are in sheet units on a
``WIDTH`` by ``HEIGHT`` page, and the controller sets ``moveX``, ``moveY``,
``aimX``, ``aimY``, ``firing`` and ``bombPressed`` before each step. What the
player should see or hear happen -- a burst, a pick-up, a lost life -- goes
to the listener, which ``ArenaView`` turns into paper scraps, ink and sound.
That split is what lets the bot play a run with no display.

The server never replays a run, so nothing here has to be deterministic
across devices; it checks a submitted score against ``ScoreBounds`` in the
shared module instead, and the bound has to stay true of this module, as
it is of the Java edition's ``Arena``."""
import math

from papercut.play import enemy as en
from papercut.play.drop import Drop
from papercut.play.enemy import Enemy
from papercut.play.sheet import Sheet
from papercut.play.shot import Shot

WIDTH = 1600.0
HEIGHT = 1000.0
# How long a creature takes to be drawn onto the page before it moves.
SPAWN_TIME = en.SPAWN_TIME
STEP = 1.0 / 60.0

CLASSIC = 0
# No pencil: steer the quill between the ends of paper gates to burst them.
FOLD = 1
# Classic, on the day's seed, so everyone faces the same waves.
DAILY = 2

SHIP_RADIUS = 14.0
SHIP_SPEED = 430.0
SHOT_SPEED = 1100.0
FIRE_INTERVAL = 0.085
MAX_MULTIPLIER = 20
EXTRA_LIFE_EVERY = 100000
MAX_LIVES = 6
MAX_BOMBS = 6
RESPAWN_TIME = 1.6
SHIELD_TIME = 2.2

_MASK64 = 0xFFFFFFFFFFFFFFFF


class Listener:
    """What the game wants seen and heard. Every call happens inside
    ``Arena.step``, on whatever thread steps the arena."""

    def burst(self, x, y, colour, size, big):
        """Something was cut up at (x, y), in its own colour; ``size`` is its radius."""

    def fired(self, streams):
        pass

    def hit(self, x, y):
        pass

    def spawned(self, e):
        pass

    def picked(self, x, y, multiplier):
        pass

    def quillLost(self, x, y, livesLeft):
        pass

    def erased(self, x, y):
        pass

    def extraLife(self):
        pass

    def over(self):
        pass


class Arena:
    def __init__(self, mode, seed):
        self.mode = mode
        self._seed = 0x9E3779B97F4A7C15 if seed == 0 else seed & _MASK64
        self.sheet = Sheet(WIDTH, HEIGHT, 40.0)
        self.enemies = []
        self.shots = []
        self.drops = []
        self._pool = []
        self._listener = None

        # ---- the quill and its controls ----
        self.shipX = WIDTH / 2
        self.shipY = HEIGHT / 2
        self.shipVx = 0.0
        self.shipVy = 0.0
        # Facing, in degrees clockwise from +x: where it flies, not where it aims.
        self.shipAngle = -90.0
        self.aimAngle = -90.0
        self.shipAlive = True
        self.respawn = 0.0
        self.shield = SHIELD_TIME

        self.moveX = 0.0
        self.moveY = 0.0
        self.aimX = 0.0
        self.aimY = 0.0
        self.firing = False
        self.bombPressed = False

        # ---- the run ----
        self.score = 0
        self.multiplier = 1
        # The highest the multiplier reached this run, which the server checks.
        self.peakMultiplier = 1
        self._endRequested = False
        self.lives = 1 if mode == FOLD else 3
        self.bombs = 0 if mode == FOLD else 3
        self.time = 0.0
        self.kills = 0
        self.gates = 0
        self.over = False
        self._nextLife = EXTRA_LIFE_EVERY
        self._fireCooldown = 0.0
        self._budget = 0.0
        self._eventTimer = 18.0
        self._eraseFlash = 0.0

    def addErasers(self, extra):
        """Adds erasers bought in the shop to this run's starting pile."""
        if self.mode != FOLD:
            self.bombs = min(MAX_BOMBS, self.bombs + extra)

    def setListener(self, l):
        self._listener = l

    def respawning(self):
        """True while the quill is gone and waiting to be folded again."""
        return not self.shipAlive and not self.over

    def eraseFlash(self):
        return self._eraseFlash

    def endNow(self):
        """Ends the run on its next step, as losing the last quill would: what
        the end-to-end tests use to reach the end-of-run card without playing
        a whole run. Read on the step, so it is safe to call from any thread."""
        self._endRequested = True

    def step(self, dt):
        """Advances the game by ``dt`` seconds. Call it with STEP; a larger step
        lets fast things pass through each other."""
        if self._endRequested and not self.over:
            self.lives = 1
            self.shipAlive = True
            self._loseQuill()
        if self.over:
            self.sheet.update(dt)
            return
        self.time += dt
        self._eraseFlash = max(0.0, self._eraseFlash - dt)
        self.sheet.update(dt)
        self._stepShip(dt)
        self._direct(dt)
        self._stepEnemies(dt)
        self._stepShots(dt)
        self._stepDrops(dt)
        self._collide()
        self._compact()

    # ---- the quill ----

    def _stepShip(self, dt):
        if not self.shipAlive:
            self.respawn -= dt
            if self.respawn <= 0 and self.lives > 0:
                self.shipAlive = True
                self.shipX = WIDTH / 2
                self.shipY = HEIGHT / 2
                self.shipVx = 0.0
                self.shipVy = 0.0
                self.shield = SHIELD_TIME
            return
        self.shield = max(0.0, self.shield - dt)
        mx = self.moveX
        my = self.moveY
        m = math.sqrt(mx * mx + my * my)
        if m > 1:
            mx /= m
            my /= m
        # A little inertia, so the quill banks instead of teleporting.
        k = min(1.0, dt * 14)
        self.shipVx += (mx * SHIP_SPEED - self.shipVx) * k
        self.shipVy += (my * SHIP_SPEED - self.shipVy) * k
        self.shipX = clamp(self.shipX + self.shipVx * dt, SHIP_RADIUS, WIDTH - SHIP_RADIUS)
        self.shipY = clamp(self.shipY + self.shipVy * dt, SHIP_RADIUS, HEIGHT - SHIP_RADIUS)
        if m > 0.15:
            self.shipAngle = turn(self.shipAngle, deg(self.shipVx, self.shipVy), 900 * dt)
        am = math.sqrt(self.aimX * self.aimX + self.aimY * self.aimY)
        if am > 0.3:
            self.aimAngle = deg(self.aimX, self.aimY)
        if self.mode != FOLD:
            self._fireCooldown -= dt
            if self.firing and am > 0.3 and self._fireCooldown <= 0:
                self._fire()
                self._fireCooldown = FIRE_INTERVAL
            if self.bombPressed and self.bombs > 0:
                self._erase()
        self.bombPressed = False
        if self.time * 7 % 1 < dt * 7:
            # The quill's wake ruffles the page.
            self.sheet.poke(self.shipX, self.shipY, 60.0, 30.0)

    def streams(self):
        """The pencil gets more strokes as the multiplier climbs: the reward for
        staying alive is felt in the hand, not just in the score."""
        return 5 if self.multiplier >= 15 else 3 if self.multiplier >= 8 else 2

    def _fire(self):
        n = self.streams()
        a = self.aimAngle
        rad = math.radians(a)
        nx = -math.sin(rad)
        ny = math.cos(rad)
        for i in range(n):
            if n == 2:
                spread = 0.0
                side = -7.0 if i == 0 else 7.0
            else:
                spread = (i - (n - 1) / 2.0) * 5.0
                side = 0.0
            sa = math.radians(a + spread)
            s = Shot()
            s.x = self.shipX + nx * side + math.cos(sa) * 18
            s.y = self.shipY + ny * side + math.sin(sa) * 18
            s.vx = math.cos(sa) * SHOT_SPEED
            s.vy = math.sin(sa) * SHOT_SPEED
            s.angle = a + spread
            self.shots.append(s)
        if self._listener is not None:
            self._listener.fired(n)

    def _erase(self):
        self.bombs -= 1
        self._eraseFlash = 0.6
        # Indexed: a crane cut up here unfolds into the list being walked.
        i = 0
        while i < len(self.enemies):
            e = self.enemies[i]
            if not e.dead and e.kind != en.GATE:
                self._kill(e, 2, False)
            i += 1
        self.sheet.poke(self.shipX, self.shipY, 900.0, 900.0)
        if self._listener is not None:
            self._listener.erased(self.shipX, self.shipY)

    def _loseQuill(self):
        self.shipAlive = False
        self.lives -= 1
        self.multiplier = 1
        self.respawn = RESPAWN_TIME
        self.sheet.poke(self.shipX, self.shipY, 500.0, 700.0)
        # Losing a life clears the page, without points: a fresh start,
        # not a reward.
        for e in self.enemies:
            if not e.dead:
                e.dead = True
                if self._listener is not None:
                    self._listener.burst(e.x, e.y, en.COLOUR[e.kind], e.r, False)
        self.drops.clear()
        if self._listener is not None:
            self._listener.quillLost(self.shipX, self.shipY, self.lives)
        if self.lives <= 0:
            self.over = True
            if self._listener is not None:
                self._listener.over()

    # ---- the director ----

    def _direct(self, dt):
        """The pressure of the run: a spawn budget that grows with time, spent on
        whatever the clock has unlocked, plus a set piece now and then."""
        if not self.shipAlive:
            return
        if self.mode == FOLD:
            self._directFold(dt)
            return
        # It never levels off: past five minutes the page fills faster still, so
        # every run ends and a leaderboard measures skill, not patience.
        t = self.time
        self._budget += dt * (1.1 + min(t, 300.0) * 0.035 + max(0.0, t - 300) * 0.03)
        while self._budget >= 1:
            kind = self._pickKind()
            self._budget -= _cost(kind)
            self._spawnAtEdge(kind)
        self._eventTimer -= dt
        if self._eventTimer <= 0:
            self._eventTimer = 14 + self.rnd() * 8 - min(t, 240.0) / 40
            self._setPiece()

    def _pickKind(self):
        r = self.rnd()
        if self.time > 70 and r < 0.05:
            return en.INKWELL
        if self.time > 45 and r < 0.17:
            return en.SNIPPER
        if self.time > 25 and r < 0.32:
            return en.CRANE
        return en.DART if r < 0.62 else en.PINWHEEL

    def _setPiece(self):
        which = int(self.rnd() * (3 if self.time > 40 else 2))
        if which == 0:
            # A ring of darts folding in from every side at once.
            n = 10 + int(min(14.0, self.time / 12))
            for i in range(n):
                t = math.pi * 2 * i / n
                self.spawn(en.DART, self.shipX + math.cos(t) * 380, self.shipY + math.sin(t) * 380)
        elif which == 1:
            # Pinwheels pouring out of the four corners.
            for c in range(4):
                cx = 60.0 if c % 2 == 0 else WIDTH - 60
                cy = 60.0 if c < 2 else HEIGHT - 60
                for i in range(5):
                    self.spawn(en.PINWHEEL, cx + self.rnd() * 40 - 20, cy + self.rnd() * 40 - 20)
        else:
            # A wall of snippers down one side.
            left = self.shipX > WIDTH / 2
            for i in range(6):
                self.spawn(en.SNIPPER, 50.0 if left else WIDTH - 50, 120 + i * (HEIGHT - 240) / 5)

    def _directFold(self, dt):
        gatesUp = 0
        for e in self.enemies:
            if not e.dead and e.kind == en.GATE:
                gatesUp += 1
        while gatesUp < 4 + min(4, int(self.time / 30)):
            self._spawnAtEdge(en.GATE)
            gatesUp += 1
        self._budget += dt * (1.6 + min(self.time, 240.0) * 0.05)
        while self._budget >= 1:
            self._budget -= 1
            self._spawnAtEdge(en.DART)

    def _spawnAtEdge(self, kind):
        for attempt in range(8):
            if kind == en.GATE or kind == en.INKWELL:
                x = 120 + self.rnd() * (WIDTH - 240)
                y = 120 + self.rnd() * (HEIGHT - 240)
            elif self.rnd() < 0.5:
                x = 40.0 if self.rnd() < 0.5 else WIDTH - 40
                y = 40 + self.rnd() * (HEIGHT - 80)
            else:
                x = 40 + self.rnd() * (WIDTH - 80)
                y = 40.0 if self.rnd() < 0.5 else HEIGHT - 40
            dx = x - self.shipX
            dy = y - self.shipY
            if dx * dx + dy * dy > 320 * 320 or attempt == 7:
                self.spawn(kind, x, y)
                return

    def spawn(self, kind, x, y):
        e = self._pool.pop() if len(self._pool) > 0 else Enemy()
        e.set(kind, clamp(x, 30.0, WIDTH - 30), clamp(y, 30.0, HEIGHT - 30))
        if kind == en.PINWHEEL:
            a = self.rnd() * 6.2832
            e.vx = math.cos(a) * 90
            e.vy = math.sin(a) * 90
        elif kind == en.GATE:
            e.angle = self.rnd() * 180
            e.u = (self.rnd() - 0.5) * 40
        self.enemies.append(e)
        if self._listener is not None:
            self._listener.spawned(e)
        return e

    # ---- the creatures ----

    def _stepEnemies(self, dt):
        t = self.time
        ramp = min(2.6, 1 + min(t, 240.0) / 400 + max(0.0, t - 240) / 260)
        enemies = self.enemies
        # The list grows while it is walked (cranes unfold, inkwells burst).
        i = 0
        while i < len(enemies):
            e = enemies[i]
            i += 1
            if e.dead:
                continue
            e.age += dt
            if e.age < SPAWN_TIME:
                continue
            tx = self.shipX if self.shipAlive else WIDTH / 2
            ty = self.shipY if self.shipAlive else HEIGHT / 2
            dx = tx - e.x
            dy = ty - e.y
            d = math.sqrt(dx * dx + dy * dy) + 0.001
            kind = e.kind
            if kind == en.DART:
                e.angle = turn(e.angle, deg(dx, dy), 220 * dt)
                sp = 165 * ramp
                rad = math.radians(e.angle)
                e.vx = math.cos(rad) * sp
                e.vy = math.sin(rad) * sp
            elif kind == en.PINWHEEL:
                e.angle += 260 * dt
                if e.x < e.r or e.x > WIDTH - e.r:
                    e.vx = -e.vx
                if e.y < e.r or e.y > HEIGHT - e.r:
                    e.vy = -e.vy
            elif kind == en.CRANE:
                e.t += dt
                base = deg(dx, dy) + math.sin(e.t * 2.2) * 55
                e.angle = turn(e.angle, base, 160 * dt)
                rad = math.radians(e.angle)
                e.vx = math.cos(rad) * 140 * ramp
                e.vy = math.sin(rad) * 140 * ramp
            elif kind == en.CRANELET:
                e.t += dt
                # Orbits as it closes in, which makes it hard to line up.
                ox = -dy / d
                oy = dx / d
                sp = 230 * ramp
                k = min(1.0, dt * 3)
                e.vx += ((dx / d * 0.7 + ox * 0.7) * sp - e.vx) * k
                e.vy += ((dy / d * 0.7 + oy * 0.7) * sp - e.vy) * k
                e.angle = deg(e.vx, e.vy)
            elif kind == en.SNIPPER:
                e.t += dt
                if e.u == 0:
                    # Lining up: slow, turning to face the quill.
                    e.angle = turn(e.angle, deg(dx, dy), 240 * dt)
                    e.vx *= 0.9
                    e.vy *= 0.9
                    if e.t > 1.1:
                        e.u = 1.0
                        e.t = 0.0
                        rad = math.radians(e.angle)
                        e.vx = math.cos(rad) * 720
                        e.vy = math.sin(rad) * 720
                elif e.t > 0.55:
                    e.u = 0.0
                    e.t = 0.0
            elif kind == en.INKWELL:
                self._pull(e, dt)
                e.angle += 20 * dt
                e.vx = dx / d * 30
                e.vy = dy / d * 30
                if e.u >= 8:
                    self._burstInkwell(e)
            elif kind == en.GATE:
                e.angle += e.u * dt
            e.x = clamp(e.x + e.vx * dt, e.r * 0.5, WIDTH - e.r * 0.5)
            e.y = clamp(e.y + e.vy * dt, e.r * 0.5, HEIGHT - e.r * 0.5)
        # Creatures of a kind push apart a little, so a crowd reads as many
        # shapes instead of one smudge.
        n = len(enemies)
        for i in range(n):
            a = enemies[i]
            if not a.live() or a.kind == en.GATE:
                continue
            for j in range(i + 1, n):
                b = enemies[j]
                if not b.live() or b.kind != a.kind:
                    continue
                dx = b.x - a.x
                dy = b.y - a.y
                mn = (a.r + b.r) * 0.8
                d2 = dx * dx + dy * dy
                if d2 < mn * mn and d2 > 0.01:
                    d = math.sqrt(d2)
                    push = (mn - d) * 0.5 / d
                    a.x -= dx * push
                    a.y -= dy * push
                    b.x += dx * push
                    b.y += dy * push

    def _pull(self, w, dt):
        """An inkwell drinks: it pulls the quill a little, ink drops and pinwheels
        a lot, bends pencil strokes, and swallows pinwheels that reach it."""
        if w.age % 0.25 < dt:
            self.sheet.poke(w.x, w.y, 220.0, -60.0)
        if self.shipAlive:
            dx = w.x - self.shipX
            dy = w.y - self.shipY
            d2 = dx * dx + dy * dy
            if d2 < 360 * 360:
                d = math.sqrt(d2) + 1
                self.shipX += dx / d * 90 * dt
                self.shipY += dy / d * 90 * dt
        for p in self.drops:
            dx = w.x - p.x
            dy = w.y - p.y
            d = math.sqrt(dx * dx + dy * dy) + 1
            if d < 300:
                p.vx += dx / d * 500 * dt
                p.vy += dy / d * 500 * dt
        for s in self.shots:
            dx = w.x - s.x
            dy = w.y - s.y
            d2 = dx * dx + dy * dy
            if d2 < 200 * 200:
                d = math.sqrt(d2) + 1
                s.vx += dx / d * 2400 * dt
                s.vy += dy / d * 2400 * dt
                s.angle = deg(s.vx, s.vy)
        for e in self.enemies:
            if e is w or not e.live() or e.kind != en.PINWHEEL:
                continue
            dx = w.x - e.x
            dy = w.y - e.y
            d = math.sqrt(dx * dx + dy * dy) + 1
            if d < 320:
                e.vx += dx / d * 260 * dt
                e.vy += dy / d * 260 * dt
            if d < w.r:
                e.dead = True
                w.u += 1
                w.r = en.RADIUS[en.INKWELL] + w.u * 2
                if self._listener is not None:
                    self._listener.burst(e.x, e.y, en.COLOUR[en.INKWELL], 12.0, False)

    def _burstInkwell(self, w):
        w.dead = True
        self.sheet.poke(w.x, w.y, 300.0, 600.0)
        if self._listener is not None:
            self._listener.burst(w.x, w.y, en.COLOUR[en.INKWELL], w.r, True)
        for i in range(7):
            t = math.pi * 2 * i / 7
            d = self.spawn(en.DART, w.x + math.cos(t) * 30, w.y + math.sin(t) * 30)
            d.age = SPAWN_TIME - 0.15
            d.angle = math.degrees(t)

    # ---- pencil strokes and ink drops ----

    def _stepShots(self, dt):
        for s in self.shots:
            s.x += s.vx * dt
            s.y += s.vy * dt
            if s.x < 0 or s.y < 0 or s.x > WIDTH or s.y > HEIGHT:
                s.dead = True
                self.sheet.poke(clamp(s.x, 0.0, WIDTH), clamp(s.y, 0.0, HEIGHT), 50.0, 60.0)

    def _stepDrops(self, dt):
        for p in self.drops:
            p.life -= dt
            if p.life <= 0:
                p.dead = True
                continue
            if self.shipAlive:
                dx = self.shipX - p.x
                dy = self.shipY - p.y
                d2 = dx * dx + dy * dy
                if d2 < 110 * 110:
                    d = math.sqrt(d2) + 1
                    p.vx += dx / d * 1800 * dt
                    p.vy += dy / d * 1800 * dt
                if d2 < 26 * 26:
                    p.dead = True
                    self.multiplier = min(MAX_MULTIPLIER, self.multiplier + 1)
                    self.peakMultiplier = max(self.peakMultiplier, self.multiplier)
                    if self._listener is not None:
                        self._listener.picked(p.x, p.y, self.multiplier)
                    continue
            drag = 1 - min(1.0, dt * 2.5)
            p.vx *= drag
            p.vy *= drag
            p.x = clamp(p.x + p.vx * dt, 8.0, WIDTH - 8)
            p.y = clamp(p.y + p.vy * dt, 8.0, HEIGHT - 8)

    # ---- collisions ----

    def _collide(self):
        enemies = self.enemies
        for s in self.shots:
            if s.dead:
                continue
            # Indexed: a crane cut up here unfolds into the list being walked.
            i = 0
            while i < len(enemies):
                e = enemies[i]
                i += 1
                if not e.live() or e.kind == en.GATE:
                    continue
                dx = e.x - s.x
                dy = e.y - s.y
                rr = e.r + 6
                if dx * dx + dy * dy < rr * rr:
                    s.dead = True
                    e.hp -= 1
                    if e.hp <= 0:
                        self._kill(e, 1, True)
                    else:
                        self.sheet.poke(e.x, e.y, 60.0, 120.0)
                        if self._listener is not None:
                            self._listener.hit(s.x, s.y)
                    break
        if not self.shipAlive:
            return
        i = 0
        while i < len(enemies):
            e = enemies[i]
            i += 1
            if not e.live():
                continue
            if e.kind == en.GATE:
                # A gate that folds the quill clears the page, so nothing
                # after it in the list is live any more.
                self._gate(e)
                continue
            dx = e.x - self.shipX
            dy = e.y - self.shipY
            rr = e.r * 0.8 + SHIP_RADIUS
            if dx * dx + dy * dy < rr * rr and self.shield <= 0:
                self._loseQuill()
                return

    def _gate(self, g):
        """A gate is two posts and the strip between them. Touching a post folds
        the quill; crossing the strip bursts the gate and cuts up everything
        near it."""
        rad = math.radians(g.angle)
        hx = math.cos(rad) * g.r
        hy = math.sin(rad) * g.r
        reach = SHIP_RADIUS + 9
        for end in (-1, 1):
            dx = g.x + hx * end - self.shipX
            dy = g.y + hy * end - self.shipY
            if dx * dx + dy * dy < reach * reach and self.shield <= 0:
                self._loseQuill()
                return
        # Distance from the quill to the strip, and where along it.
        px = self.shipX - g.x
        py = self.shipY - g.y
        along = (px * hx + py * hy) / (g.r * g.r)
        cross = abs(px * hy - py * hx) / g.r
        if -0.85 < along < 0.85 and cross < SHIP_RADIUS:
            g.dead = True
            self.gates += 1
            self.multiplier = min(MAX_MULTIPLIER, self.multiplier + 1)
            self.sheet.poke(g.x, g.y, 340.0, 700.0)
            if self._listener is not None:
                self._listener.burst(g.x, g.y, en.COLOUR[en.GATE], g.r, True)
            self._addScore(250)
            i = 0
            while i < len(self.enemies):
                e = self.enemies[i]
                i += 1
                if e.live() and e.kind != en.GATE:
                    dx = e.x - g.x
                    dy = e.y - g.y
                    if dx * dx + dy * dy < 230 * 230:
                        self._kill(e, 1, True)

    def _kill(self, e, scoreFactor, dropInk):
        """Cuts a creature up: points at ``scoreFactor``, a burst, ink drops if
        ``dropInk``, and whatever it leaves behind."""
        e.dead = True
        self.kills += 1
        self._addScore(en.POINTS[e.kind] // scoreFactor)
        big = e.kind == en.INKWELL or e.kind == en.SNIPPER or e.kind == en.CRANE
        self.sheet.poke(e.x, e.y, 220.0 if big else 120.0, 500.0 if big else 260.0)
        if self._listener is not None:
            self._listener.burst(e.x, e.y, en.COLOUR[e.kind], e.r, big)
        if dropInk:
            n = 8 if e.kind == en.INKWELL else 1 if e.kind == en.PINWHEEL else 2
            for i in range(n):
                p = Drop()
                p.x = e.x
                p.y = e.y
                a = self.rnd() * 6.2832
                sp = 60 + self.rnd() * 120
                p.vx = math.cos(a) * sp
                p.vy = math.sin(a) * sp
                self.drops.append(p)
        if e.kind == en.CRANE:
            # It unfolds into two cranelets, flung out to either side.
            rad = math.radians(e.angle + 90)
            for s in (-1, 1):
                c = self.spawn(en.CRANELET, e.x + math.cos(rad) * 20 * s, e.y + math.sin(rad) * 20 * s)
                c.age = SPAWN_TIME
                c.vx = math.cos(rad) * 260 * s
                c.vy = math.sin(rad) * 260 * s

    def _addScore(self, points):
        self.score += points * self.multiplier
        if self.score >= self._nextLife:
            # Each extra quill costs twice the last: at a full multiplier a flat
            # step came round every few dozen cuts and a good run never ended.
            self._nextLife = self._nextLife * 2 + EXTRA_LIFE_EVERY
            if self.mode != FOLD:
                self.lives = min(MAX_LIVES, self.lives + 1)
                self.bombs = min(MAX_BOMBS, self.bombs + 1)
                if self._listener is not None:
                    self._listener.extraLife()

    def _compact(self):
        # In place, from the end: the lists are the ones the view and the bot
        # hold, and a dead creature goes back to the pool for the next spawn.
        enemies = self.enemies
        for i in range(len(enemies) - 1, -1, -1):
            e = enemies[i]
            if e.dead:
                del enemies[i]
                self._pool.append(e)
        shots = self.shots
        for i in range(len(shots) - 1, -1, -1):
            if shots[i].dead:
                del shots[i]
        drops = self.drops
        for i in range(len(drops) - 1, -1, -1):
            if drops[i].dead:
                del drops[i]

    # ---- arithmetic ----

    def rnd(self):
        """A xorshift generator: the daily mode hands every player the same seed,
        and so the same order of creatures, whatever the platform's Random does.
        The seed is kept as an unsigned 64-bit value, so Java's ``>>>`` is ``>>``."""
        s = self._seed
        s ^= (s << 13) & _MASK64
        s ^= s >> 7
        s ^= (s << 17) & _MASK64
        self._seed = s
        return ((s >> 40) & 0xffffff) / 16777216.0


def _cost(kind):
    if kind == en.INKWELL:
        return 6.0
    if kind == en.SNIPPER:
        return 2.5
    if kind == en.CRANE:
        return 2.0
    if kind == en.PINWHEEL:
        return 0.6
    return 1.0


def clamp(v, lo, hi):
    return lo if v < lo else hi if v > hi else v


def deg(x, y):
    """The direction of (x, y) in degrees clockwise from +x (y points down)."""
    return math.degrees(math.atan2(y, x))


def turn(frm, to, mx):
    """Turns ``frm`` toward ``to`` by at most ``mx`` degrees, the short way round."""
    d = to - frm
    while d > 180:
        d -= 360
    while d < -180:
        d += 360
    if d > mx:
        d = mx
    elif d < -mx:
        d = -mx
    return frm + d
