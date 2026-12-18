"""The sheet that rises from the bottom of a map.

It has two parts. peek() is what is always there: the headline and the one
thing to do next. more() is the rest -- the details, the lesser actions -- and
is shown when the sheet is pulled up and put away when it is pushed down, so
the map keeps most of the screen until the user asks for the sheet. The
handle at the top is what is pulled; a tap on it does the same. A sheet with
nothing in ``more`` has no handle.

A screen fills it the same way each time: reset(), add to the two parts,
ready().
"""
from java.com.codename1.ui import CN, Component, Container, Display
from java.com.codename1.ui.geom import Dimension, Rectangle
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout
from java.com.codename1.ui.plaf import Style


class BottomSheet(Container):
    def __init__(self):
        super().__init__(BorderLayout())
        self._grip = _Grip(self)
        self._peek = Container(BoxLayout.y())
        self._more = Container(BoxLayout.y())
        self._expanded = False
        # The padding under the sheet's content as the theme has it, and as it
        # was last made here.
        self._styledUnder = -1
        self._madeUnder = -1
        self.setUIID("WlSheet")
        self.setName("panel")
        self.setSafeArea(True)
        # A touch on the sheet is the sheet's, and does not reach through to
        # drag the map under it.
        self.setGrabsPointerEvents(True)
        # The handle stays put and everything under it scrolls. A day of stops
        # is taller than a phone, and the sheet is the south of a
        # BorderLayout, which gives it its preferred height and nothing more:
        # unscrolled, the last stops were below the screen with no way to
        # reach them. The summary scrolls too -- pinned, it left a sliver of
        # the screen for the stops.
        body = Container(BoxLayout.y())
        body.add(self._peek).add(self._more)
        body.setScrollableY(True)
        body.setScrollVisible(False)
        self.add(BorderLayout.NORTH, self._grip)
        self.add(BorderLayout.CENTER, body)
        self._more.setHidden(True)

    def _clearOfTheDevice(self):
        # Keeps the content clear of what the device draws over the bottom of
        # the screen, by making the sheet's own padding at least that deep.
        #
        # Marking the sheet a safe area is not enough. A safe area is padded
        # while it is laid out, from where it then is; asked how tall it wants
        # to be before that, it answers without the padding, is given that
        # height, and then spends some of it on the padding after all -- which
        # came out of the last thing in the sheet. Padding that is there both
        # times cannot disagree with itself. The mark stays for the sides,
        # which do not change how tall the sheet is.
        style = self.getUnselectedStyle()
        now = style.getPaddingBottom()
        if now != self._madeUnder:
            # Styled again since: a change of theme, or of name.
            self._styledUnder = now
        safe = Display.getInstance().getDisplaySafeArea(Rectangle())
        covered = 0 if safe.getHeight() <= 0 else max(0, CN.getDisplayHeight() - safe.getY() - safe.getHeight())
        wanted = max(self._styledUnder, covered)
        if wanted != now:
            self.getAllStyles().setPaddingUnitBottom(Style.UNIT_TYPE_PIXELS)
            self.getAllStyles().setPaddingBottom(wanted)
        self._madeUnder = wanted

    def calcPreferredSize(self):
        self._clearOfTheDevice()
        size = super().calcPreferredSize()
        # Never taller than most of the screen, so some map stays in view and
        # ``more`` scrolls inside the rest.
        most = CN.getDisplayHeight() * 85 // 100
        if size.getHeight() > most:
            size.setHeight(most)
        return size

    def layoutContainer(self):
        self._clearOfTheDevice()
        super().layoutContainer()

    def peek(self):
        return self._peek

    def more(self):
        return self._more

    def reset(self):
        """Empties the sheet, for the next thing it will show."""
        self._peek.removeAll()
        self._more.removeAll()

    def ready(self, open):
        """The sheet has been filled: lays it out. ``open`` is whether to show
        ``more`` straight away."""
        extra = self._more.getComponentCount() > 0
        self._grip.handle(extra)
        self._expanded = extra and open
        self._more.setHidden(not self._expanded)
        parent = self.getParent()
        if parent is not None:
            parent.revalidate()

    def isExpanded(self):
        return self._expanded

    def setExpanded(self, wanted):
        if wanted == self._expanded or self._more.getComponentCount() == 0:
            return
        self._expanded = wanted
        self._more.setHidden(not wanted)
        parent = self.getParent()
        if parent is not None:
            parent.animateLayout(180)


class _Grip(Component):
    """The handle: a short bar, pulled up or down, or tapped."""

    def __init__(self, sheet):
        super().__init__()
        self._sheet = sheet
        self._pressedY = 0
        self._pulled = False
        # Whether there is anything to pull the sheet up for. With nothing,
        # the handle is not drawn and still takes its room: without it the
        # first line of the sheet sat against the sheet's top edge.
        self._handle = False
        self.setUIID("WlGrip")
        self.setGrabsPointerEvents(True)

    def handle(self, wanted):
        if self._handle != wanted:
            self._handle = wanted
            self.setShouldCalcPreferredSize(True)

    def calcPreferredSize(self):
        style = self.getStyle()
        if self._handle:
            return Dimension(CN.convertToPixels(12.0), CN.convertToPixels(1.2) + style.getVerticalPadding())
        return Dimension(CN.convertToPixels(12.0), CN.convertToPixels(2.6))

    def paint(self, g):
        if not self._handle:
            return
        style = self.getStyle()
        width = CN.convertToPixels(10.0)
        height = CN.convertToPixels(1.2)
        g.setColor(style.getFgColor())
        g.setAntiAliased(True)
        g.fillRoundRect(self.getX() + (self.getWidth() - width) // 2,
                        self.getY() + (self.getHeight() - height) // 2, width, height, height, height)

    def pointerPressed(self, x, y):
        self._pressedY = y
        self._pulled = False

    def pointerDragged(self, x, y):
        # Far enough to be meant, and once for each pull.
        if not self._pulled and abs(y - self._pressedY) > CN.convertToPixels(2.0):
            self._pulled = True
            self._sheet.setExpanded(y < self._pressedY)

    def pointerReleased(self, x, y):
        if not self._pulled:
            self._sheet.setExpanded(not self._sheet.isExpanded())
