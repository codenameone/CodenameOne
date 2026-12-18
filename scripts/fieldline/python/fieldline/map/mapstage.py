"""A map that fills the screen, and what floats over it.

From the top: a shade under the status bar, so the clock stays readable over
any map; a bar with a round button at its start and whatever the screen puts
beside it -- a search card, a status; a chip for one short fact. At the
bottom: round buttons at the end of the screen, and under them the
BottomSheet.

Under the chip, when there is something to say about where the device is:
that its position was refused, cannot be had, or is slow to come. It is a
button, and pressing it asks again; the map and everything else stay as
usable as they were, standing on the demo city in the meantime. See locator.

The map is one layer and all of that is another. The parts of the upper layer
with nothing in them take no touches, so the map under them is dragged and
pinched as if nothing were there.
"""
from java.com.codename1.ui import Button, CN, Component, Container, FontImage
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout, FlowLayout, LayeredLayout

from fieldline.map import locator, maps
from fieldline.ui import ui
from fieldline.ui.bottomsheet import BottomSheet


class _Layers(Container):
    def __init__(self, stage):
        super().__init__(LayeredLayout())
        self._stage = stage

    def initComponent(self):
        super().initComponent()

        # After this screen is up: an answer that is already known is told at
        # once, and telling it lays the screen out.
        def later():
            if self.isInitialized():
                locator.watch(self._stage._watcher)

        CN.callSerially(later)

    def deinitialize(self):
        locator.unwatch(self._stage._watcher)
        super().deinitialize()


class MapStage:
    def __init__(self, center, zoom, lead):
        """``lead`` is the round button at the start of the bar: the menu on a
        home screen, the way back on any other."""
        self.map = maps.create(center, zoom)
        self._north = Container(BoxLayout.y())
        self._south = Container(BoxLayout.y())
        self._header = Container(BorderLayout())
        self._chips = Container(FlowLayout(Component.CENTER))
        self._side = Container(FlowLayout(Component.RIGHT))
        self._chip = ui.chip("", None)
        self._notice = Button("", "WlChip")
        self._notices = Container(FlowLayout(Component.CENTER))
        # Kept once, so that watching and unwatching name the same callable.
        self._watcher = self._locationChanged
        self._located = None
        self._everLocated = False
        # Whether the search under way was asked for with the notice, and so
        # deserves to be seen to be under way.
        self._asked = False
        self._sheet = BottomSheet()
        # Counts the times the camera was sent somewhere, so that a framing
        # put off until after a layout can tell it has been overtaken.
        self._framed = 0

        shade = Container(BoxLayout.y())
        shade.setUIID("WlStatusShade")
        # All of its height is the inset the device asks to be kept clear, so
        # it is exactly as tall as the status bar and absent where there is
        # none to cover.
        shade.setSafeArea(True)
        bar = Container(BorderLayout())
        bar.setUIID("WlMapBar")
        bar.add(BorderLayout.WEST, FlowLayout.encloseCenterMiddle(lead))
        bar.add(BorderLayout.CENTER, self._header)
        self._chip.setName("chip")
        self._chip.setHidden(True)
        self._chips.add(self._chip)
        self._notice.setName("locationNotice")
        FontImage.setMaterialIcon(self._notice, FontImage.MATERIAL_LOCATION_OFF, 3.2)

        def retry(e):
            self._asked = True
            locator.retry()

        self._notice.addActionListener(retry)
        self._notices.setHidden(True)
        self._notices.add(self._notice)
        self._north.add(shade).add(bar).add(self._chips).add(self._notices)
        self._south.add(self._side).add(self._sheet)
        floating = Container(BorderLayout())
        floating.add(BorderLayout.NORTH, self._north)
        floating.add(BorderLayout.SOUTH, self._south)
        self._layers = _Layers(self)
        self._layers.add(self.map).add(floating)

    def whenLocated(self, listener):
        """Has ``listener(where, first)`` told where the device is; ``first`` is
        whether this is the first position this map has had -- the moment to
        move the camera, which later ones must not, since by then the user may
        be looking at somewhere else. Until it is, the screen has
        locator.here(), which is the demo city when nothing better is known."""
        self._located = listener

    def _locationChanged(self, state, where):
        words = None
        if state == locator.FOUND:
            first = not self._everLocated
            self._everLocated = True
            if self._located is not None:
                self._located(where, first)
        elif state == locator.DENIED:
            words = "Location is turned off. Try again"
        elif state == locator.UNAVAILABLE:
            words = "Can't find your location. Try again"
        elif state == locator.SLOW:
            words = "Still looking for your location. Try again"
        elif state == locator.SEARCHING and self._asked:
            words = "Looking for your location..."
        if state != locator.SEARCHING:
            self._asked = False
        none = words is None
        if not none:
            self._notice.setText(words)
        if self._notices.isHidden() != none or not none:
            self._notices.setHidden(none)
            self._north.revalidate()

    def layers(self):
        """The map with everything over it, to add to a screen."""
        return self._layers

    def sheet(self):
        return self._sheet

    def header(self, content):
        """Puts ``content`` beside the round button at the top, in place of
        what was there; None leaves the place empty."""
        self._header.removeAll()
        if content is not None:
            self._header.add(BorderLayout.CENTER, content)
        self._north.revalidate()

    def addRound(self, glyph, name, onClick):
        """Adds a round button above the sheet: recentre, and the like."""
        button = ui.round(glyph, name, lambda e: onClick())
        self._side.add(button)
        return button

    def chip(self, words, glyph=None):
        """Shows ``words`` in the chip under the bar; None or empty takes the
        chip away."""
        none = not words
        if not none:
            self._chip.setText(words)
            if glyph is not None:
                FontImage.setMaterialIcon(self._chip, glyph, 3.2)
        if self._chip.isHidden() != none or not none:
            self._chip.setHidden(none)
            self._north.revalidate()

    def frame(self, *points):
        """Moves the camera so that ``points`` are all in the part of the map
        nothing covers.

        Twice, the second time after the screen has been laid out again: this
        is asked for while the sheet is being filled, when the sheet is still
        as tall as what it showed before."""
        self._framed += 1
        asked = self._framed
        self._fit(points)

        def again():
            # Not if the camera has been sent somewhere else since.
            if asked == self._framed:
                self._layers.revalidate()
                self._fit(points)

        CN.callSerially(again)

    def center(self, where, zoom):
        """Puts ``where`` in the middle of the map, in place of whatever was
        being framed."""
        self._framed += 1
        self.map.moveCamera(where, zoom)

    def _fit(self, points):
        # The chip counts whether it is showing or not: it comes and goes with
        # what the screen says over the map, and the pins must not end up
        # under it.
        top = self._north.getHeight() + (CN.convertToPixels(9.0) if self._chip.isHidden() else 0)
        bottom = max(self._south.getHeight(), self._south.getPreferredH())
        if self.map.getHeight() > 0 and bottom == 0:
            # Asked before the first layout: the sheet will take about this.
            bottom = self.map.getHeight() * 2 // 5
        # A little over, so a pin at the edge is not half under the sheet.
        margin = CN.convertToPixels(4.0)
        maps.frame(self.map, top + margin, bottom + margin, *points)
