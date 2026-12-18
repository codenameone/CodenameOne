"""A row of figures and what each counts, that fits its width.

Each tile is a figure over its caption. The figures are the point of a
dashboard, and they are short, but a currency code or a thousands separator
makes one a few characters longer, and a caption in another language can be
twice as long as the English one. Rather than cut a figure to "3,339 G...",
the row shrinks the type of every tile by the same amount until the widest
still fits, splits a caption onto two lines where it has a space to split at,
and only then lets it get smaller."""
import math

from java.com.codename1.ui import CN, Container
from java.com.codename1.ui.layouts import BoxLayout, GridLayout

from parley.ui import lang, ui

_SMALLEST_VALUE = 2.6
_SMALLEST_CAPTION = 1.9


def _round(value):
    return int(math.floor(value + 0.5))


class _Sized:
    """A label whose font can be scaled down to fit."""

    def __init__(self, label):
        self.label = label
        self._styled = None
        self._applied = None
        self._appliedPixels = 0

    def styled(self):
        now = self.label.getUnselectedStyle().getFont()
        if now is not self._applied or self._styled is None:
            self._styled = now
            self._applied = now
            self._appliedPixels = _round(now.getPixelSize())
        return self._styled

    def sides(self):
        s = self.label.getUnselectedStyle()
        return s.getHorizontalPadding() + s.getHorizontalMargins()

    def width(self, words):
        return 0 if len(words) == 0 else self.styled().stringWidth(words)

    def scale(self, share, smallest):
        full = self.styled()
        most = _round(full.getPixelSize())
        if most <= 0:
            # Not a font that can be drawn at another size.
            return 0
        least = min(most, CN.convertToPixels(smallest))
        pixels = most if share >= 1.0 else max(least, int(math.floor(most * share)))
        if pixels != self._appliedPixels:
            self._applied = full if pixels == most else full.derive(pixels, full.getStyle())
            self._appliedPixels = pixels
            self.label.getAllStyles().setFont(self._applied)
        return pixels


class _Tile(Container):
    def __init__(self, number, caption, name):
        super().__init__(BoxLayout.y())
        self.setUIID("PlStat")
        self.number = "" if number is None else number
        self.caption = "" if caption is None else caption
        self.value = _Sized(ui.plain(self.number, "PlStatValue"))
        self.value.label.setName(name)
        self.upper = _Sized(ui.plain(self.caption, "PlStatLabel"))
        self.lower = _Sized(ui.plain("", "PlStatLabel"))
        self.top = self.caption
        self.bottom = ""
        self.add(self.value.label).add(self.upper.label).add(self.lower.label)
        self.show()

    def split(self, room):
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
        if self.top != self.upper.label.getText():
            self.upper.label.setText(self.top)
        if self.bottom != self.lower.label.getText():
            self.lower.label.setText(self.bottom)
        second = len(self.bottom) > 0
        if self.lower.label.isHidden() == second:
            self.lower.label.setHidden(not second)
            self.lower.label.setVisible(second)
        return 2 if second else 1


class StatRow(Container):
    def __init__(self, columns):
        super().__init__(GridLayout(1, columns))
        self.columns = columns
        self.tiles = []
        self.laidOutAt = 0
        self.fitted = ""
        self.planned = ""
        self.correcting = False

    def stat(self, value, caption, name):
        tile = _Tile(value, lang.tr(caption), name)
        self.tiles.append(tile)
        self.add(tile)
        return self

    def clear(self):
        self.tiles = []
        self.removeAll()

    def calcPreferredSize(self):
        # Asked how tall it is before it knows how wide: answered for the width
        # it last had, or the room its nearest sized ancestor offers.
        self._fit(self.laidOutAt if self.laidOutAt > 0 else self._roomOffered())
        self.planned = self.fitted
        return super().calcPreferredSize()

    def layoutContainer(self):
        width = self.getWidth()
        if width > 0:
            self.laidOutAt = width
            self._fit(width)
            if self.fitted != self.planned and not self.correcting:
                # The height was answered for another width, and the tiles are
                # a different height at this one.
                self.correcting = True

                def again():
                    self.correcting = False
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
        if not self.tiles or width <= 0:
            return
        across = min(self.columns, len(self.tiles))
        first = self.tiles[0]
        room = ((width - self.getStyle().getHorizontalPadding()) // across
                - first.getStyle().getHorizontalPadding() - first.getStyle().getHorizontalMargins())
        if room <= 0:
            return
        value = 1.0
        caption = 1.0
        for tile in self.tiles:
            value = min(value, _share(room - tile.value.sides(), tile.value.width(tile.number)))
            tile.split(room - tile.upper.sides())
            caption = min(caption, _share(room - tile.upper.sides(), tile.widest()))
        made = []
        for tile in self.tiles:
            made.append(str(tile.value.scale(value, _SMALLEST_VALUE)) + "/")
            made.append(str(tile.upper.scale(caption, _SMALLEST_CAPTION)) + "/")
            tile.lower.scale(caption, _SMALLEST_CAPTION)
            made.append(str(tile.show()) + " ")
        self.fitted = "".join(made)


def _share(room, needed):
    return 1.0 if needed <= room or needed <= 0 else max(0.0, room) / float(needed)
