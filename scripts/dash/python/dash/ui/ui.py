"""The building blocks every screen is made of, so they all look like one game:
the form, its back arrow, panels, rows, buttons, the wallet and the toasts."""
from java.com.codename1.components import SpanLabel, ToastBar
from java.com.codename1.ui import Button, CN, Component, Container, FontImage, Form, Label
from java.com.codename1.ui.geom import Dimension
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout, FlowLayout, GridLayout
from java.com.codename1.ui.plaf import Style

from dash.engage import telemetry
from dash.net import session

# The widest a column of content grows, so a tablet does not stretch it.
MAX_COLUMN_MM = 90


def form(title, name):
    f = Form(title, BoxLayout.y())
    f.setName(name)
    f.setUIID("GameForm")
    f.getToolbar().setUIID("GameToolbar")
    f.getToolbar().getTitleComponent().setUIID("GameTitle")
    f.setScrollableY(True)
    telemetry.screen(name)
    return f


def back(f, leave):
    f.getToolbar().setBackCommand("", lambda e: leave())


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
    return button(text, "PrimaryButton", name, onClick)


def secondary(text, name, onClick):
    return button(text, "GhostButton", name, onClick)


def glyph(l, icon, mm):
    """A material icon on ``l`` drawn without the label's own background."""
    st = Style(l.getUnselectedStyle())
    st.setBgTransparency(0)
    st.setBorder(None)
    l.setIcon(FontImage.createMaterial(icon, st, mm))


def panel(*children):
    c = BoxLayout.encloseY(*children)
    c.setUIID("Panel")
    return c


def row(*children):
    """Equal columns, a small gutter between them."""
    c = Container(GridLayout(1, len(children)))
    for i, child in enumerate(children):
        s = child.getAllStyles()
        s.setMarginUnitLeft(Style.UNIT_TYPE_DIPS)
        s.setMarginUnitRight(Style.UNIT_TYPE_DIPS)
        s.setMarginLeft(0.0 if i == 0 else 0.8)
        s.setMarginRight(0.0 if i == len(children) - 1 else 0.8)
        c.add(child)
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
    """A column no wider than MAX_COLUMN_MM; centeredColumn centres it."""
    col = _Column()
    for child in children:
        col.add(child)
    return col


def centeredColumn(column):
    return BorderLayout.centerCenter(column)


class _Bar(Component):
    def __init__(self, value, max_, color):
        super().__init__()
        self._value = value
        self._max = max_
        self._color = color

    def paint(self, g):
        h = self.getHeight()
        w = self.getWidth()
        g.setAntiAliased(True)
        g.setColor(0x0e1224)
        g.fillRoundRect(self.getX(), self.getY(), w, h, h, h)
        fill = 0 if self._max <= 0 else max(0, min(self._value, self._max)) * (w - 2) // self._max
        if fill > 0:
            g.setColor(self._color)
            g.fillRoundRect(self.getX() + 1, self.getY() + 1, max(h - 2, fill), h - 2, h - 2, h - 2)
            g.setColor(0xffffff)
            g.setAlpha(70)
            g.fillRoundRect(self.getX() + 2, self.getY() + 1, max(h - 4, fill - 2), (h - 2) // 2, h // 2, h // 2)
            g.setAlpha(255)

    def calcPreferredSize(self):
        return Dimension(CN.convertToPixels(20), CN.convertToPixels(2.2))


def bar(value, max_, color):
    """A rounded progress bar with a gloss."""
    return _Bar(value, max_, color)


def centered(*children):
    return FlowLayout.encloseCenter(*children)


def wallet(p=None, trophies=0, coins=0, gems=0):
    """Trophies, coins and gems in a row, from a player or the three numbers."""
    if p is not None:
        trophies, coins, gems = p.trophies(), p.coins(), p.gems()
    c = Container(GridLayout(1, 3))
    c.setUIID("WalletBar")
    c.add(_stat(FontImage.MATERIAL_EMOJI_EVENTS, trophies, "Trophies"))
    c.add(_stat(FontImage.MATERIAL_MONETIZATION_ON, coins, "Coins"))
    c.add(_stat(FontImage.MATERIAL_DIAMOND, gems, "Gems"))
    return c


def _stat(icon, value, uiid):
    l = Label(str(value), uiid)
    l.setName(uiid)
    l.setMaterialIcon(icon)
    return l


def toast(text):
    ToastBar.showMessage(text, FontImage.MATERIAL_INFO, 2500)


def failed(status, message):
    toast(message if message else "Something went wrong (" + str(status) + ")")


def me():
    return session.user()


def adFree():
    """The Royal Pass removes the ads."""
    p = session.user()
    return p is not None and p.owned() is not None and "royal-pass" in p.owned()


def later(r):
    CN.callSerially(r)
