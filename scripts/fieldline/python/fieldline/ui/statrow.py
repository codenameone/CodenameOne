"""A row of dashboard numbers, each over its caption, sized as one thing.

A label asked to fit its own text decides alone and after the fact: it
changes its font once it has been given a width, by which time the tile
around it has its height from the font it had before, and its neighbour has
decided something else. The result was a row whose numbers were three sizes
and whose captions were cut off, or pushed out of the tile.

So the row decides, before it lays its tiles out and from the width it really
has: one size for every number, the largest at which the longest fits, and
one for every caption, which goes onto a second line before it is made any
smaller.
"""
import math

from java.com.codename1.ui import CN, Container
from java.com.codename1.ui.layouts import BoxLayout, GridLayout

from fieldline.ui import lang

# The smallest a number and a caption are drawn, in millimetres.
_SMALLEST_VALUE = 2.6
_SMALLEST_CAPTION = 1.9


def _plain(text, uiid):
    from fieldline.ui import ui
    return ui.plain(text, uiid)


class StatRow(Container):
    def __init__(self, columns):
        super().__init__(GridLayout(1, columns))
        self._columns = columns
        self._tiles = []
        self._laidOutAt = 0
        self._fitted = ""
        self._planned = ""
        self._correcting = False

    def stat(self, value, caption, name):
        """Adds a number: ``value`` as it is, over ``caption`` in the user's
        language. The number's label is called ``name``."""
        tile = _Tile(value, lang.tr(caption), name)
        self._tiles.append(tile)
        self.add(tile)
        return self

    def clear(self):
        """Takes every number out, for a row that is filled again."""
        self._tiles = []
        self.removeAll()

    def calcPreferredSize(self):
        # Asked how tall it is before it knows how wide: answered for the
        # width it last had, or the room its nearest sized ancestor offers.
        self._fit(self._laidOutAt if self._laidOutAt > 0 else self._roomOffered())
        self._planned = self._fitted
        return super().calcPreferredSize()

    def layoutContainer(self):
        width = self.getWidth()
        if width > 0:
            self._laidOutAt = width
            self._fit(width)
            if self._fitted != self._planned and not self._correcting:
                # The height was answered for another width, and the tiles are
                # a different height at this one.
                self._correcting = True

                def again():
                    self._correcting = False
                    self.setShouldCalcPreferredSize(True)
                    form = self.getComponentForm()
                    if form is not None:
                        form.revalidate()

                CN.callSerially(again)
        super().layoutContainer()

    def _roomOffered(self):
        parent = self.getParent()
        while parent is not None:
            if parent.getWidth() > 0:
                return parent.getWidth() - parent.getStyle().getHorizontalPadding()
            parent = parent.getParent()
        return CN.getDisplayWidth()

    def _fit(self, width):
        if not self._tiles or width <= 0:
            return
        across = min(self._columns, len(self._tiles))
        first = self._tiles[0]
        room = ((width - self.getStyle().getHorizontalPadding()) // across
                - first.getStyle().getHorizontalPadding()
                - first.getStyle().getHorizontalMargins())
        if room <= 0:
            return
        value = 1.0
        caption = 1.0
        for tile in self._tiles:
            value = min(value, _share(room - tile.value.sides(), tile.value.width(tile.number)))
            tile.split(room - tile.upper.sides())
            caption = min(caption, _share(room - tile.upper.sides(), tile.widest()))
        made = []
        for tile in self._tiles:
            made.append(str(tile.value.scale(value, _SMALLEST_VALUE)) + "/")
            made.append(str(tile.upper.scale(caption, _SMALLEST_CAPTION)) + "/")
            tile.lower.scale(caption, _SMALLEST_CAPTION)
            made.append(str(tile.show()) + " ")
        self._fitted = "".join(made)


def _share(room, needed):
    # The part of its full size at which text ``needed`` pixels wide fits
    # ``room``.
    return 1.0 if needed <= room or needed <= 0 else max(0.0, float(room)) / float(needed)


class _Tile(Container):
    """One number over its caption."""

    def __init__(self, number, caption, name):
        super().__init__(BoxLayout.y())
        self.setUIID("WlStat")
        self.number = number or ""
        self.caption = caption or ""
        self.value = _Sized(_plain(self.number, "WlStatValue"))
        self.value.label.setName(name)
        self.upper = _Sized(_plain(self.caption, "WlStatLabel"))
        self.lower = _Sized(_plain("", "WlStatLabel"))
        self.top = self.caption
        self.bottom = ""
        self.add(self.value.label).add(self.upper.label).add(self.lower.label)
        self.show()

    def split(self, room):
        """Puts the caption on one line if ``room`` holds it, and otherwise on
        two, broken at the space that leaves the longer line shortest."""
        self.top = self.caption
        self.bottom = ""
        whole = self.upper.width(self.caption)
        if whole <= room:
            return
        best = whole
        at = self.caption.find(" ")
        while at > 0:
            before = self.caption[:at]
            after = self.caption[at + 1:]
            longer = max(self.upper.width(before), self.upper.width(after))
            if longer < best:
                best = longer
                self.top = before
                self.bottom = after
            at = self.caption.find(" ", at + 1)

    def widest(self):
        return max(self.upper.width(self.top), self.upper.width(self.bottom))

    def show(self):
        """Writes the lines decided by split(); answers how many there are."""
        if self.top != self.upper.label.getText():
            self.upper.label.setText(self.top)
        if self.bottom != self.lower.label.getText():
            self.lower.label.setText(self.bottom)
        second = len(self.bottom) > 0
        if self.lower.label.isHidden() == second:
            self.lower.label.setHidden(not second)
            self.lower.label.setVisible(second)
        return 2 if second else 1


class _Sized:
    """A label and the font its style gave it, which is the size it is drawn
    at when there is room. The style is asked again every time, because a
    label is restyled under us: the desktop console gives it another name,
    and a change of theme gives it another font."""

    def __init__(self, label):
        self.label = label
        self._styled = None
        self._applied = None
        self._appliedPixels = 0

    def _styledFont(self):
        now = self.label.getUnselectedStyle().getFont()
        if now is not self._applied or self._styled is None:
            self._styled = now
            self._applied = now
            self._appliedPixels = int(round(now.getPixelSize()))
        return self._styled

    def sides(self):
        style = self.label.getUnselectedStyle()
        return style.getHorizontalPadding() + style.getHorizontalMargins()

    def width(self, text):
        """How wide ``text`` is at the full size."""
        return 0 if not text else self._styledFont().stringWidth(text)

    def scale(self, share, smallest):
        """Draws the label at ``share`` of its full size, and never smaller
        than ``smallest`` millimetres; answers the size in pixels."""
        full = self._styledFont()
        most = int(round(full.getPixelSize()))
        if most <= 0:
            # Not a font that can be drawn at another size.
            return 0
        least = min(most, CN.convertToPixels(float(smallest)))
        pixels = most if share >= 1.0 else max(least, int(math.floor(most * share)))
        if pixels != self._appliedPixels:
            self._applied = full if pixels == most else full.derive(float(pixels), full.getStyle())
            self._appliedPixels = pixels
            self.label.getAllStyles().setFont(self._applied)
        return pixels
