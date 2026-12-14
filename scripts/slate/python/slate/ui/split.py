"""A list and what was picked from it, side by side, on a wide window.

On a phone a row of a list opens its own screen. On a tablet on its side, a
desktop or a browser there is room for both, so the list keeps the left and the
row picked fills the right -- working down a list of members or accounts no
longer means going back to it each time. A screen asks ``layouts.wide()``
whether to make one; the detail is drawn by the same code that draws the
phone's screen, into ``detail()``."""
from java.com.codename1.ui import CN, Container
from java.com.codename1.ui.layouts import BorderLayout

from slate.ui import ui

# The width of the list, in millimetres.
_MASTER_MM = 110.0


class _Master(Container):
    def __init__(self):
        super().__init__(BorderLayout())

    def calcPreferredSize(self):
        size = super().calcPreferredSize()
        size.setWidth(CN.convertToPixels(_MASTER_MM))
        return size


class Split:
    def __init__(self, form, top, lst):
        """Lays ``top`` -- a search field, a row of filters -- and ``lst`` out
        on the left of ``form``, and the detail on the right."""
        self._detail = ui.page()
        self._picked = None
        master = _Master()
        master.setUIID("SvMaster")
        if top is not None:
            master.add(BorderLayout.NORTH, top)
        master.add(BorderLayout.CENTER, lst)
        self._detail.setName("detail")
        both = Container(BorderLayout())
        both.add(BorderLayout.WEST, master)
        both.add(BorderLayout.CENTER, self._detail)
        form.add(BorderLayout.CENTER, both)

    def detail(self):
        """Where the row picked is drawn."""
        return self._detail

    def hasPick(self):
        """Whether a row has been picked yet."""
        return self._picked is not None

    def pick(self, row):
        """Marks ``row`` as the one picked, and unmarks the last."""
        if self._picked is not None:
            self._picked.setUIID("SvRow")
        self._picked = row
        row.setUIID("SvRowPicked")
        row.getParent().repaint()

    def clear(self):
        """Forgets the row picked: the list was filled again."""
        self._picked = None
