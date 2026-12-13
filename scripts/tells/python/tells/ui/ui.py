"""The few building blocks every screen is made of. None of them draws
anything itself: each one only names a UIID, and ``theme.css`` decides what a
``PrimaryButton``, a ``Panel`` or a ``Banner`` looks like. Re-skinning the game
is editing that file, not this one."""
from java.com.codename1.components import SpanLabel, ToastBar
from java.com.codename1.io import Log, Preferences
from java.com.codename1.ui import (Button, CN, Command, Component, Container, Font, FontImage, Form, Label,
                                   Toolbar)
from java.com.codename1.ui.geom import Dimension
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout, FlowLayout, GridLayout, Layout
from java.com.codename1.ui.plaf import Style, UIManager
from java.com.codename1.ui.util import Resources
from java.java.util import Hashtable

from tells.net import session

# The widest a column of fields and buttons grows, in millimetres.
MAX_COLUMN_MM = 90

# The widest a list screen reads on a desktop, in pixels: a row with its
# label at one edge of a monitor and its button at the other is two
# things, not one.
DESKTOP_PAGE_PX = 1000


def form(title, name):
    """A screen: a scrolling column on the game's backdrop, its name reported
    to analytics and given to the form so tests can find it."""
    f = Form(title, BoxLayout.y())
    f.setName(name)
    f.setUIID("Form")
    f.getToolbar().setUIID("Toolbar")
    f.getToolbar().getTitleComponent().setUIID("Title")
    f.setTitle(caps(title))
    f.setScrollableY(True)
    return f


def desktopFonts():
    """On a desktop, lifts every theme font to the floor ``Type`` keeps for the
    HUD. The stylesheet sizes its small print in millimetres, and a monitor
    reports so few pixels to the millimetre that a 2mm caption -- a menu
    item's subtitle, a store row's tag -- came out at seven pixels. Call it
    once, before the first form shows. Does nothing on a phone or tablet."""
    if not CN.isDesktop():
        return
    perMm = CN.convertToPixels(100.0) / 100.0
    if perMm <= 0 or perMm >= 5.5:
        return
    scale = 5.5 / perMm
    try:
        r = Resources.openLayered("/theme")
        names = r.getThemeResourceNames()
        if names is None or len(names) == 0:
            return
        theme = r.getTheme(names[0])
        lifted = Hashtable()
        keys = theme.keys()
        while keys.hasMoreElements():
            k = keys.nextElement()
            v = theme.get(k)
            if isinstance(v, Font) and v.isTTFNativeFont():
                v = v.derive(v.getPixelSize() * scale, v.getStyle())
            lifted.put(k, v)
        UIManager.getInstance().setThemeProps(lifted)
    except IOError as e:
        Log.e(e)


def mm(mm):
    """``mm`` millimetres in pixels, with the same desktop floor ``desktopFonts``
    gives the type. A monitor reports so few pixels to the millimetre that
    a panel sized for a phone came out as a phone-sized box in the middle
    of a large window; sized through this it grows with its text."""
    px = CN.convertToPixels(mm)
    if not CN.isDesktop():
        return px
    perMm = CN.convertToPixels(100.0) / 100.0
    return int(mm * 5.5) if 0 < perMm < 5.5 else px


def desktopPage(width):
    """The column a desktop list screen keeps to: wide enough to fill a large
    window with something, never so wide that a row splits in two."""
    return max(DESKTOP_PAGE_PX, width * 3 // 5)


def desktopColumn(f):
    """On a desktop, keeps a list screen to a column in the middle of the
    window, however wide the window is. Does nothing on a phone or tablet."""
    if not CN.isDesktop():
        return
    c = f.getContentPane()

    def fit():
        side = max(0, (f.getWidth() - desktopPage(f.getWidth())) // 2)
        s = c.getUnselectedStyle()
        s.setPaddingUnitLeft(Style.UNIT_TYPE_PIXELS)
        s.setPaddingUnitRight(Style.UNIT_TYPE_PIXELS)
        s.setPadding(Component.LEFT, side)
        s.setPadding(Component.RIGHT, side)

    def shown(e):
        fit()
        f.revalidate()

    def resized(e):
        fit()
        f.revalidateLater()

    f.addShowListener(shown)
    f.addSizeChangedListener(resized)


def back(f, leave):
    """Adds a back command that leaves through ``leave``."""
    class Back(Command):
        def actionPerformed(self, evt):
            leave()

    cmd = Back("")
    # The toolbar draws its arrow in millimetres, which on a monitor came
    # out as a speck beside the title: there it gets the same desktop
    # floor as the fonts.
    size = 3.0
    perMm = CN.convertToPixels(100.0) / 100.0
    if CN.isDesktop() and 0 < perMm < 5.5:
        size = size * 5.5 / perMm
    f.getToolbar().setBackCommand(cmd, Toolbar.BackCommandPolicy.AS_ARROW, size)


def label(text, uiid):
    return Label(text, uiid)


def text(text, uiid):
    l = SpanLabel(text)
    l.setUIID("Container")
    l.setTextUIID(uiid)
    return l


def button(text, uiid, name, onClick):
    b = Button(text, uiid)
    b.setName(name)
    if onClick is not None:
        b.addActionListener(onClick)
    return b


def primary(text, name, onClick):
    """The bright, rounded call to action of a screen."""
    return button(text, "Button", name, onClick)


def secondary(text, name, onClick):
    """The outlined button for everything secondary."""
    return button(text, "Plain", name, onClick)


def glyph(l, icon, mm):
    """Sets a material icon drawn on nothing, so a label with a translucent
    background doesn't get a darker square behind its icon."""
    st = Style(l.getUnselectedStyle())
    st.setBgTransparency(0)
    st.setBorder(None)
    l.setIcon(FontImage.createMaterial(icon, st, mm))


def panel(*children):
    c = BoxLayout.encloseY(*children)
    c.setUIID("Card")
    return c


def row(*children):
    """Equal cells side by side, with a gap between them and none at the
    outer edges, so a row lines up with the full-width buttons above it."""
    c = Container(GridLayout(1, len(children)))
    for i in range(len(children)):
        s = children[i].getAllStyles()
        s.setMarginUnitLeft(Style.UNIT_TYPE_DIPS)
        s.setMarginUnitRight(Style.UNIT_TYPE_DIPS)
        s.setMarginLeft(0.0 if i == 0 else 0.8)
        s.setMarginRight(0.0 if i == len(children) - 1 else 0.8)
        c.add(children[i])
    return c


class _Column(Container):
    def __init__(self):
        super().__init__(BoxLayout.y())

    def calcPreferredSize(self):
        d = super().calcPreferredSize()
        gutter = CN.convertToPixels(4) * 2
        d.setWidth(min(CN.convertToPixels(MAX_COLUMN_MM), CN.getDisplayWidth() - gutter))
        return d


def column(*children):
    """A column no wider than a phone held upright, centred on wider screens,
    with the same gutter on both sides. Fields and buttons inside it all
    fill its width, so they line up."""
    col = _Column()
    for child in children:
        col.add(child)
    return col


def centeredColumn(column):
    """``column`` centred in the space it is given."""
    return BorderLayout.centerCenter(column)


class _Bar(Component):
    def __init__(self, value, maximum, color):
        super().__init__()
        self._value = value
        self._max = maximum
        self._color = color

    def paint(self, g):
        # Segmented and square, like a meter on a console.
        h = self.getHeight()
        w = self.getWidth()
        segs = 10
        gap = max(1, CN.convertToPixels(0.3))
        sw = max(1, (w - gap * (segs - 1)) // segs)
        if self._max <= 0:
            lit = 0
        else:
            lit = (max(0, min(self._value, self._max)) * segs * 2 // self._max + 1) // 2
        for i in range(segs):
            g.setColor(self._color if i < lit else 0x2a3038)
            g.fillRect(self.getX() + i * (sw + gap), self.getY(), sw, h)

    def calcPreferredSize(self):
        return Dimension(CN.convertToPixels(26), CN.convertToPixels(1.4))


def bar(value, max, color):
    """A rounded bar filled to ``value`` of ``max``, for experience and quests."""
    return _Bar(value, max, color)


class _Capped(Layout):
    def __init__(self, c, mm):
        super().__init__()
        self._c = c
        self._mm = mm

    def layoutContainer(self, parent):
        s = parent.getStyle()
        w = parent.getLayoutWidth() - s.getHorizontalPadding()
        h = parent.getLayoutHeight() - s.getVerticalPadding()
        cw = min(w, CN.convertToPixels(self._mm))
        self._c.setX(s.getPaddingLeftNoRTL() + (w - cw) // 2)
        self._c.setY(s.getPaddingTop())
        self._c.setWidth(cw)
        self._c.setHeight(h)

    def getPreferredSize(self, parent):
        d = self._c.getPreferredSize()
        s = parent.getStyle()
        return Dimension(d.getWidth() + s.getHorizontalPadding(), d.getHeight() + s.getVerticalPadding())


def capped(c, mm):
    """Holds ``c`` to at most ``mm`` millimetres wide, centred, at its own
    height. On a phone it is the full width as before; in a wide desktop
    window a menu, a sheet or the action bar stays a sensible panel
    instead of a strip from one edge of the window to the other."""
    box = Container(_Capped(c, float(mm)))
    box.add(c)
    return box


def centered(*children):
    return FlowLayout.encloseCenter(*children)


def wallet(coins):
    """The coins at the top of the menus."""
    l = Label(str(coins), "Accent")
    l.setName("Coins")
    l.setMaterialIcon(FontImage.MATERIAL_TOLL)
    return l


def caps(s):
    """Menu labels are set as written, not in capitals."""
    return "" if s is None else s


def toast(text):
    ToastBar.showMessage(text, FontImage.MATERIAL_INFO, 2500)


def failed(status, message):
    toast("Something went wrong (" + str(status) + ")" if message is None or len(message) == 0 else message)


def me():
    return session.user()


def adFree():
    """True once the player has bought coins with real money: a paying
    player is not shown interstitials."""
    return Preferences.get("tells.paid", False)


def later(r):
    CN.callSerially(r)
