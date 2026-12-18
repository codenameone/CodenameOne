"""The pictures of the game outside the arena: framed cards and full-length
heroes.

The portraits are renders of the same 3D models the battle uses
(``card_<id>.png``, ``hero_<model>.png``, made by ``PortraitStudio``), so a
card looks like the unit it puts on the field. The two spells have no model
and are painted here. Everything is drawn once per size and cached."""
from java.com.codename1.ui import CN, EncodedImage, Font, Image
from java.com.codenameone.examples.skirmish.rules import CardDef, CardSet, Cards
from java.java.io import IOException

from skirmish.util import idiv, strHash

# The heroes a player can be shown as, and the mentor of the tutorial.
HEROES = ["knight", "barbarian", "mage", "rogue_hooded"]
MENTOR = "mage"

_CACHE = {}
_SOURCES = {}
# The cards being drawn: the game's own, or a Forge pack's with its custom
# cards added.
_state = {"cards": CardSet.BUILTIN}


def use(cardSet):
    """Draws ``cardSet``'s cards from now on; a battle on a Forge pack sets
    it, and leaving sets the game's own again."""
    _state["cards"] = CardSet.BUILTIN if cardSet is None else cardSet


def definition(cardId):
    d = _state["cards"].get(cardId)
    return d if d is not None else Cards.get(cardId)


def card(cardId, w, named=True):
    """A card ``w`` pixels wide (and 1.3 times as tall): portrait, frame in
    the colour of its kind, elixir drop with the cost and a name ribbon. It
    has no name ribbon when ``named`` is false, for a card too small to
    read."""
    d = definition(cardId)
    if d is None:
        return Image.createImage(w, w * 13 // 10, 0)
    # A custom card's id is only unique inside its pack: the key carries what
    # is drawn, so two packs' "golem" never share a picture.
    key = "card/%s/%d/%s/%s/%d/%s" % (cardId, w, named, d.name, d.cost, d.model())
    img = _CACHE.get(key)
    if img is not None:
        return img
    h = w * 13 // 10
    img = Image.createImage(w, h, 0)
    g = img.getGraphics()
    g.setAntiAliased(True)
    r = max(4, w // 8)
    rim = _frameColor(d)
    g.setColor(0x000000)
    g.setAlpha(110)
    g.fillRoundRect(1, 2, w - 1, h - 2, r, r)
    g.setAlpha(255)
    g.setColor(rim)
    g.fillRoundRect(0, 0, w - 1, h - 2, r, r)
    inset = max(2, w // 22)
    g.fillLinearGradient(_backTop(d), _backBottom(d), inset, inset, w - 2 * inset, h - 2 * inset - 2, False)
    # A sheen along the top of the frame, the way light catches a gilt edge.
    g.setColor(0xffffff)
    g.setAlpha(70)
    g.fillRoundRect(inset, inset, w - 2 * inset, h // 7, r // 2, r // 2)
    g.setAlpha(255)
    _portrait(g, d, inset, inset, w - 2 * inset, h - 2 * inset - 2)
    if named:
        ribbon = max(10, h // 6)
        ry = h - 2 - inset - ribbon
        g.setColor(0x000000)
        g.setAlpha(150)
        g.fillRect(inset, ry, w - 2 * inset, ribbon)
        g.setAlpha(255)
        f = font(max(8, ribbon * 2 // 3), True)
        g.setFont(f)
        g.setColor(0xffffff)
        name = d.name
        while f.stringWidth(name) > w - 2 * inset - 4 and len(name) > 3:
            name = name[:-1]
        g.drawString(name, (w - f.stringWidth(name)) // 2, ry + (ribbon - f.getHeight()) // 2)
    drop(g, 0, 0, max(14, w * 2 // 7), d.cost)
    _CACHE[key] = img
    return img


def hero(model, h):
    """A hero standing in its victory pose, ``h`` pixels tall."""
    key = "hero/%s/%d" % (model, h)
    img = _CACHE.get(key)
    if img is None:
        src = _source("hero_" + model)
        if src is None:
            return Image.createImage(h * 4 // 5, h, 0)
        img = src.scaled(h * src.getWidth() // src.getHeight(), h)
        _CACHE[key] = img
    return img


def face(model, size):
    """A round portrait of a hero's face, for the player's avatar and the
    mentor's speech bubble."""
    key = "face/%s/%d" % (model, size)
    img = _CACHE.get(key)
    if img is not None:
        return img
    img = Image.createImage(size, size, 0)
    g = img.getGraphics()
    g.setAntiAliased(True)
    g.setColor(0xf0b04c)
    g.fillArc(0, 0, size - 1, size - 1, 0, 360)
    g.fillRadialGradient(0x5a6db0, 0x1f2843, 2, 2, size - 5, size - 5)
    src = _source("hero_" + model)
    if src is not None:
        # The head is the top third of a full-length render.
        sw = src.getWidth() // 2
        sx = (src.getWidth() - sw) // 2
        head = src.subImage(sx, src.getHeight() // 20, sw, sw, True).scaled(size - 6, size - 6)
        mask = Image.createImage(size - 6, size - 6, 0)
        mg = mask.getGraphics()
        mg.setAntiAliased(True)
        mg.setColor(0xffffff)
        mg.fillArc(0, 0, size - 7, size - 7, 0, 360)
        g.drawImage(head.applyMask(mask.createMask()), 3, 3)
    _CACHE[key] = img
    return img


def heroOf(username):
    """The hero a player is shown as: theirs to keep, chosen from the name."""
    if username is None:
        return HEROES[0]
    return HEROES[(strHash(username) & 0x7fffffff) % len(HEROES)]


def chest(size, gold):
    """A treasure chest, ``size`` pixels wide; a gold one for the rare
    kind."""
    key = "chest/%d/%s" % (size, gold)
    img = _CACHE.get(key)
    if img is not None:
        return img
    w = size
    h = size * 4 // 5
    img = Image.createImage(w, h, 0)
    g = img.getGraphics()
    g.setAntiAliased(True)
    wood = 0xd89a2a if gold else 0x9a5a24
    dark = 0x8a5a10 if gold else 0x5a3410
    band = 0xfff2b0 if gold else 0xffd34d
    lid = h * 2 // 5
    g.setColor(dark)
    g.fillRoundRect(0, lid - 2, w, h - lid + 2, w // 8, w // 8)
    g.fillLinearGradient(wood, dark, 2, lid, w - 4, h - lid - 2, False)
    g.setColor(dark)
    g.fillArc(0, 0, w, lid * 2, 0, 180)
    g.setColor(wood)
    g.fillArc(2, 2, w - 4, lid * 2 - 4, 0, 180)
    g.setColor(0xffffff)
    g.setAlpha(60)
    g.fillArc(w // 6, 4, w * 2 // 3, lid, 20, 140)
    g.setAlpha(255)
    g.setColor(band)
    bw = max(2, w // 9)
    g.fillRect(w // 5 - bw // 2, 2, bw, h - 4)
    g.fillRect(w * 4 // 5 - bw // 2, 2, bw, h - 4)
    g.fillRect(2, lid - bw // 2, w - 4, bw)
    lk = max(6, w // 5)
    g.setColor(0x2b1a07)
    g.fillRoundRect((w - lk) // 2 - 1, lid - lk // 3 - 1, lk + 2, lk + 2, lk // 3, lk // 3)
    g.setColor(band)
    g.fillRoundRect((w - lk) // 2, lid - lk // 3, lk, lk, lk // 3, lk // 3)
    g.setColor(0x2b1a07)
    g.fillArc(w // 2 - lk // 8, lid, lk // 4, lk // 4, 0, 360)
    _CACHE[key] = img
    return img


def drop(g, x, y, size, cost):
    """A drop of elixir with the cost in it."""
    g.setColor(0x4a0f5c)
    g.fillArc(x, y, size, size, 0, 360)
    g.fillRadialGradient(0xf7a8ff, 0xa020c8, x + 2, y + 2, size - 4, size - 4)
    g.setColor(0xffffff)
    g.setAlpha(120)
    g.fillArc(x + size // 4, y + size // 6, size // 4, size // 5, 0, 360)
    g.setAlpha(255)
    f = font(size * 3 // 5, True)
    g.setFont(f)
    s = str(cost)
    g.setColor(0x2b0a35)
    g.drawString(s, x + (size - f.stringWidth(s)) // 2 + 1, y + (size - f.getHeight()) // 2 + 1)
    g.setColor(0xffffff)
    g.drawString(s, x + (size - f.stringWidth(s)) // 2, y + (size - f.getHeight()) // 2)


def _portrait(g, d, x, y, w, h):
    cardId = d.id
    if cardId == "fire-orb":
        _fireOrb(g, x, y, w, h)
        return
    if cardId == "arrow-rain":
        _arrowRain(g, x, y, w, h)
        return
    src = _source("card_" + cardId)
    model = d.model()
    if src is None and model and not model.startswith("asset:"):
        # A Forge card on a bundled character wears that hero's picture.
        src = _source("hero_" + model)
    if src is None:
        _initial(g, d, x, y, w, h)
        return
    clip = g.getClip()
    g.clipRect(x, y, w, h)
    dh = w * src.getHeight() // src.getWidth()
    g.drawImage(src.scaled(w, dh), x, y + h - dh)
    g.setClip(clip)


def _initial(g, d, x, y, w, h):
    """A card with no picture of its own: its initial, large, on the
    frame."""
    letter = "?" if len(d.name) == 0 else d.name[:1]
    f = font(max(10, h // 2), True)
    g.setFont(f)
    g.setColor(0xffffff)
    g.setAlpha(200)
    g.drawString(letter, x + (w - f.stringWidth(letter)) // 2, y + (h - f.getHeight()) // 2)
    g.setAlpha(255)


def _fireOrb(g, x, y, w, h):
    cx = x + w // 2
    cy = y + h * 11 // 20
    glow = [0x401000, 0x8a2a00, 0xd85a10, 0xffa030, 0xffe08a, 0xffffff]
    r = w * 9 // 20
    for i in range(len(glow)):
        rr = r - i * r // (len(glow) + 1)
        g.setColor(glow[i])
        g.setAlpha(120 if i == 0 else 255)
        g.fillArc(cx - rr, cy - rr, rr * 2, rr * 2, 0, 360)
    g.setAlpha(255)
    # Tongues of flame trailing up and to the left.
    g.setColor(0xffa030)
    for i in range(4):
        fx = cx - r // 2 - i * w // 14
        fy = cy - r // 2 - i * h // 12
        fs = r // 2 - i * r // 10
        g.fillArc(fx - fs // 2, fy - fs // 2, fs, fs, 0, 360)


def _arrowRain(g, x, y, w, h):
    g.fillLinearGradient(0x8fc4e8, 0x2f5a7a, x, y, w, h, False)
    xs = [w // 6, w // 2, w * 5 // 6, w // 3, w * 2 // 3]
    ys = [h // 6, h // 10, h // 5, h // 2, h * 9 // 20]
    length = h // 3
    for i in range(len(xs)):
        ax = x + xs[i]
        ay = y + ys[i]
        tx = ax + length // 4
        ty = ay + length
        g.setColor(0x6a4320)
        for t in range(-1, 2):
            g.drawLine(ax + t, ay, tx + t, ty)
        g.setColor(0xd8dde8)
        hs = max(3, w // 14)
        g.fillTriangle(tx - hs // 2 - 1, ty - hs, tx + hs // 2 + 1, ty - hs + 1, tx + 1, ty + hs // 2)
        g.setColor(0xe0453a)
        g.fillTriangle(ax - hs // 2, ay - hs // 2, ax + hs // 2, ay - hs // 2, ax, ay + hs // 2)


def _frameColor(d):
    if d.kind == CardDef.SPELL:
        return 0xb04ad8
    if d.kind == CardDef.BUILDING:
        return 0x9a6a3a
    return 0xffc93a if d.cost >= 5 else 0xd8dde8


def _backTop(d):
    return 0x5a2a78 if d.kind == CardDef.SPELL else 0x6a5040 if d.kind == CardDef.BUILDING else 0x5a8ad8


def _backBottom(d):
    return 0x241038 if d.kind == CardDef.SPELL else 0x2a1c14 if d.kind == CardDef.BUILDING else 0x1f2f5a


def font(px, bold):
    if Font.isNativeFontSchemeSupported():
        name = "native:MainBold" if bold else "native:MainRegular"
        return Font.createTrueTypeFont(name, name).derive(float(px), Font.STYLE_PLAIN)
    return Font.createSystemFont(Font.FACE_SYSTEM, Font.STYLE_BOLD if bold else Font.STYLE_PLAIN, Font.SIZE_MEDIUM)


def _source(name):
    if name in _SOURCES:
        return _SOURCES[name]
    img = None
    try:
        stream = CN.getResourceAsStream("/" + name + ".png")
        if stream is not None:
            try:
                img = EncodedImage.create(stream)
            finally:
                stream.close()
    except IOException:
        img = None
    _SOURCES[name] = img
    return img
