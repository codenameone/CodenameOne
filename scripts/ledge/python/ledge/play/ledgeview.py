"""One level being played: the engine's ``PlatformView`` with Ledge's art, its
sounds, its touch controls, and a recorder.

Every tick's input is written to an ``InputLog``. That log is the run: the
server replays it to verify the score, and it becomes the ghost other
players race. An autopilot log can drive the hero instead of the player --
the title screen's attract mode and the screenshot tests use the demo log
``LevelPack`` ships for every level."""
from java.com.codename1.gaming import TouchControls
from java.com.codename1.gaming.platformer import InputLog, WeaponAbility, WorldEvent
from java.com.codename1.gaming.platformer.view import Feedback, PlatformView
from java.com.codename1.ui import CN
from java.com.codenameone.examples.ledge.levels import LevelPack

from ledge.play import sfx
from ledge.play.ledgeart import LedgeArt

# Rows of tiles the screen shows top to bottom.
VISIBLE_ROWS = 11.5


def _signed(v):
    # An ARGB colour as Java's signed int.
    v = v & 0xffffffff
    return v - (1 << 32) if v >= (1 << 31) else v


class Host:
    """Told about a run as it goes. PlayForm is the one implementation; it is
    called through Python only, so the methods are all it needs."""

    def hudChanged(self, view):
        """The score, coins, lives or keys changed. Called on the EDT."""

    def finished(self, view):
        """The level was finished or the last life lost. Called on the EDT."""


class LedgeView(PlatformView):
    VISIBLE_ROWS = VISIBLE_ROWS
    _film = False

    def __init__(self, a, b, c=None, d=None):
        """``LedgeView(index, seed)`` plays a level of the pack;
        ``LedgeView(level, theme, depth, seed)`` one that is not in it, such as
        a level being play-tested in the editor (``depth`` true for 2.5D)."""
        if isinstance(a, int):
            index = a
            seed = b
            level = LevelPack.load(index)
            theme = LevelPack.THEMES[index]
            depth = LevelPack.DEPTH[index]
        else:
            index = -1
            level = a
            theme = b
            depth = c
            seed = d
        super().__init__(level.createWorld(seed), LedgeArt(theme))
        self._index = index
        self._seed = seed
        self._log = InputLog()
        self._host = None
        self._autopilot = None
        self._reported = False
        self._lastScore = -1
        self._lastCoins = -1
        self._lastLives = -1
        self._lastHealth = -1
        self._lastKeys = -1
        self._filmStepping = False
        self.setArtScale(LedgeArt.ART_SCALE)
        self.setVisibleRows(VISIBLE_ROWS)

        class _Sink(Feedback.Sink):
            def sound(self, name, x, y):
                if name != "pickup":
                    # pickups are voiced by onEvent, which knows what was picked up
                    sfx.play(name)

            def burst(self, x, y, count, color):
                # The view draws its own sprite particles for every burst.
                pass

        self.setFeedbackSink(_Sink())
        world = self.getWorld()
        levelHeight = world.getGrid().getRows() * (world.getGrid().getTileSize() >> 16)
        far = LedgeArt.image("bg_" + theme + "_0")
        if far is not None:
            # Clear to the far backdrop's own top colour, so a camera that
            # looks above the backdrops -- the 2.5D view does, climbing --
            # sees more sky rather than black.
            self.setClearColor(_signed(0xff000000 | (far.subImage(0, 0, 1, 1, False).getRGB()[0] & 0xffffff)))
        factors = [0.08, 0.3, 0.55]
        for i in range(len(factors)):
            bg = LedgeArt.image("bg_" + theme + "_" + str(i))
            if bg is not None:
                # Each backdrop is 1024 art pixels tall; rest its bottom on the
                # level's floor so the far hills never show a gap under them.
                self.addBackground(bg, factors[i], levelHeight - bg.getHeight() / float(LedgeArt.ART_SCALE))
        if depth:
            # Blocks wear the world's own tiles: grass-topped ground (open on
            # top only) and a ledge with both ends. Spikes and ladders are
            # thin shapes that read better in flat colour.
            art = self.getArt()
            # The ledge tile is a plank across the top quarter of the cell
            # with pegs hanging under it; a ledge block is that quarter tall,
            # so it wears the plank alone. The whole cell, squeezed onto it,
            # drew the pegs as dark streaks.
            ledge = art.cell(25)
            if ledge is not None:
                ledge = ledge.subImage(0, 0, ledge.getWidth(), max(1, ledge.getHeight() // 4), True)
            self.setDepthTextures(art.cell(1), ledge, None, None)
            self.setDepthColors(_signed(0xffffffff), _signed(0xffffffff), _signed(0xffe8ecf4), _signed(0xffc9945a))
        self.setDepth(depth)
        owner = self

        class _Source(PlatformView.InputSource):
            def __init__(self):
                self.one = [0]

            def next(self, world, local):
                t = world.getTick()
                ap = owner._autopilot
                if ap is not None:
                    bits = ap[t] if t < len(ap) else 0
                else:
                    bits = local
                owner._log.add(bits)
                self.one[0] = bits
                return self.one

        self.setInputSource(_Source())
        if not CN.isDesktop():
            self._addTouchControls()

    def _addTouchControls(self):
        tc = self.getControls()
        unit = min(CN.getDisplayWidth(), CN.getDisplayHeight()) / 10.0
        tc.addJoystick(unit * 1.15, TouchControls.LEFT, TouchControls.BOTTOM, unit * 0.5)
        tc.addButton(ord(' '), unit * 0.85, TouchControls.RIGHT, TouchControls.BOTTOM, unit * 0.45, unit * 0.5).setLabel("JUMP")
        tc.addButton(ord('z'), unit * 0.6, TouchControls.RIGHT, TouchControls.BOTTOM, unit * 2.4, unit * 0.35).setLabel("DASH")
        if self.getWorld().getPlayer().getAbility(WeaponAbility) is not None:
            tc.addButton(ord('x'), unit * 0.6, TouchControls.RIGHT, TouchControls.BOTTOM, unit * 0.6, unit * 2.25).setLabel("FIRE")

    def setAutopilot(self, encoded):
        """Hands the hero to a recorded input instead of the player; None gives
        control back. ``encoded`` is an InputLog encoding."""
        if encoded is None or len(encoded) == 0:
            self._autopilot = None
        else:
            self._autopilot = InputLog.decode(encoded, 1 << 20).toArray()
        self.getControls().setVisible(self._autopilot is None)

    def race(self, seed, encoded):
        """Races a recorded run: the ghost plays the same level, from the same
        seed, tick for tick beside the live hero. Add it before the run starts."""
        if encoded is None or len(encoded) == 0 or self._index < 0:
            return
        self.addGhost(LevelPack.load(self._index).createWorld(seed), InputLog.decode(encoded, 1 << 20).toArray(), 110)

    def isAutopilot(self):
        return self._autopilot is not None

    def setHost(self, host):
        self._host = host

    def getLevelIndex(self):
        """The level's index in LevelPack, or -1 for a level from the editor."""
        return self._index

    def getSeed(self):
        return self._seed

    def getLog(self):
        """The input recorded so far."""
        return self._log

    @staticmethod
    def setFilm(on):
        """Film mode, for the template's videos: views stop following the clock
        and move only when filmStep says so, so a capture that takes half a
        second still shows exactly the next moment of the game."""
        LedgeView._film = on

    def filmStep(self, seconds):
        """Advances this view by ``seconds`` while in film mode."""
        self._filmStepping = True
        try:
            super().frame(seconds)
        finally:
            self._filmStepping = False

    def frame(self, deltaSeconds):
        super().frame(0.0 if LedgeView._film and not self._filmStepping else deltaSeconds)

    def onTick(self, localInput):
        w = self.getWorld()
        health = 0
        if w.getPlayer() is not None and w.getPlayer().getHealth() is not None:
            health = w.getPlayer().getHealth().getCurrent()
        if (w.getScore() != self._lastScore or w.getCoins() != self._lastCoins or w.getLives() != self._lastLives
                or health != self._lastHealth or w.getKeys().size() != self._lastKeys):
            self._lastScore = w.getScore()
            self._lastCoins = w.getCoins()
            self._lastLives = w.getLives()
            self._lastHealth = health
            self._lastKeys = w.getKeys().size()
            if self._host is not None:
                CN.callSerially(lambda: self._host.hudChanged(self))
        if not self._reported and (w.isComplete() or w.isGameOver()):
            self._reported = True
            if self._host is not None:
                CN.callSerially(lambda: self._host.finished(self))

    def onEvent(self, e):
        if e.getType() != WorldEvent.PICKUP:
            return
        what = e.getDetail()
        if what == "coin":
            # A rising pitch over a row of coins, as the genre expects.
            sfx.play("coin", 0.8, 1.0 + (self.getWorld().getCoins() % 8) * 0.06)
        elif what == "gem":
            sfx.play("gem")
        else:
            sfx.play("pickup")
