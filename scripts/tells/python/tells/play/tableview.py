"""The table in 3D: felt, chips, cards that arc out of the dealer's hand and
flip over, the characters sitting around it, the venue's wall behind, and
Cigar Sal's smoke drifting across the whole thing.

The view knows nothing about poker rules. It is told what to show --
``dealHole``, ``dealBoard``, ``bet``, ``reveal``, ``award`` and so on -- by
whoever runs the game: ``table.Table`` on this phone, or the server through
the online driver. Commands may come from any thread; they are queued and
applied at the start of the next frame, on the render thread.

Seat 0 is always the player, at the near edge of the table. The text over
the scene -- names, stacks, speech bubbles -- is the ``Hud``'s, which reads
``seats`` and asks ``project`` where things are on screen."""
import math

from java.com.codename1.gaming import GameView, Model, ParticleEmitter
from java.com.codename1.gpu import Material, Matrix4, PostProcess, Primitives, RenderState
from java.com.codenameone.examples.tells.poker import Card
from java.java.util import Vector

from tells.play import meshes, paint, sfx
from tells.play.art import signed

SEATS = 6
CARD_W = 0.62
CARD_H = 0.87
_FOV = 46.0
_ELEVATION = 44.0
# The transparent margin round every card picture, in texture pixels.
_CARD_PAD = 8
_CARD_PAD_W = (paint.CARD_W + _CARD_PAD * 2.0) / paint.CARD_W
_CARD_PAD_H = (paint.CARD_H + _CARD_PAD * 2.0) / paint.CARD_H
_RAIL = 0.17


def _ease(t):
    return 2 * t * t if t < 0.5 else 1 - (2 - 2 * t) * (2 - 2 * t) / 2


def _multiply(a, b):
    """Matrix4.multiply, in Python: a list cannot be an out parameter."""
    dst = [0.0] * 16
    for c in range(4):
        cb = c * 4
        for r in range(4):
            dst[cb + r] = (a[r] * b[cb] + a[4 + r] * b[cb + 1]
                           + a[8 + r] * b[cb + 2] + a[12 + r] * b[cb + 3])
    return dst


class SeatView:
    """What the ``Hud`` shows at a seat. Written on the render thread, read
    on the EDT: a frame-old name or stack is fine."""

    def __init__(self):
        self.name = None
        self.who = None
        self.chips = 0
        self.bet = 0
        self.status = None
        self.present = False
        self.folded = False
        self.turn = False
        self.dealer = False
        self.away = False
        self.bubble = None
        self.bubbleLeft = 0.0
        # Where the seat's name plate goes, in view pixels.
        self.plateX = 0.0
        self.plateY = 0.0
        # Where its bet pile is, in view pixels.
        self.betX = 0.0
        self.betY = 0.0


class _CardBody:
    """A card on the table. Its place is a seat-relative spot that is turned
    into world space every frame, so a rotation of the phone moves it.

    The back, and the face glued to it back to back: two quads, each culled
    from behind, so whichever side faces the camera is the one drawn and a
    flip never swaps a texture mid-turn."""

    def __init__(self):
        self.model = None
        self.front = None
        self.card = None
        # -1 for the board, else the seat it belongs to.
        self.seat = 0
        self.index = 0
        self.fromX = 0.0
        self.fromY = 0.0
        self.fromZ = 0.0
        self.t = 1.0
        self.delay = 0.0
        self.flight = 0.35
        self.flip = 0.0
        self.flipTarget = 0.0
        self.spin = 0.0
        self.mucked = False
        self.fade = 1.0


class _ChipPile:
    """A pile of chips: up to a dozen discs, stacked."""

    def __init__(self, view):
        self._view = view
        self.discs = []
        self.amount = 0

    def set(self, amount):
        v = self._view
        self.amount = amount
        n = 0 if amount <= 0 else min(12, 1 + int(math.log(amount / 5.0 + 1) * 2.2))
        while len(self.discs) < n:
            m = Model(v._disc, v._chipMaterials[len(self.discs) % len(v._chipMaterials)])
            m.setScale(0.17, 0.04, 0.17)
            v.addModel(m)
            self.discs.append(m)
        while len(self.discs) > n:
            v.removeModel(self.discs.pop())

    def place(self, x, z):
        for i in range(len(self.discs)):
            # Two columns once it is tall, so a big pot looks big.
            ox = 0.2 if i >= 7 else 0.0
            level = i - 7 if i >= 7 else i
            self.discs[i].setPosition(x + ox, 0.03 + level * 0.045, z)


class _Flight:
    """Chips in the air between two places."""

    def __init__(self):
        self.discs = []
        self.x0 = 0.0
        self.z0 = 0.0
        self.x1 = 0.0
        self.z1 = 0.0
        self.t = 0.0
        self.delay = 0.0
        self.landed = None


class TableView(GameView):
    def __init__(self, venue, backStyle):
        super().__init__()
        self._venue = venue
        self._backStyle = backStyle
        self.seats = [SeatView() for _ in range(SEATS)]
        self.pot = 0
        self.potX = 0.0
        self.potY = 0.0
        # The hand the board shows at a showdown, for the HUD's center line.
        self.headline = None
        self.headlineLeft = 0.0
        # Commands for the next frame; a Vector because they come from the
        # EDT and are drained on the render thread.
        self._queue = Vector()
        # Something that moves the game on once a frame: a callable (dt).
        self._ticker = None
        self._frameListener = None
        self._device = None
        self._quad = None
        self._disc = None
        self._backMaterial = None
        self._faces = {}
        self._chipMaterials = [None] * 4
        self._felt = None
        self._rail = None
        self._apron = None
        self._builtA = 0.0
        self._wall = None
        self._floor = None
        self._button = None
        self._portraits = [None] * SEATS
        self._smoke = None
        self._ember = None
        self._dust = None
        self._coins = None
        self._rx = 3.2
        self._rz = 2.2
        self._time = 0.0
        self._puff = 0.0
        self._smoker = -1
        self._viewProj = [0.0] * 16
        self._buttonSeat = -1
        self._cards = []
        self._spare = []
        self._bets = [None] * SEATS
        self._potPile = None
        self._flights = []
        self._dealClock = 0.0
        self.setClearColor(signed(0xff000000 | venue.floor))
        self.getCamera().setPerspective(_FOV, 0.1, 120.0)

    def getVenue(self):
        return self._venue

    def setTicker(self, ticker):
        """The game this view shows, moved on once a frame."""
        self._ticker = ticker

    def setFrameListener(self, frameListener):
        """Called after every frame, on the render thread; the HUD repaints
        from it."""
        self._frameListener = frameListener

    # ---- commands ----------------------------------------------------------

    def post(self, r):
        """Queues a change for the next frame."""
        self._queue.addElement(r)

    def seat(self, seat, name, who, chips):
        """Sits a character at a seat, or empties it with None."""
        def run():
            s = self.seats[seat]
            s.name = name
            s.who = who
            s.chips = chips
            s.present = name is not None
            s.folded = False
            s.status = None
            if seat != 0:
                self._setPortrait(seat, None if name is None else who)
        self.post(run)

    def newHand(self, dealer, stacks):
        """Clears the last hand away and marks the dealer."""
        stacks = None if stacks is None else list(stacks)

        def run():
            for c in self._cards:
                c.mucked = True
            for i in range(SEATS):
                s = self.seats[i]
                s.folded = False
                s.status = None
                s.bet = 0
                s.turn = False
                s.dealer = i == dealer
                if stacks is not None and i < len(stacks):
                    s.chips = stacks[i]
                if self._bets[i] is not None:
                    self._bets[i].set(0)
            if self._potPile is not None:
                self._potPile.set(0)
            self.pot = 0
            self.headline = None
            self._buttonSeat = dealer
            self._dealClock = 0.25
        self.post(run)

    def dealHole(self, seat, index, card):
        """Deals one hole card to a seat. ``card`` is None for one dealt face
        down to somebody else."""
        def run():
            b = self._newCard(card, seat, index)
            b.delay = self._dealClock
            self._dealClock += 0.09
            if seat == 0 and card is not None:
                # Yours turn over as they land.
                b.flipTarget = 180.0
            sfx.later(sfx.DEAL, b.delay)
        self.post(run)

    def dealBoard(self, dealt):
        """Deals board cards, face up, after sweeping the bets into the pot."""
        dealt = list(dealt)

        def run():
            self._sweepNow()
            have = 0
            for c in self._cards:
                if c.seat < 0 and not c.mucked:
                    have += 1
            delay = 0.35
            for i in range(len(dealt)):
                b = self._newCard(dealt[i], -1, have + i)
                b.delay = delay
                b.flipTarget = 180.0
                b.flight = 0.4
                delay += 0.16
                sfx.later(sfx.SNAP, b.delay)
        self.post(run)

    def bet(self, seat, amount, status):
        """A seat put ``amount`` more chips in. ``status`` is what the HUD
        says (CALL, RAISE 200, ALL IN)."""
        def run():
            s = self.seats[seat]
            s.status = status
            if amount <= 0:
                return
            s.chips = max(0, s.chips - amount)
            s.bet += amount
            total = s.bet
            self._fly(self.seatX(seat, 0.98), self.seatZ(seat, 0.98), self.seatX(seat, 0.62),
                      self.seatZ(seat, 0.62), 0.0, lambda: self._bets[seat].set(total))
            sfx.play(sfx.CHIP)
        self.post(run)

    def say(self, seat, status, folded):
        """A seat checked or folded: no chips move."""
        def run():
            s = self.seats[seat]
            s.status = status
            if folded:
                s.folded = True
                for c in self._cards:
                    if c.seat == seat and not c.mucked:
                        self._muck(c)
        self.post(run)

    def sync(self, seat, chips, away):
        """Corrects a seat's stack and presence from the server, between hands."""
        def run():
            self.seats[seat].chips = chips
            self.seats[seat].away = away
        self.post(run)

    def turn(self, seat):
        """Whose turn it is, or -1."""
        def run():
            for i in range(SEATS):
                self.seats[i].turn = i == seat
        self.post(run)

    def reveal(self, seat, shown):
        """A seat's cards turn over at a showdown."""
        shown = list(shown)

        def run():
            k = 0
            for c in self._cards:
                if c.seat == seat and not c.mucked and k < len(shown):
                    c.card = shown[c.index if c.index < len(shown) else k]
                    c.flipTarget = 180.0
                    k += 1
            sfx.play(sfx.SNAP)
        self.post(run)

    def award(self, seat, amount, line):
        """The pot, or a share of it, goes to a seat."""
        def run():
            self._sweepNow()
            if line is not None:
                self.headline = line
                self.headlineLeft = 2.6
            s = self.seats[seat]
            left = max(0, self.pot - amount)

            def landed():
                s.chips += amount
                self.pot = left
                self._potPile.set(left)
                if seat == 0:
                    self._celebrate(amount)
            self._fly(0.0, self._potZ(), self.seatX(seat, 0.98), self.seatZ(seat, 0.98), 0.25, landed)
            sfx.later(sfx.BELL, 0.25)
        self.post(run)

    def speak(self, seat, line):
        """A speech bubble over a seat."""
        def run():
            self.seats[seat].bubble = line
            self.seats[seat].bubbleLeft = 3.2 + len(line) * 0.04
        self.post(run)

    def announce(self, line):
        """A line across the middle of the table for a while."""
        def run():
            self.headline = line
            self.headlineLeft = 2.4
        self.post(run)

    def splat(self, frm, at, color):
        """A thrown emote: a burst of colour from one seat landing on another."""
        def run():
            if self._coins is None:
                return
            x = self._portraitX(at)
            z = self._portraitZ(at)
            self._coins.setColor(signed(0xff000000 | color))
            self._coins.burst(x, 0.6 if at == 0 else 1.0, z, 26)
            sfx.play(sfx.SPLAT)
        self.post(run)

    # ---- the frame ---------------------------------------------------------

    def onSetup(self, device):
        self._device = device
        self._quad = Primitives.quad(device, 1.0)
        self._disc = meshes.chip(40)
        self._backMaterial = self._cardMaterial(paint.back(self._backStyle))
        # Every face is painted now, not at its first flip, so a turn never
        # waits on a paint and an upload.
        for cid in range(52):
            self._face(Card.of(cid))
        # Ivory, oxblood, navy and black clay, each with its edge inserts.
        chipColors = [0xe6e0d2, 0x8a1d2a, 0x1e3a68, 0x17191e]
        both = RenderState.CullMode.NONE
        for i in range(len(chipColors)):
            self._chipMaterials[i] = (Material(Material.Type.PBR).setColor(signed(0xffffffff)).setRoughness(0.42)
                                      .setTexture(device.createTexture(paint.chip(chipColors[i])))
                                      .setRenderState(RenderState.opaque().setCullMode(both)))
        # One warm lamp over the table, everything else falling to dark:
        # soft shadows under the rail, the cards and the chips, the tone
        # mapped and graded the way a photograph of a card room is.
        (self.getLight().setDirection(-0.18, -1.0, -0.42).setColor(signed(0xfff6e2c0))
         .setAmbientColor(signed(0xff2a2e36)).setShadows(True).setShadowMap(2048, 7.0)
         .setShadowStyle(0.62, 0.0015).setShadowSoftness(2.2))
        self.getLight().setShadowCenter(0.0, 0.0, 0.4)
        (self.getEnvironment().setHemisphere(signed(0xff4a4236), signed(0xff0c0d10)).setToneMapping(True)
         .setExposure(0.95))
        self.setPostProcess(PostProcess().setFxaa(True).setBloom(0.86, 0.32)
                            .setGrade(1.1, 0.82, signed(0xff07090d), signed(0xfffff1dc))
                            .setVignette(0.62).setGrain(0.018))
        self._floor = Model(self._quad, Material(Material.Type.PBR).setColor(signed(0xffffffff)).setRoughness(0.9)
                            .setTexture(device.createTexture(paint.floor(self._venue, 256, 256)))
                            .setReceiveShadows(True))
        self._floor.getMaterial().setCastShadows(False)
        self.addModel(self._floor)
        self._wall = Model(self._quad, self._textured(paint.wall(self._venue, 1024, 384)))
        self.addModel(self._wall)
        self._button = Model(self._disc, Material(Material.Type.PBR).setColor(signed(0xffffffff))
                             .setRoughness(0.35).setTexture(device.createTexture(paint.dealer()))
                             .setRenderState(RenderState.opaque().setCullMode(both)))
        self._button.setScale(0.16, 0.03, 0.16)
        self.addModel(self._button)
        for i in range(SEATS):
            self._bets[i] = _ChipPile(self)
        self._potPile = _ChipPile(self)
        self._smoke = (ParticleEmitter(device, 160).setColor(0x70c8c4bc).setAdditive(False)
                       .setSpeed(0.05, 0.18).setLifetime(2.6, 4.2).setSize(0.08, 1.1)
                       .setGravity(-0.12).setDrag(0.4).setDirection(0.35, 1.0, 0.25, 30.0))
        self._smoke.addTo(self)
        self._ember = (ParticleEmitter(device, 24).setColor(signed(0xffff7a2a)).setAdditive(True)
                       .setSpeed(0.02, 0.08).setLifetime(0.2, 0.4).setSize(0.07, 0.02).setGravity(-0.2))
        self._ember.addTo(self)
        self._dust = (ParticleEmitter(device, 90).setColor(0x30fff0c0).setAdditive(True)
                      .setSpeed(0.01, 0.05).setLifetime(5.0, 8.0).setSize(0.03, 0.05).setGravity(-0.01))
        self._dust.addTo(self)
        self._coins = (ParticleEmitter(device, 160).setColor(signed(0xffffd34a)).setAdditive(False)
                       .setSpeed(1.4, 3.2).setLifetime(0.9, 1.6).setSize(0.12, 0.08).setGravity(5.0)
                       .setDirection(0.0, 1.0, 0.0, 40.0))
        self._coins.addTo(self)

    def update(self, deltaSeconds):
        dt = min(0.1, deltaSeconds)
        self._time += dt
        if self._ticker is not None:
            self._ticker(dt)
        self._drain()
        sfx.tick(dt)
        if self._device is None:
            return
        self._layout()
        self._animateCards(dt)
        self._animateFlights(dt)
        self._atmosphere(dt)
        for s in self.seats:
            if s.bubbleLeft > 0:
                s.bubbleLeft -= dt
                if s.bubbleLeft <= 0:
                    s.bubble = None
        if self.headlineLeft > 0:
            self.headlineLeft -= dt
            if self.headlineLeft <= 0:
                self.headline = None
        if self._frameListener is not None:
            self._frameListener()

    def _drain(self):
        # Not set up yet: the commands wait for the next frame.
        if self._device is None:
            return
        while not self._queue.isEmpty():
            r = self._queue.remove(0)
            r()

    def _layout(self):
        """Shapes the table to the screen -- a tall oval on a phone held
        upright, a wide one on its side -- and backs the camera off until it
        all fits."""
        w = max(1, self.getWidth())
        h = max(1, self.getHeight())
        aspect = float(w) / h
        # The table keeps a real table's proportions whatever the screen:
        # held upright, its long side runs away from you, and perspective
        # does the rest. The room fills what is left.
        if aspect < 1:
            self._rx = 1.75
            self._rz = 3.0
        else:
            self._rx = 3.0
            self._rz = 1.7
        rx = self._rx
        rz = self._rz
        if self._builtA != rx:
            self._buildTable()
        half = math.tan(math.radians(_FOV / 2))
        # Wide, the seats beside the table must fit too, not only the table.
        distW = (rx + (0.75 if aspect < 1 else 1.6)) / (aspect * half)
        distH = (rz * 0.95 + 0.6) / half
        dist = max(distW, distH)
        el = math.radians(_ELEVATION)
        tz = 0.35
        ex = 0.0
        ey = math.sin(el) * dist
        ez = tz + math.cos(el) * dist
        self.getCamera().setPosition(ex, ey, ez).setTarget(0.0, 0.0, tz)
        proj = Matrix4.perspective(math.radians(_FOV), aspect, 0.1, 120.0)
        view = Matrix4.lookAt(ex, ey, ez, 0.0, 0.0, tz, 0.0, 1.0, 0.0)
        self._viewProj = _multiply(proj, view)
        self._floor.setPosition(0.0, -0.75, 0.0).setRotation(-90.0, 0.0, 0.0).setScale(40.0, 40.0, 1.0)
        # The camera looks down at the table, so the top of the screen meets
        # the wall low down: it stands close behind the far seats, short,
        # with its sign where that view reaches, leaning toward the camera.
        wallZ = -rz - 1.5
        wallH = 3.6
        self._wall.setPosition(0.0, -0.35, wallZ).setRotation(-6.0, 0.0, 0.0).setScale(wallH * 3.2, wallH, 1.0)
        if self._buttonSeat >= 0:
            self._button.setVisible(True)
            self._button.setPosition(self.seatX(self._buttonSeat, 0.78) + 0.32, 0.04,
                                     self.seatZ(self._buttonSeat, 0.78))
        else:
            self._button.setVisible(False)
        size = self._tokenSize()
        for i in range(SEATS):
            s = self.seats[i]
            p = self._portraits[i]
            if p is not None:
                bob = math.sin(self._time * 6) * 0.03 if s.turn else 0.0
                # Stood on its edge, leaning back toward the lamp and you.
                (p.setPosition(self._portraitX(i), 0.62 + bob, self._portraitZ(i))
                 .setRotation(90 - _ELEVATION * 0.6, 0.0, 0.0).setScale(size, 0.05, size))
                p.setVisible(s.present and not s.away)
            self._bets[i].place(self.seatX(i, 0.62), self.seatZ(i, 0.62))
            # Your plate sits on the rail; everyone else's hangs under their
            # medallion like a name badge (the Hud aligns its top here).
            if i == 0:
                plate = self.project(self.seatX(0, 1.12), 0.0, self.seatZ(0, 1.12))
            else:
                plate = self.project(self._portraitX(i), 0.2, self._portraitZ(i))
            s.plateX = plate[0]
            s.plateY = plate[1]
            b = self.project(self.seatX(i, 0.62), 0.0, self.seatZ(i, 0.62) + 0.22)
            s.betX = b[0]
            s.betY = b[1]
        self._potPile.place(0.0, self._potZ())
        p = self.project(0.0, 0.0, self._potZ() + 0.3)
        self.potX = p[0]
        self.potY = p[1]

    def _animateCards(self, dt):
        cards = self._cards
        i = len(cards) - 1
        while i >= 0:
            c = cards[i]
            i -= 1
            if c.delay > 0:
                c.delay -= dt
                c.model.setVisible(False)
                c.front.setVisible(False)
                continue
            c.model.setVisible(True)
            c.front.setVisible(True)
            if c.t < 1:
                c.t = min(1.0, c.t + dt / c.flight)
            if c.flip != c.flipTarget and c.t > 0.75:
                # Ease out: quick off the felt, settling softly at the end.
                diff = c.flipTarget - c.flip
                step = max(dt * 90, abs(diff) * min(1.0, dt * 9))
                c.flip = min(c.flipTarget, c.flip + step) if diff > 0 else max(c.flipTarget, c.flip - step)
            if c.mucked:
                c.fade -= dt * 2.4
                if c.fade <= 0:
                    self.removeModel(c.model)
                    self.removeModel(c.front)
                    cards.pop(i + 1)
                    c.model = None
                    c.front = None
                    self._spare.append(c)
                    continue
            self._place(c)

    def _place(self, c):
        """Puts a card where it is in its flight: an arc from the dealer up
        and over to its spot, spinning flat, lifting as it turns over."""
        ty = 0.02 + c.index * 0.002
        tilt = 0.0
        scale = 1.0
        if c.seat < 0:
            tx = (c.index - 2) * (CARD_W + 0.1)
            tz = self._boardZ()
            yaw = 0.0
        elif c.seat == 0:
            tx = (c.index - 0.5) * CARD_W * 1.05
            # Held up off the rail, clear of the action bar on a tall table.
            tz = min(self._rz * 0.72, 2.35)
            ty = 0.35 + c.index * 0.01
            tilt = 42.0
            # Held up in front of you; less so across a wide table.
            scale = 1.05 if self._rx > 2 else 1.5
            yaw = 6.0 if c.index == 0 else -6.0
        else:
            off = (c.index - 0.5) * 0.28
            tx = self.seatX(c.seat, 0.72) + off
            tz = self.seatZ(c.seat, 0.72)
            yaw = float(c.seat * 60) + (8.0 if c.index == 0 else -8.0)
        if c.mucked:
            # Slides into the middle and sinks.
            k = 1 - c.fade
            tx = tx * (1 - k)
            tz = tz * (1 - k) + self._boardZ() * k
            ty = ty * (1 - k)
            scale *= max(0.05, c.fade)
        t = _ease(c.t)
        x = c.fromX + (tx - c.fromX) * t
        z = c.fromZ + (tz - c.fromZ) * t
        y = c.fromY + (ty - c.fromY) * t + math.sin(math.pi * t) * 0.6
        lift = math.sin(math.radians(c.flip)) * 0.3 * scale
        spin = (1 - t) * c.spin
        # One continuous turn about the card's own width: the back lies at
        # -90 and turns away, the face starts 180 behind it and ends at -90.
        ax = -90 + tilt - c.flip
        sx = CARD_W * scale * _CARD_PAD_W
        sy = CARD_H * scale * _CARD_PAD_H
        c.model.setPosition(x, y + lift, z).setRotation(ax, yaw + spin, 0.0).setScale(sx, sy, 1.0)
        c.front.setPosition(x, y + lift, z).setRotation(ax + 180, yaw + spin, 0.0).setScale(sx, sy, 1.0)
        c.front.setMaterial(self._face(c.card) if c.card is not None else self._backMaterial)

    def _animateFlights(self, dt):
        flights = self._flights
        i = len(flights) - 1
        while i >= 0:
            f = flights[i]
            i -= 1
            if f.delay > 0:
                f.delay -= dt
                continue
            f.t = min(1.0, f.t + dt / 0.4)
            t = _ease(f.t)
            for k in range(len(f.discs)):
                lag = max(0.0, min(1.0, t * 1.2 - k * 0.05))
                x = f.x0 + (f.x1 - f.x0) * lag
                z = f.z0 + (f.z1 - f.z0) * lag
                y = 0.05 + math.sin(math.pi * lag) * 0.5 + k * 0.04
                f.discs[k].setPosition(x, y, z)
            if f.t >= 1:
                for m in f.discs:
                    self.removeModel(m)
                flights.pop(i + 1)
                if f.landed is not None:
                    f.landed()

    def _atmosphere(self, dt):
        """Smoke off the cigar, the ember that glows when he draws on it, and
        dust turning in the light over the felt."""
        venue = self._venue
        sm = self._smoker
        if sm >= 0 and self.seats[sm].present and not self.seats[sm].away:
            tipX = self._portraitX(sm) + 0.38
            tipY = 0.68
            tipZ = self._portraitZ(sm) + 0.12
            self._puff -= dt
            # He draws on it every few seconds: a bright ember, then a cloud.
            cycle = math.fmod(self._time, 5.5)
            if cycle < 0.6 and self._ember is not None:
                self._ember.burst(tipX, tipY, tipZ, 1)
            if self._puff <= 0:
                n = 3 if 0.6 < cycle < 1.4 else 1
                self._smoke.burst(tipX, tipY, tipZ, n)
                self._puff = 0.16 + (1 - venue.haze) * 0.2
        if venue.haze > 0.2 and self._dust.getLiveCount() < 50 * venue.haze:
            t = self._time
            x = math.sin(t * 13.7) * self._rx * 0.8
            z = math.cos(t * 7.3) * self._rz * 0.8
            self._dust.burst(x, 0.4 + abs(math.sin(t * 3.1)) * 1.6, z, 1)
        cam = self.getCamera()
        self._smoke.update(dt, cam)
        self._ember.update(dt, cam)
        self._dust.update(dt, cam)
        self._coins.update(dt, cam)

    # ---- helpers -----------------------------------------------------------

    def _newCard(self, card, seat, index):
        b = self._spare.pop() if len(self._spare) > 0 else _CardBody()
        b.model = Model(self._quad, self._backMaterial)
        b.model.setVisible(False)
        self.addModel(b.model)
        b.front = Model(self._quad, self._face(card) if card is not None else self._backMaterial)
        b.front.setVisible(False)
        self.addModel(b.front)
        b.card = card
        b.seat = seat
        b.index = index
        # The dealer's hand: the far side of the table, a little above it.
        b.fromX = 0.0
        b.fromY = 0.5
        b.fromZ = -self._rz * 0.55
        b.t = 0.0
        b.delay = 0.0
        b.flight = 0.35
        b.flip = 0.0
        b.flipTarget = 0.0
        b.spin = 200.0 + index * 40
        b.mucked = False
        b.fade = 1.0
        self._cards.append(b)
        return b

    def _muck(self, c):
        c.mucked = True
        c.flipTarget = c.flip if c.flip > 90 else 0.0

    def _sweepNow(self):
        total = self.pot
        for i in range(SEATS):
            s = self.seats[i]
            if s.bet > 0:
                total += s.bet
                s.bet = 0
                self._fly(self.seatX(i, 0.62), self.seatZ(i, 0.62), 0.0, self._potZ(), 0.0, None)
                self._bets[i].set(0)
        self.pot = total
        if self._potPile is not None:
            self._potPile.set(total)

    def _fly(self, x0, z0, x1, z1, delay, landed):
        f = _Flight()
        f.x0 = x0
        f.z0 = z0
        f.x1 = x1
        f.z1 = z1
        f.delay = delay
        f.landed = landed
        for k in range(4):
            m = Model(self._disc, self._chipMaterials[k % len(self._chipMaterials)])
            m.setScale(0.15, 0.03, 0.15)
            m.setPosition(x0, 0.05, z0)
            self.addModel(m)
            f.discs.append(m)
        self._flights.append(f)

    def _celebrate(self, amount):
        if self._coins is not None:
            self._coins.setColor(signed(0xffd6b46a))
            self._coins.burst(0.0, 0.4, self._rz * 0.6, min(120, 20 + amount // 20))

    def _setPortrait(self, seat, who):
        if self._portraits[seat] is not None:
            self.removeModel(self._portraits[seat])
            self._portraits[seat] = None
        if self._smoker == seat:
            self._smoker = -1
        if who is None:
            return
        m = (Material(Material.Type.PBR).setColor(signed(0xffffffff)).setRoughness(0.28).setMetallic(0.15)
             .setTexture(self._device.createTexture(paint.token(who)))
             .setRenderState(RenderState.opaque().setCullMode(RenderState.CullMode.NONE)))
        self._portraits[seat] = Model(self._disc, m)
        self.addModel(self._portraits[seat])
        if who.smokes():
            self._smoker = seat

    def _face(self, c):
        key = c.id()
        m = self._faces.get(key)
        if m is None:
            m = self._cardMaterial(paint.face(c))
            self._faces[key] = m
        return m

    def _cardMaterial(self, image):
        """A card side: blended for its round corners, but writing depth, so
        two overlapping cards keep a fixed order instead of trading places
        from one frame to the next."""
        t = self._device.createTexture(paint.padded(image, _CARD_PAD))
        m = (Material(Material.Type.PBR).setColor(signed(0xffffffff)).setRoughness(0.55).setTexture(t)
             .setRenderState(RenderState.transparent().setDepthWrite(True)))
        m.setReceiveShadows(True)
        return m

    def _buildTable(self):
        """The table for the current proportions: felt, rail and apron."""
        rx = self._rx
        rz = self._rz
        self._builtA = rx
        for m in (self._felt, self._rail, self._apron):
            if m is not None:
                self.removeModel(m)
        both = RenderState.opaque().setCullMode(RenderState.CullMode.NONE)
        fh = int(math.floor(640 * rz / rx + 0.5))
        self._felt = Model(meshes.felt(rx, rz), Material(Material.Type.PBR).setColor(signed(0xffffffff))
                           .setRoughness(0.95).setTexture(self._device.createTexture(paint.felt(self._venue, 640, fh)))
                           .setReceiveShadows(True).setRenderState(both))
        self._felt.getMaterial().setCastShadows(False)
        self._rail = Model(meshes.rail(rx, rz, _RAIL), Material(Material.Type.PBR)
                           .setColor(signed(0xff000000 | paint.darken(self._venue.rail & 0xffffff, 20)))
                           .setRoughness(0.38).setRenderState(both))
        self._apron = Model(meshes.apron(rx, rz, _RAIL * 1.7, _RAIL * 0.4, -0.7),
                            Material(Material.Type.PBR).setColor(signed(0xff2a1a12)).setRoughness(0.5)
                            .setRenderState(both))
        self.addModel(self._apron)
        self.addModel(self._felt)
        self.addModel(self._rail)

    def _textured(self, image):
        t = self._device.createTexture(image)
        return (Material(Material.Type.UNLIT).setColor(signed(0xffffffff)).setTexture(t)
                .setRenderState(RenderState.transparent()))

    def seatX(self, seat, k):
        return -math.sin(math.radians(seat * 60)) * self._rx * k

    def seatZ(self, seat, k):
        return math.cos(math.radians(seat * 60)) * self._rz * k

    def _tokenSize(self):
        """Tokens are smaller on a wide table, which the camera sees from nearer."""
        return 0.32 if self._rx > 2 else 0.42

    def _portraitX(self, seat):
        return self.seatX(seat, 1.1 if seat == 0 else 1.2)

    def _portraitZ(self, seat):
        return self.seatZ(seat, 1.1 if seat == 0 else 1.18)

    def _boardZ(self):
        return -0.05

    def _potZ(self):
        return -self._rz * 0.38

    def project(self, x, y, z):
        """Where a point of the world is on this view, in pixels."""
        m = self._viewProj
        cx = m[0] * x + m[4] * y + m[8] * z + m[12]
        cy = m[1] * x + m[5] * y + m[9] * z + m[13]
        cw = m[3] * x + m[7] * y + m[11] * z + m[15]
        if cw <= 0.0001:
            return [-1000.0, -1000.0]
        nx = cx / cw
        ny = cy / cw
        return [(nx + 1) * 0.5 * self.getWidth(), (1 - ny) * 0.5 * self.getHeight()]
