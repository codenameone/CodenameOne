"""Ledge's look: the images ``tools/make-art.py`` draws, bound to the engine.

This is the only class that knows file names and atlas layouts, so a new
skin is a new set of PNGs (or a subclass of this). Every image is in art
pixels -- ``ART_SCALE`` per world pixel -- and the view scales it down."""
from java.com.codename1.gaming import SpriteSheet
from java.com.codename1.gaming.platformer import MovementState, Pickup, Projectile, Tile
from java.com.codename1.gaming.platformer.view import ActorAnimator, PlatformArt
from java.com.codename1.io import Log
from java.com.codename1.ui import CN, Image

# Loaded PNGs by name, shared by every LedgeArt; a missing file is remembered
# as None so it is looked for once.
_FILES = {}


def _ground(k):
    return k == Tile.SOLID or Tile.isSlope(k)


def _heroAnimator():
    HERO_IDLE = LedgeArt.HERO_IDLE
    HERO_RUN = LedgeArt.HERO_RUN
    run = [HERO_RUN, HERO_RUN + 1, HERO_RUN + 2, HERO_RUN + 3]
    a = ActorAnimator()
    a.set(MovementState.IDLE, 32, True, [HERO_IDLE, HERO_IDLE + 1])
    a.set(MovementState.WALKING, 7, True, run)
    a.set(MovementState.RUNNING, 4, True, run)
    a.set(MovementState.JUMPING, 1, False, [LedgeArt.HERO_JUMP])
    a.set(MovementState.FALLING, 1, False, [LedgeArt.HERO_FALL])
    a.set(MovementState.CROUCHING, 1, False, [LedgeArt.HERO_CROUCH])
    a.set(MovementState.CRAWLING, 10, True, [LedgeArt.HERO_CROUCH, HERO_IDLE])
    a.set(MovementState.WALL_CLINGING, 1, False, [LedgeArt.HERO_CLING])
    a.set(MovementState.DASHING, 1, False, [LedgeArt.HERO_DASH])
    a.set(MovementState.CLIMBING, 9, True, [LedgeArt.HERO_CLIMB, LedgeArt.HERO_CLIMB + 1])
    a.set(MovementState.JETPACKING, 1, False, [LedgeArt.HERO_JET])
    a.set(MovementState.GLIDING, 1, False, [LedgeArt.HERO_GLIDE])
    a.set(MovementState.SWIMMING, 12, True, [LedgeArt.HERO_SWIM, LedgeArt.HERO_FALL])
    a.set(MovementState.GRIPPING, 1, False, [LedgeArt.HERO_CLING])
    a.set(MovementState.PUSHING, 6, True, run)
    a.set(MovementState.HURT, 1, False, [LedgeArt.HERO_HURT])
    return a


def _enemyAnimator(kind, frames):
    a = ActorAnimator()
    if kind == "frog":
        a.set(MovementState.IDLE, 20, True, [0, 1])
        a.set(MovementState.WALKING, 20, True, [0, 1])
        a.set(MovementState.JUMPING, 1, False, [2])
        a.set(MovementState.FALLING, 1, False, [2])
        a.set(MovementState.HURT, 1, False, [1])
        return a
    walk = 4 if kind == "golem" else frames
    loop = []
    for i in range(walk):
        loop.append(i)
    if kind == "bat":
        speed = 5
    elif kind == "turret":
        speed = 10
    else:
        speed = 9
    a.set(MovementState.IDLE, speed * 2, True, loop)
    a.set(MovementState.WALKING, speed, True, loop)
    a.set(MovementState.RUNNING, max(3, speed // 2), True, loop)
    a.set(MovementState.JUMPING, speed, True, loop)
    a.set(MovementState.FALLING, speed, True, loop)
    a.set(MovementState.HURT, 1, False, [5 if kind == "golem" else 0])
    return a


class LedgeArt(PlatformArt):
    # Art pixels per world pixel: a 16 px tile is drawn from a 64 px cell.
    ART_SCALE = 4
    # The side of an atlas cell.
    CELL = 64

    HERO_IDLE = 0
    HERO_RUN = 2
    HERO_JUMP = 6
    HERO_FALL = 7
    HERO_CROUCH = 8
    HERO_CLIMB = 9
    HERO_HURT = 11
    HERO_DASH = 12
    HERO_CLING = 13
    HERO_GLIDE = 14
    HERO_JET = 15
    HERO_SWIM = 16
    # The hero's cheering frame, for the result screen.
    HERO_CHEER = 17

    def __init__(self, theme):
        """``theme``: meadow, cavern, foundry, sky or forge."""
        self._theme = theme
        self._cells = [None] * 32
        self._sheets = {}
        self._animators = {}
        self._platforms = {}
        atlas = LedgeArt.image("tiles_" + theme)
        cell = LedgeArt.CELL
        for i in range(len(self._cells)):
            x = (i % 8) * cell
            y = (i // 8) * cell
            if atlas is not None and y + cell <= atlas.getHeight():
                self._cells[i] = atlas.subImage(x, y, cell, cell, True)
        self._coin = SpriteSheet(LedgeArt.image("item_coin"), cell, cell)
        self._gem = SpriteSheet(LedgeArt.image("item_gem"), cell, cell)
        self._goal = SpriteSheet(LedgeArt.image("item_goal"), 96, 160)

    def cell(self, i):
        """One cell of the world's tile atlas, in the order tools/make-art.py
        lays it out: 0 to 15 solid ground by open sides, 16 to 21 slopes, 22
        to 25 ledges, then ladder, spikes and water. None when the atlas is
        missing."""
        return self._cells[i] if i >= 0 and i < len(self._cells) else None

    def getTheme(self):
        return self._theme

    @staticmethod
    def image(name):
        """Loads a PNG from the resources once; later calls share it. None if
        there is no such file."""
        if name in _FILES:
            return _FILES[name]
        img = None
        # CN, not Class: on ParparVM (iOS) Class.getResourceAsStream does not
        # read the application's bundled files and answers null.
        stream = CN.getResourceAsStream("/" + name + ".png")
        if stream is not None:
            try:
                img = Image.createImage(stream)
            except Exception as e:
                Log.e(e)
                img = None
            try:
                stream.close()
            except Exception:
                # nothing more to do
                pass
        else:
            Log.p("LedgeArt: no resource /" + name + ".png")
        _FILES[name] = img
        return img

    def tile(self, g, c, r):
        cells = self._cells
        k = g.get(c, r)
        if k == Tile.SOLID:
            mask = 0
            if not _ground(g.get(c, r - 1)):
                mask |= 1
            if not _ground(g.get(c + 1, r)):
                mask |= 2
            if g.get(c, r + 1) != Tile.SOLID and r + 1 < g.getRows():
                mask |= 4
            if not _ground(g.get(c - 1, r)):
                mask |= 8
            return cells[mask]
        if k == Tile.SLOPE_UP:
            return cells[16]
        if k == Tile.SLOPE_DOWN:
            return cells[17]
        if k == Tile.SLOPE_UP_LOW:
            return cells[18]
        if k == Tile.SLOPE_UP_HIGH:
            return cells[19]
        if k == Tile.SLOPE_DOWN_HIGH:
            return cells[20]
        if k == Tile.SLOPE_DOWN_LOW:
            return cells[21]
        if k == Tile.ONE_WAY:
            ends = (1 if g.get(c - 1, r) != Tile.ONE_WAY else 0) | (2 if g.get(c + 1, r) != Tile.ONE_WAY else 0)
            return cells[22 + ends]
        if k == Tile.LADDER:
            return cells[26]
        if k == Tile.HAZARD:
            return cells[27]
        if k == Tile.WATER:
            return cells[29 if g.get(c, r - 1) == Tile.WATER else 28]
        return None

    def sheet(self, actor):
        kind = actor.getKind()
        s = self._sheets.get(kind)
        if s is None:
            img = LedgeArt.image("hero" if kind == "hero" else "enemy_" + kind)
            if img is None:
                img = LedgeArt.image("enemy_slime")
            h = img.getHeight()
            s = SpriteSheet(img, h, h)
            self._sheets[kind] = s
        return s

    def animator(self, actor):
        kind = actor.getKind()
        a = self._animators.get(kind)
        if a is None:
            a = _heroAnimator() if kind == "hero" else _enemyAnimator(kind, self.sheet(actor).getFrameCount())
            self._animators[kind] = a
        return a

    def entity(self, e, tick):
        t = e.getType()
        phase = e.getPhase()
        if t == "coin":
            return self._coin.getFrame((tick // 5) % self._coin.getFrameCount())
        if t == "gem":
            return self._gem.getFrame((tick // 9) % self._gem.getFrameCount())
        if t == "heart" or t == "life" or t == "key":
            return LedgeArt.image("item_" + t)
        if t == "powerup":
            name = e.getName() if isinstance(e, Pickup) else None
            img = None if name is None else LedgeArt.image("item_power_" + name)
            return img if img is not None else LedgeArt.image("item_power_weapon")
        if t == "spring" or t == "checkpoint" or t == "lever" or t == "plate":
            return LedgeArt.image("item_" + t + str(min(1, phase)))
        if t == "door" or t == "gate":
            return LedgeArt.image("item_" + t) if phase == 0 else None
        if t == "crumble":
            return None if phase >= 3 else LedgeArt.image("item_crumble" + str(phase))
        if isinstance(e, Projectile):
            return LedgeArt.image("shot_orb" if t == "orb" else "shot_bolt")
        return None

    def platform(self, p):
        cell = LedgeArt.CELL
        w = max(cell, (p.getWidth() >> 16) * LedgeArt.ART_SCALE)
        h = max(8, (p.getHeight() >> 16) * LedgeArt.ART_SCALE)
        key = str(w) + "x" + str(h)
        img = self._platforms.get(key)
        if img is None:
            src = LedgeArt.image("platform_" + self._theme)
            img = Image.createImage(w, h, 0)
            g = img.getGraphics()
            g.setAntiAliased(True)
            sh = src.getHeight()
            cap = min(cell, w // 2)
            # a three-slice: the two ends at their own size, the middle stretched
            g.drawImage(src.subImage(0, 0, cap, sh, True), 0, 0, cap, h)
            g.drawImage(src.subImage(src.getWidth() - cap, 0, cap, sh, True), w - cap, 0, cap, h)
            if w > cap * 2:
                g.drawImage(src.subImage(cell, 0, cell, sh, True), cap, 0, w - cap * 2, h)
            self._platforms[key] = img
        return img

    def goal(self, width, height, tick):
        return self._goal.getFrame((tick // 7) % self._goal.getFrameCount())
