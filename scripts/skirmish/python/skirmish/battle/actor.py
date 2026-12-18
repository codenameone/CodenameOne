"""One unit on the 3D field: its animated model, the team ring under its feet
and its health bar. It is told where the rules put the unit each tick and
what happened to it (an attack, a hit, a death), and chooses the clip to play
from that -- it never decides anything about the match."""
import math

from java.com.codename1.gaming import Model, Sprite
from java.com.codename1.gpu import Material, RenderState

from skirmish.battle import art
from skirmish.battle.models import WHITE
from skirmish.util import i32

_CHEER = "Cheer"
_BIG = 3.4e38


def bounds(m):
    """The axis-aligned bounds of the model's rest pose:
    ``minX, minY, minZ, maxX, maxY, maxZ``."""
    b = [_BIG, _BIG, _BIG, -_BIG, -_BIG, -_BIG]
    parts = m.getParts()
    for p in range(len(parts)):
        if not parts[p].isVisible():
            continue
        # The buffer's own stride: a device that skins on the GPU keeps the
        # bind pose in a wider format, so a fixed stride of eight reads
        # normals and weights as positions.
        vb = parts[p].getMesh().getVertices()
        stride = vb.getFormat().getFloatsPerVertex()
        d = vb.getData()
        n = len(d)
        i = 0
        while i + 2 < n:
            for k in range(3):
                v = d[i + k]
                if v < b[k]:
                    b[k] = v
                if v > b[k + 3]:
                    b[k + 3] = v
            i += stride
    if b[0] > b[3]:
        return [-0.5, 0.0, -0.5, 0.5, 1.0, 0.5]
    return b


def ringModel(quad, disc, mine, radius):
    m = (Material(Material.Type.UNLIT).setTexture(disc).setColor(i32(0xc04fa3ff if mine else 0xc0ff5a4f))
         .setRenderState(RenderState.transparent()))
    ring = Model(quad, m)
    ring.setRotation(-90.0, 0.0, 0.0)
    ring.setScale(radius * 2.0)
    return ring


class Actor:
    def __init__(self, u, mine, model, look, ring, footprint):
        self.id = u.id()
        self.model = model
        self.ring = ring
        self.look = look
        self.mine = mine
        card = u.card()
        self.structure = card.isStructure()
        b = bounds(model)
        w = max(b[3] - b[0], b[5] - b[2])
        h = b[4] - b[1]
        if self.structure:
            self.scale = footprint / max(0.01, w)
        else:
            self.scale = (1.2 if look is None else look.size) / max(0.01, h)
        self.height = h * self.scale
        model.setScale(self.scale)
        if look is not None and look.tint != WHITE:
            model.setTint(look.tint)
        first = self._clip(self._idle())
        if u.isDeploying() and self._clip("Skeletons_Awaken_Floor") is not None:
            first = "Skeletons_Awaken_Floor"
        if not self.structure and first is not None:
            model.play(first, not u.isDeploying())
        self.barBack = Sprite(art.pixel())
        self.barBack.setColor(i32(0xe0101418))
        self.barBack.setAnchor(0.0, 0.5)
        self.bar = Sprite(art.pixel())
        self.bar.setColor(i32(0xff4fa3ff if mine else 0xffff5a4f))
        self.bar.setAnchor(0.0, 0.5)
        self.yaw = 180.0 if mine else 0.0
        self.fromX = 0.0
        self.fromZ = 0.0
        self.toX = 0.0
        self.toZ = 0.0
        self.x = 0.0
        self.z = 0.0
        self.attackLeft = 0.0
        self.flash = 0.0
        self.dying = -1.0
        self.bob = 0.0
        self.seen = 0
        self.placed = False

    def moveTo(self, wx, wz):
        """A new tick: the unit now stands at ``(wx, wz)`` in world units."""
        if not self.placed:
            self.fromX = self.toX = self.x = wx
            self.fromZ = self.toZ = self.z = wz
            self.placed = True
            return
        self.fromX = self.toX
        self.fromZ = self.toZ
        self.toX = wx
        self.toZ = wz

    def attacked(self, tx, tz):
        """The rules say this unit just struck toward ``(tx, tz)``."""
        self._face(tx - self.toX, tz - self.toZ)
        look = self.look
        if look is not None and self._clip(look.attack) is not None and not self.structure:
            self.model.crossFade(look.attack, 0.06, False)
            self.attackLeft = self.model.getScene().findAnimation(look.attack).getDuration() * 0.9

    def hit(self):
        self.flash = 0.12
        self.model.setTint(i32(0xffff8080))

    def die(self):
        self.dying = 0.0
        self.barBack.setVisible(False)
        self.bar.setVisible(False)
        self.ring.setVisible(False)
        death = self._clip("Death_A" if self.look is None else self.look.death)
        if not self.structure and death is not None:
            self.model.crossFade(death, 0.08, False)

    def cheer(self):
        if not self.structure and self.dying < 0.0 and self._clip(_CHEER) is not None:
            self.model.crossFade(_CHEER, 0.2, True)
            self.attackLeft = 1e6

    def _idle(self):
        return "Idle" if self.look is None else self.look.idle

    def _clip(self, name):
        """``name`` when the model has that clip, else None: an uploaded
        model has only the clips its author mapped, and may lack a cheer or a
        death."""
        if name is not None and self.model.getScene().findAnimation(name) is not None:
            return name
        return None

    def _face(self, dx, dz):
        if dx * dx + dz * dz > 1e-6:
            self.yaw = math.degrees(math.atan2(dx, dz))

    def frame(self, u, alpha, dt):
        """Places everything for a frame ``alpha`` of the way through the
        tick."""
        model = self.model
        look = self.look
        if self.dying < 0.0:
            nx = self.fromX + (self.toX - self.fromX) * alpha
            nz = self.fromZ + (self.toZ - self.fromZ) * alpha
            moving = abs(self.toX - self.fromX) + abs(self.toZ - self.fromZ) > 0.002
            if moving and self.attackLeft <= 0.0:
                self._face(self.toX - self.fromX, self.toZ - self.fromZ)
            self.x = nx
            self.z = nz
            if not self.structure and u is not None and not u.isDeploying():
                if self.attackLeft > 0.0:
                    self.attackLeft -= dt
                else:
                    c = self._clip(("Running_A" if look is None else look.run) if moving else self._idle())
                    if c is not None:
                        model.crossFade(c, 0.15, True)
                    model.setSpeed(0.6 + u.card().speed() / 60.0 if moving else 1.0)
        else:
            self.dying += dt
        if self.flash > 0.0:
            self.flash -= dt
            if self.flash <= 0.0:
                model.setTint(look.tint if look is not None else WHITE)
        y = 0.0
        if look is not None and look.hover > 0.0:
            self.bob += dt
            y = look.hover + 0.15 * math.sin(self.bob * 3.0 + self.id)
        if self.dying > 0.9:
            y -= (self.dying - 0.9) * 1.2  # sink into the ground
        model.setPosition(self.x, y, self.z)
        model.setRotation(0.0, self.yaw, 0.0)
        model.update(dt)
        self.ring.setPosition(self.x, 0.02, self.z)
        if u is not None and self.dying < 0.0:
            hurt = u.hp() < u.maxHp() or self.structure
            self.barBack.setVisible(hurt)
            self.bar.setVisible(hurt)
            if hurt:
                bw = 2.2 if self.structure else 1.0
                bh = 0.22 if self.structure else 0.14
                top = y + self.height + 0.35
                self.barBack.setSize(bw + 0.08, bh + 0.08)
                self.barBack.setPosition(self.x - bw / 2.0 - 0.04, top, self.z)
                self.bar.setSize(max(0.02, bw * u.hp() / max(1, u.maxHp())), bh)
                self.bar.setPosition(self.x - bw / 2.0, top, self.z + 0.01)

    def gone(self):
        return self.dying > 2.2
