"""The signs along a city run: a green street sign over the track where each
street begins, and a lit column with a board for each landmark passed.
Only the signs near the runner are drawn."""
from java.com.codename1.gaming import Model
from java.com.codename1.gpu import Material, Texture
from java.com.codename1.ui import Font, Image
from java.com.codenameone.examples.dash.rules import CityRoute

from dash.util import i32

_SHOW = 260.0
_TEX_W = 1024
_TEX_H = 256


class Signage:
    def __init__(self, d, route, cube, quad, post, half):
        self._models = []
        self._spans = []
        for s in route.signs():
            z = -s.metres
            first = len(self._models)
            if s.kind < 0:
                self._street(d, s.text, cube, quad, post, half, z)
            else:
                self._landmark(d, s, cube, quad, half, z)
            self._spans.append((first, len(self._models), s.metres))

    def models(self):
        return self._models

    def update(self, meZ):
        for first, end, metres in self._spans:
            on = meZ - 15.0 < metres < meZ + _SHOW
            for m in range(first, end):
                self._models[m].setVisible(on)

    def _street(self, d, name, cube, quad, post, half, z):
        frame = Material(Material.Type.PHONG).setColor(i32(0xff3a4152)).setShininess(60.0)
        self._models.append(_model(post, frame, -half - 0.5, 2.3, z, 1.0, 1.0, 1.0))
        self._models.append(_model(post, frame, half + 0.5, 2.3, z, 1.0, 1.0, 1.0))
        w = half * 2.0 + 0.6
        self._models.append(_model(cube, frame, 0.0, 4.75, z + 0.06, w + 0.25, 1.45, 0.1))
        t = _text(d, name, None, 0xff0f6b45, 0xffffffff)
        self._models.append(_model(quad, Material(Material.Type.UNLIT).setTexture(t), 0.0, 4.75, z + 0.12,
                                   w, 1.25, 1.0))

    def _landmark(self, d, s, cube, quad, half, z):
        c = color(s.kind)
        x = half + 4.2
        column = Material(Material.Type.UNLIT).setColor(i32(c))
        base = Material(Material.Type.PHONG).setColor(i32(0xff262b38)).setShininess(40.0)
        self._models.append(_model(cube, base, x, 0.4, z, 1.4, 0.8, 1.4))
        self._models.append(_model(cube, column, x, 4.0, z - 0.4, 0.35, 7.0, 0.35))
        self._models.append(_model(cube, base, x - 1.6, 6.4, z + 0.05, 6.1, 1.95, 0.12))
        t = _text(d, s.text, label(s.kind), 0xff141828, c)
        self._models.append(_model(quad, Material(Material.Type.UNLIT).setTexture(t), x - 1.6, 6.4, z + 0.13,
                                   5.9, 1.8 * 0.82, 1.0))


def _model(mesh, mat, x, y, z, sx, sy, sz):
    m = Model(mesh, mat)
    m.setScale(sx, sy, sz)
    m.setPosition(x, y, z)
    return m


_LABELS = {CityRoute.WORSHIP: "PLACE OF WORSHIP", CityRoute.MUSEUM: "MUSEUM", CityRoute.PARK: "PARK",
           CityRoute.STATION: "STATION", CityRoute.MONUMENT: "HISTORIC SITE"}
_COLORS = {CityRoute.WORSHIP: 0xffb38cff, CityRoute.MUSEUM: 0xffffc93a, CityRoute.PARK: 0xff5be37a,
           CityRoute.STATION: 0xff35e8ff, CityRoute.MONUMENT: 0xffff8a5a}


def label(kind):
    return _LABELS.get(kind, "LANDMARK")


def color(kind):
    return _COLORS.get(kind, 0xffd4ff3a)


def _text(d, title, kicker, bg, accent):
    img = Image.createImage(_TEX_W, _TEX_H, 0)
    g = img.getGraphics()
    g.setAntiAliased(True)
    g.setAntiAliasedText(True)
    g.setColor(i32(bg))
    g.fillRoundRect(0, 0, _TEX_W, _TEX_H, 56, 56)
    g.setColor(i32(0xffffffff if kicker is None else accent))
    for i in range(5):
        g.drawRoundRect(6 + i, 6 + i, _TEX_W - 13 - 2 * i, _TEX_H - 13 - 2 * i, 44 - 2 * i, 44 - 2 * i)
    top = 26
    if kicker is not None:
        k = _font(40)
        g.setFont(k)
        g.setColor(i32(accent))
        g.drawString(kicker, 48, top)
        top += k.getHeight()
    size = 128 if kicker is None else 92
    f = _font(size)
    while f.stringWidth(title) > _TEX_W - 88 and size > 44:
        size -= 4
        f = _font(size)
    g.setFont(f)
    g.setColor(i32(0xffffffff if kicker is None else 0xfff2f4ff))
    if kicker is None:
        y = (_TEX_H - f.getHeight()) // 2
        x = (_TEX_W - f.stringWidth(title)) // 2
    else:
        y = top + (_TEX_H - top - f.getHeight()) // 2 - 2
        x = 48
    g.drawString(title, x, y)
    t = d.createTexture(_TEX_W, _TEX_H, img.getRGB())
    t.setFilter(Texture.Filter.LINEAR)
    return t


def _font(px):
    return Font.createTrueTypeFont("native:MainBold", "native:MainBold").derive(float(px), Font.STYLE_BOLD)
