"""Paints every texture the table uses: card faces and backs, the felt, the
venue's wall and floor, and the characters' tokens.

All of it is drawn with ``Graphics`` into mutable images, which keeps the
template free of binary art and lets a card back or a venue be a few lines
of code. The view uploads each image once as a texture. The style is quiet
on purpose: clean type, flat shapes with one soft light, gold only where the
eye should go."""
import math

from java.com.codename1.ui import Image
from java.java.util import Random

from tells.play import art, meshes
from tells.play.art import signed

# Card texture size; a card is 5:7.
CARD_W = 200
CARD_H = 280
# Portrait texture size.
AVATAR = 256
_RANKS = ["2", "3", "4", "5", "6", "7", "8", "9", "10", "J", "Q", "K", "A"]
_RED = 0xd23b42
_BLACK = 0x16181d


def _smooth(img):
    g = img.getGraphics()
    g.setAntiAliased(True)
    g.setAntiAliasedText(True)
    return g


def _idiv(a, b):
    """Java's int division, which truncates toward zero."""
    q = abs(a) // abs(b)
    return q if (a < 0) == (b < 0) else -q


def _round(v):
    """Java's Math.round."""
    return int(math.floor(v + 0.5))


# ---- cards ---------------------------------------------------------------

def face(c):
    """The face of a card: index top left and bottom right, one large pip
    (or the court letter) in the middle. Nothing else."""
    img = Image.createImage(CARD_W, CARD_H, 0)
    g = _smooth(img)
    g.setColor(0xfbfbf9)
    g.fillRoundRect(0, 0, CARD_W, CARD_H, 30, 30)
    g.setColor(0xdcdcd6)
    g.drawRoundRect(1, 1, CARD_W - 3, CARD_H - 3, 28, 28)
    color = _RED if c.isRed() else _BLACK
    r = _RANKS[c.rank() - 2]
    idx = art.titlePx(46.0)
    g.setColor(color)
    g.setFont(idx)
    rx = 16 + (34 - idx.stringWidth(r)) // 2 if idx.stringWidth(r) <= 34 else 16 + _idiv(34 - idx.stringWidth(r), 2)
    g.drawString(r, max(10, rx), 12)
    suit(g, c.suit(), 17, 14 + idx.getHeight(), 32, color)
    # The bottom-right index, for a fanned hand.
    wide = max(34, idx.stringWidth(r))
    g.drawString(r, CARD_W - 16 - wide + (wide - idx.stringWidth(r)) // 2, CARD_H - 12 - idx.getHeight() - 36)
    suit(g, c.suit(), CARD_W - 17 - 32, CARD_H - 14 - 32, 32, color)
    if 11 <= c.rank() <= 13:
        # A court card: its letter in a fine gold frame.
        fx = 52
        fy = 62
        fw = CARD_W - 104
        fh = CARD_H - 124
        g.setColor(0xfbeeee if c.isRed() else 0xeff0f3)
        g.fillRoundRect(fx, fy, fw, fh, 14, 14)
        g.setColor(0xc9a65a)
        g.drawRoundRect(fx, fy, fw, fh, 14, 14)
        g.drawRoundRect(fx + 4, fy + 4, fw - 8, fh - 8, 10, 10)
        big = art.titlePx(84.0)
        g.setFont(big)
        g.setColor(color)
        g.drawString(r, fx + _idiv(fw - big.stringWidth(r), 2), fy + _idiv(fh - big.getHeight(), 2) - 12)
        suit(g, c.suit(), CARD_W // 2 - 14, fy + fh - 44, 28, color)
    else:
        s = 96 if c.rank() == 14 else 76
        suit(g, c.suit(), (CARD_W - s) // 2, (CARD_H - s) // 2, s, color)
    return img


def suit(g, which, x, y, size, color):
    """A suit symbol in a ``size`` box at (x, y), drawn from shapes so no
    font has to carry it."""
    g.setColor(color)
    s = size
    if which == 0:
        g.fillArc(x + s * 29 // 100, y, s * 42 // 100, s * 42 // 100, 0, 360)
        g.fillArc(x + s * 3 // 100, y + s * 33 // 100, s * 42 // 100, s * 42 // 100, 0, 360)
        g.fillArc(x + s * 55 // 100, y + s * 33 // 100, s * 42 // 100, s * 42 // 100, 0, 360)
        g.fillTriangle(x + s // 2, y + s * 40 // 100, x + s * 34 // 100, y + s, x + s * 66 // 100, y + s)
    elif which == 1:
        g.fillPolygon([x + s // 2, x + s * 88 // 100, x + s // 2, x + s * 12 // 100],
                      [y, y + s // 2, y + s, y + s // 2], 4)
    elif which == 2:
        g.fillArc(x, y + s * 4 // 100, s * 54 // 100, s * 54 // 100, 0, 360)
        g.fillArc(x + s * 46 // 100, y + s * 4 // 100, s * 54 // 100, s * 54 // 100, 0, 360)
        g.fillTriangle(x + s * 2 // 100, y + s * 40 // 100, x + s * 98 // 100, y + s * 40 // 100,
                       x + s // 2, y + s)
    else:
        g.fillArc(x, y + s * 38 // 100, s * 54 // 100, s * 46 // 100, 0, 360)
        g.fillArc(x + s * 46 // 100, y + s * 38 // 100, s * 54 // 100, s * 46 // 100, 0, 360)
        g.fillTriangle(x + s * 2 // 100, y + s * 60 // 100, x + s * 98 // 100, y + s * 60 // 100,
                       x + s // 2, y)
        g.fillTriangle(x + s // 2, y + s * 62 // 100, x + s * 32 // 100, y + s, x + s * 68 // 100, y + s)


def back(style):
    """The back of a card, in one of the shop's styles: a deep ground, a fine
    pattern and a thin inset border, like a good deck."""
    s = "back-red" if style is None else style
    if s == "back-midnight":
        ground, ground2, ink, pattern = 0x101a33, 0x1b2a4d, 0x8ea6d6, 0
    elif s == "back-doily":
        ground, ground2, ink, pattern = 0xf2efe8, 0xffffff, 0xa8894a, 1
    elif s == "back-leopard":
        ground, ground2, ink, pattern = 0x17130d, 0x2a2116, 0xc9a65a, 2
    elif s == "back-neon":
        ground, ground2, ink, pattern = 0x07090d, 0x111722, 0x3ee6d8, 3
    elif s == "back-gold":
        ground, ground2, ink, pattern = 0x0e0d0b, 0x1d1a14, 0xd6b46a, 1
    else:
        ground, ground2, ink, pattern = 0x5a1620, 0x7a2230, 0xe6b9a6, 0
    img = Image.createImage(CARD_W, CARD_H, 0)
    g = _smooth(img)
    g.setColor(0xfbfbf9)
    g.fillRoundRect(0, 0, CARD_W, CARD_H, 30, 30)
    m = 10
    g.setColor(ground)
    g.fillRoundRect(m, m, CARD_W - m * 2, CARD_H - m * 2, 20, 20)
    g.fillRadialGradient(ground2, ground, m, m + 20, CARD_W - m * 2, CARD_H - m * 2 - 40)
    g.setColor(ink)
    # Coarse and soft on purpose: a texture has no mipmaps here, and a fine
    # 1 px pattern shimmers once the card is small on the felt.
    g.setAlpha(64)
    x0 = m + 8
    y0 = m + 8
    w = CARD_W - (m + 8) * 2
    h = CARD_H - (m + 8) * 2
    g.setClip(x0, y0, w, h)
    if pattern == 0:
        # A fine diamond lattice.
        for k in range(-h, w + h, 26):
            g.drawLine(x0 + k, y0, x0 + k + h, y0 + h)
            g.drawLine(x0 + k + 1, y0, x0 + k + h + 1, y0 + h)
            g.drawLine(x0 + k, y0 + h, x0 + k + h, y0)
            g.drawLine(x0 + k + 1, y0 + h, x0 + k + h + 1, y0)
    elif pattern == 1:
        # Concentric rays from the middle: a sunburst.
        cx = CARD_W // 2
        cy = CARD_H // 2
        for a in range(0, 360, 12):
            r = math.radians(a)
            ex = int(math.cos(r) * 200)
            ey = int(math.sin(r) * 200)
            g.drawLine(cx, cy, cx + ex, cy + ey)
            g.drawLine(cx + 1, cy, cx + ex + 1, cy + ey)
    elif pattern == 2:
        # Scattered rosettes.
        for i in range(46):
            px = x0 + (i * 37) % w
            py = y0 + (i * 53) % h
            d = 8 + (i * 7) % 8
            g.drawArc(px, py, d, d * 3 // 4, 20, 300)
            g.fillArc(px + d // 3, py + d // 4, d // 3, d // 4, 0, 360)
    else:
        # A grid in light.
        for k in range(0, w, 30):
            g.drawLine(x0 + k, y0, x0 + k, y0 + h)
            g.drawLine(x0 + k + 1, y0, x0 + k + 1, y0 + h)
        for k in range(0, h, 30):
            g.drawLine(x0, y0 + k, x0 + w, y0 + k)
            g.drawLine(x0 + 1, y0 + k, x0 + w + 1, y0 + k)
    g.setClip(0, 0, CARD_W, CARD_H)
    g.setAlpha(255)
    g.drawRoundRect(x0 - 2, y0 - 2, w + 3, h + 3, 14, 14)
    # The monogram in the middle.
    d = 64
    g.setColor(ground)
    g.fillArc((CARD_W - d) // 2, (CARD_H - d) // 2, d, d, 0, 360)
    g.setColor(ink)
    g.drawArc((CARD_W - d) // 2, (CARD_H - d) // 2, d, d, 0, 360)
    f = art.titlePx(30.0)
    g.setFont(f)
    g.drawString("T", _idiv(CARD_W - f.stringWidth("T"), 2), _idiv(CARD_H - f.getHeight(), 2))
    return img


# ---- chips ---------------------------------------------------------------

def chip(color):
    """A chip face: the body colour, six edge inserts in white, a fine inlay
    ring and a lighter centre, like a weighted clay casino chip."""
    n = 128
    img = Image.createImage(n, n, signed(0xff000000 | color))
    g = _smooth(img)
    g.setColor(color)
    g.fillRect(0, 0, n, n)
    g.setColor(0xf2efe8)
    for i in range(6):
        a = i * 60 - 12
        g.fillArc(2, 2, n - 4, n - 4, a, 24)
    g.setColor(color)
    g.fillArc(16, 16, n - 32, n - 32, 0, 360)
    g.setColor(brighten(color, 40))
    g.drawArc(22, 22, n - 44, n - 44, 0, 360)
    g.setColor(brighten(color, 18))
    g.fillArc(30, 30, n - 60, n - 60, 0, 360)
    return img


def dealer():
    """The dealer button: an ivory puck with a black "D"."""
    n = 128
    img = Image.createImage(n, n, signed(0xfff3f0e8))
    g = _smooth(img)
    g.setColor(0xc9c3b6)
    g.drawArc(10, 10, n - 20, n - 20, 0, 360)
    f = art.titlePx(64.0)
    g.setFont(f)
    g.setColor(_BLACK)
    g.drawString("D", _idiv(n - f.stringWidth("D"), 2), _idiv(n - f.getHeight(), 2))
    return img


# ---- the room ------------------------------------------------------------

def felt(v, w, h):
    """The table top: an oval of felt lit from above, a fine gold betting
    line, and a padded leather rail. Outside the oval is transparent."""
    cloth = v.felt & 0xffffff
    img = Image.createImage(w, h, signed(0xff000000 | cloth))
    g = _smooth(img)
    # The cloth is lit by the scene now; the gradient only keeps the middle
    # a touch warmer than the edges, as a lamp overhead does.
    g.fillRadialGradient(brighten(cloth, 14), darken(cloth, 22), -(w // 6), -(h // 6), w * 4 // 3, h * 4 // 3)
    # Nap: a fine scatter of lighter and darker fibres, so the cloth reads as
    # cloth up close instead of a plastic sheet.
    r = Random(7)
    light = brighten(cloth, 22)
    dark = darken(cloth, 26)
    for i in range(w * h // 6):
        g.setColor(light if r.nextBoolean() else dark)
        g.setAlpha(18 + r.nextInt(20))
        g.fillRect(r.nextInt(w), r.nextInt(h), 1 + r.nextInt(2), 1)
    # The betting line: a thin gold racetrack inside the rail.
    g.setColor(0xd6b46a)
    g.setAlpha(150)
    steps = 180
    px = 0
    py = 0
    for i in range(steps + 1):
        p = meshes.outline(w * 0.37, h * 0.37, 2 * math.pi * i / steps, 0)
        x = _round(w / 2.0 + p[0])
        y = _round(h / 2.0 + p[1])
        if i > 0:
            g.drawLine(px, py, x, y)
            g.drawLine(px, py + 1, x, y + 1)
        px = x
        py = y
    g.setAlpha(34)
    f = art.titlePx(float(max(12, w // 13)))
    g.setFont(f)
    g.setColor(0xffffff)
    mark = "T E L L S"
    g.drawString(mark, _idiv(w - f.stringWidth(mark), 2), h * 61 // 100)
    g.setAlpha(255)
    return img


def padded(src, pad):
    """The same picture inside a transparent margin of ``pad`` pixels. A quad
    textured edge to edge has a hard, stair-stepped border once it is turned
    at an angle; with the margin the texture's own filtering fades the edge
    out, which antialiases it."""
    img = Image.createImage(src.getWidth() + pad * 2, src.getHeight() + pad * 2, 0)
    g = img.getGraphics()
    g.drawImage(src, pad, pad)
    return img


def token(c):
    """A player's token at the table: a lacquered disc with a gold rim and
    their monogram, which the view stands up on its edge and lights like the
    chips. The ring from 0.44 to 0.5 of the radius is the rim, and it is also
    what wraps round the disc's edge."""
    n = AVATAR
    img = Image.createImage(n, n, signed(0xff000000 | 0xb8964f))
    g = _smooth(img)
    cx = n // 2
    # The rim: brushed gold, brighter at the top where the lamp is.
    g.fillRadialGradient(0xf0d79a, 0x8a6a2c, -(n // 3), -(n // 2), n * 5 // 3, n * 5 // 3)
    inset = n * 6 // 100
    lacquer = darken(c.color & 0xffffff, 28)
    g.setColor(lacquer)
    g.fillArc(inset, inset, n - inset * 2, n - inset * 2, 0, 360)
    g.fillRadialGradient(brighten(lacquer, 34), darken(lacquer, 30), inset - n // 5, inset - n // 4,
                         n - inset * 2 + n // 3, n - inset * 2 + n // 3)
    # A hairline of gold just inside the rim.
    g.setColor(0xd6b46a)
    g.setAlpha(170)
    line = n * 11 // 100
    g.drawArc(line, line, n - line * 2, n - line * 2, 0, 360)
    g.setAlpha(255)
    mono = monogram(c.name)
    f = art.titlePx(n * (30 if len(mono) > 1 else 40) / 100.0)
    g.setFont(f)
    g.setColor(0x2a2010)
    g.setAlpha(140)
    g.drawString(mono, cx - f.stringWidth(mono) // 2 + 2, cx - f.getHeight() // 2 + 3)
    g.setAlpha(255)
    g.setColor(0xe9cf8e)
    g.drawString(mono, cx - f.stringWidth(mono) // 2, cx - f.getHeight() // 2)
    return img


def monogram(name):
    """"Slow-Roll Rhonda" as "SR", "The Accountant" as "A", "riley" as "R"."""
    if name is None or len(name) == 0:
        return "?"
    b = ""
    start = True
    for i in range(len(name)):
        if len(b) >= 2:
            break
        ch = name[i]
        letter = ("A" <= ch <= "Z") or ("a" <= ch <= "z")
        if start and letter and not (len(b) == 0 and name.startswith("The ") and i == 0):
            b += ch.upper()
        start = not letter and ch != "'"
    return "?" if len(b) == 0 else b


def wall(v, w, h):
    """The wall behind the far seats: a deep gradient, soft out-of-focus
    lights, and the venue's sign in thin neon."""
    img = Image.createImage(w, h, signed(0xff000000 | v.wallBottom))
    g = _smooth(img)
    g.fillLinearGradient(v.wallTop & 0xffffff, v.wallBottom & 0xffffff, 0, 0, w, h, False)
    tube = v.neon & 0xffffff
    # A soft pool of light where the sign hangs.
    g.fillRadialGradient(brighten(v.wallTop & 0xffffff, 22), v.wallTop & 0xffffff, w // 4, 0, w // 2, h // 2)
    neon(g, v.sign, tube, w // 2, h // 9, max(16, h // 9))
    return img


def neon(g, text, color, cx, y, px):
    """Text in thin neon: a wide faint glow, a narrower one, the tube."""
    f = art.bodyPx(float(px))
    g.setFont(f)
    x = cx - f.stringWidth(text) // 2
    g.setColor(color)
    for r in range(6, 1, -2):
        g.setAlpha(18)
        for dx in range(-r, r + 1, 2):
            for dy in range(-r, r + 1, 2):
                g.drawString(text, x + dx, y + dy)
    g.setAlpha(255)
    g.setColor(brighten(color, 120))
    g.drawString(text, x, y)


def floor(v, w, h):
    """The floor far below the table: dark, with a faint sheen."""
    img = Image.createImage(w, h, signed(0xff000000 | darken(v.floor & 0xffffff, 20)))
    g = _smooth(img)
    # A pool of lamplight under the table, falling away to the dark.
    g.fillRadialGradient(brighten(v.floor & 0xffffff, 18), darken(v.floor & 0xffffff, 30),
                         w // 4, h // 4, w // 2, h // 2)
    return img


# ---- colour helpers -------------------------------------------------------

def brighten(rgb, by):
    return _channel(rgb, 16, by) << 16 | _channel(rgb, 8, by) << 8 | _channel(rgb, 0, by)


def darken(rgb, by):
    return brighten(rgb, -by)


def _channel(rgb, shift, by):
    return max(0, min(255, ((rgb >> shift) & 0xff) + by))
