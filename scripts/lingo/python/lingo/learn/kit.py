"""The pieces the learning screens are built from: progress drawn as a bar or
a ring, a course's coloured cover, prices."""
from java.com.codename1.ui import Button, CN, Component, Container, FontImage, Label
from java.com.codename1.ui.geom import Dimension
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout
from java.com.codename1.ui.plaf import Style, UIManager
from java.com.codenameone.examples.lingo.api import Languages

from lingo.ui import lang, ui


class Bar(Component):
    """A rounded progress bar. Its colours are its style's: the text colour
    fills, the background colour is the track."""

    def __init__(self, uiid, value):
        super().__init__()
        self.setUIID(uiid)
        self._value = value
        self.getAllStyles().setBgTransparency(0)
        self.setFocusable(False)

    def setValue(self, value):
        self._value = value
        self.repaint()

    def calcPreferredSize(self):
        return Dimension(CN.convertToPixels(20), CN.convertToPixels(1.6))

    def paint(self, g):
        theme = UIManager.getInstance().getComponentStyle(self.getUIID())
        x = self.getX()
        y = self.getY()
        w = self.getWidth()
        h = self.getHeight()
        aa = g.isAntiAliased()
        g.setAntiAliased(True)
        g.setColor(theme.getBgColor())
        g.fillRoundRect(x, y, w, h, h, h)
        filled = int(w * max(0.0, min(1.0, self._value)))
        if filled > 0:
            g.setColor(theme.getFgColor())
            g.fillRoundRect(x, y, max(filled, h), h, h, h)
        g.setAntiAliased(aa)


class Ring(Component):
    """A ring that fills clockwise from the top, with a number in its middle.
    The fill is the text colour of ``uiid``, the track the text colour of
    ``trackUiid``."""

    def __init__(self, uiid, trackUiid, sizeMm, value, text):
        super().__init__()
        self.setUIID(uiid)
        self._track = trackUiid
        self._size = sizeMm
        self._value = value
        self._text = text
        self.setFocusable(False)

    def set(self, value, text):
        self._value = value
        self._text = text
        self.repaint()

    def calcPreferredSize(self):
        s = CN.convertToPixels(self._size)
        return Dimension(s, s)

    def paint(self, g):
        s = min(self.getWidth(), self.getHeight())
        x = self.getX() + (self.getWidth() - s) // 2
        y = self.getY() + (self.getHeight() - s) // 2
        stroke = max(2, s // 9)
        aa = g.isAntiAliased()
        g.setAntiAliased(True)
        g.setColor(UIManager.getInstance().getComponentStyle(self._track).getFgColor())
        g.fillArc(x, y, s, s, 0, 360)
        fill = self.getStyle().getFgColor()
        sweep = int(360 * max(0.0, min(1.0, self._value)))
        if sweep > 0:
            g.setColor(fill)
            g.fillArc(x, y, s, s, 90, -sweep)
        # The hole: whatever the ring sits on.
        under = self.getParent()
        ground = 0xffffff
        while under is not None:
            st = under.getStyle()
            if (st.getBgTransparency() & 0xff) != 0:
                ground = st.getBgColor()
                break
            under = under.getParent()
        g.setColor(ground)
        g.fillArc(x + stroke, y + stroke, s - 2 * stroke, s - 2 * stroke, 0, 360)
        g.setAntiAliased(aa)
        if self._text is not None:
            g.setColor(fill)
            g.setFont(self.getStyle().getFont())
            tw = g.getFont().stringWidth(self._text)
            g.drawString(self._text, x + (s - tw) // 2, y + (s - g.getFont().getHeight()) // 2)


_COVERS = {"coral": "LnCoverCoral", "teal": "LnCoverTeal", "amber": "LnCoverAmber", "rose": "LnCoverRose",
           "sky": "LnCoverSky"}


def cover(accent):
    """The style of a course's colour."""
    return _COVERS.get(accent, "LnCoverIndigo")


def coverOf(course):
    """The coloured top of a course card: the language's code, large, and the
    level on a tag."""
    top = Container(BorderLayout())
    top.setUIID(cover(course.accent()))
    code = Label(Languages.code(course.language()), "LnCoverTag")
    code.getAllStyles().setFgColor(0xffffff)
    level = Label(course.level(), "LnCoverTag")
    big = Label("", "LnCoverTag")
    big.getAllStyles().setBgTransparency(0)
    FontImage.setMaterialIcon(big, FontImage.MATERIAL_AUTO_AWESOME if course.kind() == "ai"
                              else FontImage.MATERIAL_GROUPS, 7.0)
    top.add(BorderLayout.NORTH, BorderLayout.west(code).add(BorderLayout.EAST, level))
    top.add(BorderLayout.SOUTH, BorderLayout.east(big))
    return top


def money(cents):
    """A price in dollars, or "Free"."""
    if cents <= 0:
        return lang.tr("Free")
    return amount(cents)


def amount(cents):
    """An amount as money even when it is nothing: $0.00 of earnings is not
    "Free"."""
    c = cents % 100
    return "$" + str(cents // 100) + "." + ("0" if c < 10 else "") + str(c)


def price(course):
    if course.owned() or course.enrolled():
        return Label(lang.tr("Yours"), "LnPriceFree")
    return Label(money(course.priceCents()), "LnPriceFree" if course.priceCents() <= 0 else "LnPrice")


def courseCard(course, widthMm, open_):
    """A card for a course in a row or a list: cover, title, what it holds,
    progress when it was started."""
    body = Container(BoxLayout.y())
    body.setUIID("LnCourseBody")
    body.add(ui.text(course.title(), "LnCourseTitle"))
    # A half-width card: the count alone, the course page has the time.
    body.add(Label(lang.tr("{0} lessons", str(course.lessons())), "LnCourseMeta"))
    if course.enrolled() and course.lessons() > 0:
        body.add(Bar("LnBar", course.completedLessons() / course.lessons()))
    else:
        foot = Container(BorderLayout())
        by = lang.tr("AI tutor") if course.kind() == "ai" else lang.tr("by {0}", course.creatorName())
        foot.add(BorderLayout.CENTER, ui.text(by, "LnCourseBy"))
        foot.add(BorderLayout.EAST, price(course))
        body.add(foot)
    card = BorderLayout.north(coverOf(course)).add(BorderLayout.CENTER, body)
    card.setUIID("LnCourseCard")
    card.setName("card-" + course.id())
    if widthMm > 0:
        card.setPreferredW(CN.convertToPixels(widthMm))
    ui.tap(card, "course-" + course.id(), lambda e: open_())
    return card


def section(title, link, onLink):
    """A section heading, with a link to the rest on its right."""
    top = Container(BorderLayout())
    top.setUIID("LnSectionTop")
    top.add(BorderLayout.CENTER, Label(lang.tr(title), "LnSectionTitle"))
    if link is not None:
        more = Button(lang.tr(link), "LnSectionLink")
        more.setName("more-" + title)
        more.addActionListener(lambda e: onLink())
        top.add(BorderLayout.EAST, more)
    return top


def glyph(icon, uiid, mm):
    """A label with only an icon."""
    l = Label("", uiid)
    # On a transparent ground, for the reason pill() gives.
    style = Style(l.getUnselectedStyle())
    style.setBgTransparency(0)
    l.setIcon(FontImage.createMaterial(icon, style, mm))
    return l


def pill(icon, text, uiid):
    """A pill with an icon and words."""
    l = Label(text, uiid)
    # Drawn on a transparent ground: a pill's colour is its border image, and
    # an icon taking the style's background paints a square over it.
    style = Style(l.getUnselectedStyle())
    style.setBgTransparency(0)
    l.setIcon(FontImage.createMaterial(icon, style, 3.0))
    l.setGap(CN.convertToPixels(0.8))
    return l
