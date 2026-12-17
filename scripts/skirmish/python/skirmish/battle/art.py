"""The textures the battle paints in code: the field with its river, lanes
and bridges, the meadow around it, the selection ring and a white pixel for
health bars. The units, towers and scenery are 3D models (see ``models``);
the card and hero pictures outside the arena are renders of the same models
(see ``ui/cardart``)."""
import math

from java.com.codename1.ui import Image
from java.com.codenameone.examples.skirmish.rules import Arena

from skirmish.util import i32

# Ground texture pixels per arena tile.
TILE_PX = 32

_state = {"pixel": None}


def pixel():
    """A white pixel, tinted and stretched for bars and overlays."""
    if _state["pixel"] is None:
        _state["pixel"] = Image.createImage(4, 4, i32(0xffffffff))
    return _state["pixel"]


def field(a):
    """The field's ground texture, ``TILE_PX`` pixels per tile, laid out in
    rules coordinates (row 0 is player 1's back line). Checkered turf, worn
    lanes, sandy banks and the river; the bridges are 3D models on top of
    it."""
    t = TILE_PX
    cols = a.width() // Arena.TILE
    rows = a.height() // Arena.TILE
    w = cols * t
    h = rows * t
    snow = a.theme() == "frost"
    sand = a.theme() == "desert"
    turf0 = 0xdfe8ee if snow else 0xd9b878 if sand else 0x5f9e47
    turf1 = 0xd2dde5 if snow else 0xcfac6c if sand else 0x578f41
    img = Image.createImage(w, h, i32(0xff000000 | turf0))
    g = img.getGraphics()
    g.setAntiAliased(True)
    for ty in range(rows):
        for tx in range(cols):
            g.setColor(turf0 if (tx + ty) % 2 == 0 else turf1)
            g.fillRect(tx * t, ty * t, t, t)
    # Worn lanes, and the cross paths behind the towers.
    g.setColor(0xb9c6cf if snow else 0xc9b27a)
    g.setAlpha(150)
    lanes = a.laneCount()
    for lane in range(lanes):
        lx = a.laneX(lane) * t // Arena.TILE
        g.fillRoundRect(lx - t * 3 // 4, t * 5, t * 3 // 2, h - t * 10, t, t)
    left = a.laneX(0) * t // Arena.TILE
    span = (a.laneX(lanes - 1) - a.laneX(0)) * t // Arena.TILE
    if span > 0:
        g.fillRoundRect(left, t * 5 // 2, span, t, t, t)
        g.fillRoundRect(left, h - t * 7 // 2, span, t, t, t)
    g.setAlpha(255)
    # Banks, then the water with a lighter centre.
    r1 = a.riverTop() * t // Arena.TILE
    r2 = a.riverBottom() * t // Arena.TILE
    g.setColor(0xd8c48e)
    g.fillRect(0, r1 - t // 4, w, r2 - r1 + t // 2)
    deep = 0x7fb6d8 if snow else 0x2f7fc8
    light = 0xb8dcf0 if snow else 0x46a6e8
    g.fillLinearGradient(deep, light, 0, r1, w, (r2 - r1) // 2, False)
    g.fillLinearGradient(light, deep, 0, r1 + (r2 - r1) // 2, w, (r2 - r1) // 2, False)
    g.setColor(0xffffff)
    g.setAlpha(60)
    for i in range(cols):
        wx = (i * 37) % w
        g.fillRoundRect(wx, r1 + ((i * 13) % max(1, r2 - r1 - 6)), t, 3, 3, 3)
    g.setAlpha(255)
    # Plank bridges over the river, one per lane.
    for lane in range(lanes):
        bx = (a.laneX(lane) - a.bridgeHalfWidth()) * t // Arena.TILE
        bw = 2 * a.bridgeHalfWidth() * t // Arena.TILE
        g.setColor(0x5a3a1c)
        g.fillRect(bx - 3, r1 - t // 3, bw + 6, r2 - r1 + t * 2 // 3)
        for py in range(r1 - t // 3, r2 + t // 3, 8):
            g.setColor(0xa8743e if (py // 8) % 2 == 0 else 0x9a6835)
            g.fillRect(bx, py, bw, 7)
    # A low stone border around the play area.
    g.setColor(0x8f8a7c)
    g.drawRect(0, 0, w - 1, h - 1)
    g.drawRect(1, 1, w - 3, h - 3)
    return img


def meadow():
    """The ground beyond the field."""
    s = 128
    img = Image.createImage(s, s, i32(0xff4f8f3e))
    g = img.getGraphics()
    for i in range(260):
        x = (i * 53) % s
        y = (i * 97 + i // 3) % s
        g.setColor(0x5a9c47 if i % 3 == 0 else 0x467f36)
        g.fillRect(x, y, 2 + i % 3, 2)
    return img


def ring(size):
    """A soft-edged ring for the circle under a unit's feet, white so a
    material color tints it."""
    argb = []
    r = size / 2.0
    for y in range(size):
        for x in range(size):
            dx = (x + 0.5 - r) / r
            dy = (y + 0.5 - r) / r
            d = math.sqrt(dx * dx + dy * dy)
            if d > 1.0:
                a = 0.0
            elif d > 0.78:
                a = 1.0 - abs(d - 0.89) / 0.11
            else:
                a = 0.18
            c = int(max(0.0, a) * 255.0)
            argb.append(i32((c << 24) | 0xffffff))
    return argb
