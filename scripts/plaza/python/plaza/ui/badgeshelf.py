"""A shelf of medals on a profile: one coin per badge, turning slowly in 3D,
gold when it is earned and pewter while it is still to win. A tap sets them
spinning, and on the person's own profile throws confetti over the lot.

The coins are a mesh built here -- a disc with a rim -- and each face is a
texture drawn with the ordinary ``Graphics`` API, so a badge is just an icon
and a colour. Where the platform has no GPU the same textures are shown flat,
so nobody sees an empty box."""
import math
import time

from java.com.codename1.components import Confetti
from java.com.codename1.gpu import (Camera, IndexBuffer, Light, Material, Matrix4, Mesh, PrimitiveType,
                                    RenderView, Renderer, VertexBuffer, VertexFormat)
from java.com.codename1.ui import CN, Container, Font, FontImage, Image, Label
from java.com.codename1.ui.layouts import BorderLayout, GridLayout

_TEXTURE = 256
_SEGMENTS = 48


def _i32(v):
    v = int(v) & 0xFFFFFFFF
    return v - 0x100000000 if v & 0x80000000 else v


def _now():
    return int(time.time() * 1000)


class Badge:
    """What a person can earn, and how."""

    def __init__(self, name, icon, color, earned):
        self.name = name
        self.icon = icon
        self.color = color
        self.earned = earned


def earned(posts, followers, following):
    """The badges a profile's counts earn."""
    return [
        Badge("First post", FontImage.MATERIAL_EDIT, 0xf59e0b, posts >= 1),
        Badge("Storyteller", FontImage.MATERIAL_AUTO_STORIES, 0xec4899, posts >= 5),
        Badge("Noticed", FontImage.MATERIAL_VISIBILITY, 0x3b82f6, followers >= 1),
        Badge("Rising", FontImage.MATERIAL_STAR, 0xa855f7, followers >= 5),
        Badge("Connector", FontImage.MATERIAL_HUB, 0x10b981, following >= 3),
    ]


def _darker(rgb):
    r = (rgb >> 16 & 0xff) * 7 // 10
    gr = (rgb >> 8 & 0xff) * 7 // 10
    b = (rgb & 0xff) * 7 // 10
    return r << 16 | gr << 8 | b


def _face(badge):
    """One face of a coin: a rim, a disc in the badge's colour (grey while
    locked) and its icon in white."""
    img = Image.createImage(_TEXTURE, _TEXTURE, 0)
    g = img.getGraphics()
    g.setAntiAliased(True)
    rim = 0xf6c453 if badge.earned else 0x9aa3ad
    disc = badge.color if badge.earned else 0x6b7280
    g.setColor(rim)
    g.fillArc(0, 0, _TEXTURE, _TEXTURE, 0, 360)
    g.setColor(_darker(rim))
    g.fillArc(14, 14, _TEXTURE - 28, _TEXTURE - 28, 0, 360)
    g.setColor(disc)
    g.fillArc(22, 22, _TEXTURE - 44, _TEXTURE - 44, 0, 360)
    # A sheen across the top half.
    g.setColor(0xffffff)
    g.setAlpha(46)
    g.fillArc(34, 30, _TEXTURE - 68, _TEXTURE // 2 - 20, 0, 180)
    g.setAlpha(255)
    icons = FontImage.getMaterialDesignFont().derive(_TEXTURE * 0.46, Font.STYLE_PLAIN)
    g.setFont(icons)
    g.setColor(0xffffff if badge.earned else 0xd1d5db)
    glyph = str(badge.icon)
    g.drawString(glyph, (_TEXTURE - icons.stringWidth(glyph)) // 2, (_TEXTURE - icons.getHeight()) // 2)
    return img


def _put(v, x, y, z, nx, ny, nz, u, w):
    v.extend((x, y, z, nx, ny, nz, u, w))


def coin(device, radius, thickness):
    """A coin facing +Z: two textured caps and a rim, as one mesh. The rim
    takes the texture's edge, which is the coin's rim colour."""
    h = thickness / 2.0
    capVerts = _SEGMENTS + 2
    rimVerts = (_SEGMENTS + 1) * 2
    total = capVerts * 2 + rimVerts
    v = []
    idx = []
    for side in range(2):
        z = h if side == 0 else -h
        nz = 1.0 if side == 0 else -1.0
        base = side * capVerts
        _put(v, 0.0, 0.0, z, 0.0, 0.0, nz, 0.5, 0.5)
        for s in range(_SEGMENTS + 1):
            a = math.pi * 2 * s / _SEGMENTS
            cx = math.cos(a)
            cy = math.sin(a)
            # The back mirrors u so its icon reads the right way round.
            u = 0.5 + (cx if side == 0 else -cx) * 0.5
            _put(v, cx * radius, cy * radius, z, 0.0, 0.0, nz, u, 0.5 - cy * 0.5)
        for s in range(_SEGMENTS):
            idx.append(base)
            idx.append(base + 1 + s if side == 0 else base + 2 + s)
            idx.append(base + 2 + s if side == 0 else base + 1 + s)
    rimBase = capVerts * 2
    for s in range(_SEGMENTS + 1):
        a = math.pi * 2 * s / _SEGMENTS
        cx = math.cos(a)
        cy = math.sin(a)
        _put(v, cx * radius, cy * radius, h, cx, cy, 0.0, 0.5, 0.01)
        _put(v, cx * radius, cy * radius, -h, cx, cy, 0.0, 0.5, 0.01)
    for s in range(_SEGMENTS):
        a = rimBase + s * 2
        idx.extend((a, a + 1, a + 2, a + 1, a + 3, a + 2))
    vb = device.createVertexBuffer(VertexFormat.POSITION_NORMAL_TEXCOORD, total)
    vb.setData(v)
    ib = device.createIndexBuffer(len(idx))
    ib.setData(idx)
    return Mesh(vb, ib, PrimitiveType.TRIANGLES)


class _Coins(Renderer):
    """Draws the coins."""

    def __init__(self, shelf):
        super().__init__()
        self._shelf = shelf
        self._camera = Camera()
        self._light = Light()
        self._coin = None
        self._materials = []
        self._born = _now()
        # The shelf's own colour, so the 3D view is not a box inside it.
        self._background = _i32(0xff000000 | shelf.getStyle().getBgColor())
        self._last = self._born

    def onInit(self, device):
        self._coin = coin(device, 0.5, 0.09)
        self._materials = []
        for face in self._shelf._faces:
            texture = device.createTexture(face)
            self._materials.append(Material(Material.Type.PHONG).setTexture(texture)
                                   .setColor(_i32(0xffffffff)).setShininess(48.0))
        self._camera.setPerspective(30.0, 0.1, 50.0).setPosition(0.0, 0.2, 5.7).setTarget(0.0, 0.0, 0.0)
        self._light.setDirection(-0.4, -0.6, -1.0).setColor(_i32(0xffffffff)).setAmbientColor(_i32(0xff5a5a66))

    def onResize(self, device, width, height):
        self._camera.setAspect(width / float(max(1, height)))
        device.setViewport(0, 0, width, height)

    def onFrame(self, device):
        now = _now()
        dt = min(0.1, (now - self._last) / 1000.0)
        self._last = now
        t = (now - self._born) / 1000.0
        shelf = self._shelf
        if now < shelf._spinUntil:
            shelf._extra += dt * 14.0 * (shelf._spinUntil - now) / 1600.0
        device.clear(self._background, True, True)
        device.setCamera(self._camera)
        device.setLight(self._light)
        n = len(self._materials)
        spacing = 1.12
        model = Matrix4.identity()
        tmp = Matrix4.identity()
        for i in range(n):
            badge = shelf._badges[i]
            x = (i - (n - 1) / 2.0) * spacing
            bob = math.sin(t * 1.6 + i) * 0.05
            # Earned coins turn and catch the light; locked ones only sway.
            if badge.earned:
                turn = math.sin(t * 0.9 + i * 0.7) * 0.6 + shelf._extra
            else:
                turn = math.sin(t * 0.6 + i) * 0.15 + shelf._extra
            Matrix4.multiply(Matrix4.translation(x, bob, 0.0), Matrix4.rotation(turn, 0.0, 1.0, 0.0), tmp)
            Matrix4.multiply(tmp, Matrix4.rotation(-0.12, 1.0, 0.0, 0.0), model)
            device.draw(self._coin, self._materials[i], model)

    def onDispose(self, device):
        pass


class BadgeShelf(Container):
    def __init__(self, badges, mine):
        super().__init__(BorderLayout())
        self.setUIID("PzBadgeShelf")
        self.setName("badges")
        self._badges = badges
        self._spinUntil = 0
        self._extra = 0.0
        self._faces = [_face(b) for b in badges]
        count = sum(1 for b in badges if b.earned)
        title = Label(str(count) + " of " + str(len(badges)) + " badges", "PzBadgeTitle")
        title.setShouldLocalize(False)
        self.add(BorderLayout.NORTH, title)
        view = RenderView(_Coins(self))
        if view.isSupported():
            view.setContinuous(True)
            view.setPreferredH(CN.convertToPixels(22.0))
            stage = view
        else:
            flat = Container(GridLayout(1, len(self._faces)))
            for face in self._faces:
                flat.add(Label(face.scaledWidth(CN.convertToPixels(12.0))))
            stage = flat
        self.add(BorderLayout.CENTER, stage)
        names = Container(GridLayout(1, len(badges)))
        for b in badges:
            name = Label(b.name, "PzBadgeName" if b.earned else "PzBadgeNameLocked")
            name.setShouldLocalize(False)
            names.add(name)
        self.add(BorderLayout.SOUTH, names)
        self.addPointerReleasedListener(lambda e: self._tapped(mine, count))

    def _tapped(self, mine, count):
        self._spinUntil = _now() + 1600
        CN.vibrate(15)
        if mine and count > 0 and self.getComponentForm() is not None:
            Confetti.burst(self.getComponentForm(), 80)
