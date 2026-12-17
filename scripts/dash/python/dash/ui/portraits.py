"""The runners as the menus show them: a full figure mid-stride, a face in a
ring, and the crate a chest comes in. Drawn from flat panels in percent of
the image, each shaded on the side away from the light, and cached by size."""
from java.com.codename1.ui import Image

from dash.run import outfit as outfits
from dash.util import i32, jround

_cache = {}


def of(runnerId):
    return "runner-dash" if runnerId is None else runnerId


def mine():
    from dash.net import session
    p = session.user()
    return of(None if p is None else p.runner())


def figure(runnerId, h):
    key = "figure/" + str(runnerId) + "/" + str(h)
    img = _cache.get(key)
    if img is not None:
        return img
    o = outfits.of(runnerId, 0)
    w = h * 4 // 5
    img = Image.createImage(w, h, 0)
    g = img.getGraphics()
    g.setAntiAliased(True)
    cx = w // 2
    cy = h // 2
    r = h // 2
    while r > 0:
        g.setColor(o.trim)
        g.setAlpha(max(0, 22 - r * 40 // h))
        g.fillArc(cx - r, cy - r, r * 2, r * 2, 0, 360)
        r -= max(1, h // 40)
    g.setAlpha(140)
    g.setColor(o.trim)
    for i in range(4):
        y = h * (34 + i * 9) // 100
        length = w * (18 + (i * 7) % 15) // 100
        g.fillRoundRect(w * 2 // 100, y, length, max(2, h // 70), h // 70, h // 70)
    g.setAlpha(255)
    dim = 0.6
    _leg(g, o, w, h, dim, 40, 53, 29, 67, 15, 76)
    _arm(g, o, w, h, dim, 45, 31, 36, 41, 28, 49)
    _panel(g, o.suit, w, h, [35, 57, 46, 56, 46.5, 46, 54, 37, 52, 29, 51.5, 21, 47, 21,
                             41, 29, 38.5, 37, 37, 46], 0.78)
    _panel(g, o.shell, w, h, [35.5, 31, 40.5, 30, 40, 44, 35, 43], 0.7)
    _panel(g, o.trim, w, h, [35.5, 33, 36.5, 33, 36, 41, 35, 41], 1.0)
    _panel(g, o.shell, w, h, [48, 32, 53.5, 34.5, 52, 41, 47, 40], 0.7)
    _panel(g, o.trim, w, h, [51, 34.5, 52, 35, 50.5, 40.5, 49.5, 40.5], 1.0)
    _panel(g, o.trim, w, h, [37.5, 43.5, 47, 42.5, 47, 44, 37.5, 45], 1.0)
    _panel(g, o.shell, w, h, [34.5, 51, 46.5, 50, 47, 57, 35, 58], 0.7)
    _panel(g, o.trim, w, h, [34.5, 52, 46.5, 51, 46.5, 52.3, 34.5, 53.3], 1.0)
    helmet = _blend(o.shell, o.suit, 0.3)
    _panel(g, helmet, w, h, [47, 21, 46, 15, 47.5, 9, 52, 6.5, 57, 8, 59.5, 13, 58.5, 19, 53, 22.5], 0.72)
    _panel(g, _shade(o.shell, 0.8), w, h, [48.5, 12, 51.5, 11.5, 52, 17, 49, 17.5], 1.0)
    _panel(g, o.trim, w, h, [54.5, 10.5, 60, 11.5, 60, 16, 55, 16.5], 1.0)
    _panel(g, o.trim, w, h, [48.5, 7.5, 52, 5.8, 56.5, 7, 52, 7.3], 1.0)
    _panel(g, _shade(o.shell, 1.0), w, h, [41, 27.5, 46, 26.5, 47, 32, 42, 33], 0.7)
    _leg(g, o, w, h, 1.0, 41, 54, 56, 66, 52, 85)
    _arm(g, o, w, h, 1.0, 46, 31, 57, 41, 66, 32)
    _cache[key] = img
    return img


def face(runnerId, size):
    key = "face/" + str(runnerId) + "/" + str(size)
    img = _cache.get(key)
    if img is not None:
        return img
    o = outfits.of(runnerId, 0)
    img = Image.createImage(size, size, 0)
    g = img.getGraphics()
    g.setAntiAliased(True)
    g.setColor(o.trim)
    g.fillArc(0, 0, size - 1, size - 1, 0, 360)
    g.fillRadialGradient(0x2a2f55, 0x0d1022, 2, 2, size - 5, size - 5)
    _panel(g, o.suit, size, size, [14, 100, 22, 84, 40, 78, 60, 78, 78, 84, 86, 100], 0.75)
    _panel(g, o.shell, size, size, [16, 92, 24, 82, 38, 80, 34, 92], 0.7)
    _panel(g, o.shell, size, size, [84, 92, 76, 82, 62, 80, 66, 92], 0.7)
    _panel(g, _blend(o.shell, o.suit, 0.3), size, size, [38, 80, 26, 66, 24, 44, 33, 26, 50, 20,
                                                          67, 26, 76, 44, 74, 66, 62, 80], 0.72)
    _panel(g, o.trim, size, size, [27, 46, 50, 42, 73, 46, 72, 58, 50, 62, 28, 58], 1.0)
    _panel(g, o.trim, size, size, [47, 21, 53, 21, 52, 34, 48, 34], 1.0)
    g.setAlpha(255)
    _cache[key] = img
    return img


def crate(size, rare):
    """The chest a reward comes in; gold when it is a rare one."""
    key = "crate/" + str(size) + "/" + str(rare)
    img = _cache.get(key)
    if img is not None:
        return img
    w = size
    h = size * 4 // 5
    glow = 0xffc35a if rare else 0x35e8ff
    img = Image.createImage(w, h, 0)
    g = img.getGraphics()
    g.setAntiAliased(True)
    arc = w // 5
    g.setColor(glow)
    g.setAlpha(60)
    g.fillRoundRect(0, 0, w, h, arc, arc)
    g.setAlpha(255)
    g.fillLinearGradient(0x3a4166, 0x161a30, 3, 3, w - 6, h - 6, False)
    g.setColor(0x161a30)
    g.drawRoundRect(3, 3, w - 7, h - 7, arc, arc)
    g.setColor(glow)
    seam = h * 38 // 100
    g.fillRect(4, seam, w - 8, max(2, h // 22))
    cw = w // 4
    g.fillRoundRect((w - cw) // 2, seam - h // 12, cw, h // 6, h // 12, h // 12)
    cy = h * 68 // 100
    ch = h // 7
    xs = [w // 2 - ch, w // 2, w // 2 - ch, w // 2 - ch // 2, w // 2 + ch // 2, w // 2 - ch // 2]
    ys = [cy - ch, cy, cy + ch, cy + ch, cy, cy - ch]
    g.setAlpha(200)
    g.fillPolygon(xs, ys, len(xs))
    g.setAlpha(255)
    g.setColor(0xffffff)
    g.setAlpha(50)
    g.fillRoundRect(6, 6, w - 12, h // 6, arc // 2, arc // 2)
    g.setAlpha(255)
    _cache[key] = img
    return img


def _leg(g, o, w, h, dim, hx, hy, kx, ky, ax, ay):
    suit = _shade(o.suit, dim)
    _seg(g, suit, w, h, hx, hy, kx, ky, 9.0, 6.0)
    _seg(g, _shade(o.trim, dim), w, h, hx + (kx - hx) * 0.15, hy + (ky - hy) * 0.15 - 1.5,
         hx + (kx - hx) * 0.7, hy + (ky - hy) * 0.7 - 1.5, 1.2, 1.0)
    _seg(g, suit, w, h, kx, ky, ax, ay, 6.0, 3.8)
    _seg(g, _shade(o.shell, dim), w, h, kx + (ax - kx) * 0.15, ky + (ay - ky) * 0.15,
         kx + (ax - kx) * 0.7, ky + (ay - ky) * 0.7, 3.4, 2.4)
    _seg(g, _shade(o.shell, dim), w, h, kx - (ax - kx) * 0.08, ky - (ay - ky) * 0.08,
         kx + (ax - kx) * 0.08, ky + (ay - ky) * 0.08, 7.0, 7.0)
    kicks = _shade(_blend(o.shell, 0xffffff, 0.8), dim)
    _panel(g, kicks, w, h, [ax - 3, ay - 2.5, ax + 1.5, ay - 3, ax + 10, ay + 0.5, ax + 11, ay + 3,
                            ax - 3.5, ay + 3], 0.8)
    _panel(g, _shade(o.trim, dim), w, h, [ax - 3.5, ay + 3, ax + 11.5, ay + 3, ax + 11, ay + 4.6,
                                          ax - 3.5, ay + 4.6], 1.0)


def _arm(g, o, w, h, dim, sx, sy, ex, ey, fx, fy):
    shell = _shade(o.shell, dim)
    _seg(g, _shade(o.suit, dim), w, h, sx, sy, ex, ey, 5.5, 4.2)
    _seg(g, shell, w, h, ex, ey, fx, fy, 4.6, 3.4)
    _seg(g, _shade(o.trim, dim), w, h, ex + (fx - ex) * 0.4, ey + (fy - ey) * 0.4,
         ex + (fx - ex) * 0.5, ey + (fy - ey) * 0.5, 4.9, 4.7)
    _seg(g, shell, w, h, ex - (fx - ex) * 0.1, ey - (fy - ey) * 0.1, ex + (fx - ex) * 0.1,
         ey + (fy - ey) * 0.1, 5.2, 5.2)
    _seg(g, shell, w, h, fx - (fx - ex) * 0.05, fy - (fy - ey) * 0.05, fx + (fx - ex) * 0.3,
         fy + (fy - ey) * 0.3, 4.4, 3.6)


def _seg(g, color, w, h, x1, y1, x2, y2, t1, t2):
    """A limb: a quad from (x1, y1) to (x2, y2), ``t1`` thick at one end and
    ``t2`` at the other, in percent."""
    ax = w * x1 / 100.0
    ay = h * y1 / 100.0
    bx = w * x2 / 100.0
    by = h * y2 / 100.0
    dx = bx - ax
    dy = by - ay
    length = (dx * dx + dy * dy) ** 0.5
    if length < 0.5:
        length = 0.5
    nx = -dy / length * h / (2.0 * w)
    ny = dx / length / 2.0
    _panel(g, color, w, h, [x1 + nx * t1, y1 + ny * t1, x2 + nx * t2, y2 + ny * t2, x2 - nx * t2, y2 - ny * t2,
                            x1 - nx * t1, y1 - ny * t1], 0.72)


def _panel(g, color, w, h, pts, k):
    n = len(pts) // 2
    xs = []
    ys = []
    cx = 0.0
    cy = 0.0
    for i in range(n):
        xs.append(jround(w * pts[i * 2] / 100.0))
        ys.append(jround(h * pts[i * 2 + 1] / 100.0))
        cx += xs[i]
        cy += ys[i]
    cx /= n
    cy /= n
    g.setColor(color)
    g.fillPolygon(xs, ys, n)
    if k >= 1:
        return
    g.setColor(_shade(color, k))
    for i in range(n):
        j = (i + 1) % n
        mx = (xs[i] + xs[j]) / 2.0 - cx
        my = (ys[i] + ys[j]) / 2.0 - cy
        if mx * 0.6 - my * 0.8 < 0:
            g.fillTriangle(jround(cx), jround(cy), xs[i], ys[i], xs[j], ys[j])


def _blend(a, b, k):
    r = int(((a >> 16) & 0xff) * (1 - k) + ((b >> 16) & 0xff) * k)
    gr = int(((a >> 8) & 0xff) * (1 - k) + ((b >> 8) & 0xff) * k)
    bl = int((a & 0xff) * (1 - k) + (b & 0xff) * k)
    return (r << 16) | (gr << 8) | bl


def _shade(argb, k):
    r = int(((argb >> 16) & 0xff) * k)
    gr = int(((argb >> 8) & 0xff) * k)
    b = int((argb & 0xff) * k)
    return (r << 16) | (gr << 8) | b
