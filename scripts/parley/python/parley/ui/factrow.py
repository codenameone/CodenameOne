"""One line of a record: what it is, and its value at the far side.

A row of two labels in a ``BorderLayout`` gives the value all the width it asks
for and the caption what is left, so a long value cut the caption to "Legal
nar" or "Veh". This row puts the two side by side while they fit, and
otherwise the caption on a line of its own with the value under it."""
from java.com.codename1.ui import CN, Container
from java.com.codename1.ui.geom import Dimension
from java.com.codename1.ui.layouts import Layout


def _outerWidth(c):
    return c.getPreferredW() + c.getStyle().getHorizontalMargins()


def _outerHeight(c):
    return c.getPreferredH() + c.getStyle().getVerticalMargins()


class _Rows(Layout):
    def __init__(self, row):
        super().__init__()
        self.row = row

    def layoutContainer(self, parent):
        row = self.row
        s = row.getStyle()
        left = s.getPaddingLeftNoRTL()
        top = s.getPaddingTop()
        room = row._inner(row.getWidth())
        stack = row._stacked(room)
        rtl = row.isRTL()
        cw = min(room, _outerWidth(row.caption))
        vw = min(room, _outerWidth(row.value))
        ch = _outerHeight(row.caption)
        vh = _outerHeight(row.value)
        cs = row.caption.getStyle()
        vs = row.value.getStyle()
        if stack:
            self._place(row.caption, left + room - cw if rtl else left, top, cw, ch, cs)
            self._place(row.value, left if rtl else left + room - vw, top + ch, vw, vh, vs)
        else:
            h = max(ch, vh)
            self._place(row.caption, left + room - cw if rtl else left, top + (h - ch) // 2, cw, ch, cs)
            self._place(row.value, left if rtl else left + room - vw, top + (h - vh) // 2, vw, vh, vs)
        if stack != row.plannedStacked:
            # The height was answered for another width.
            row.plannedStacked = stack

            def again():
                row.setShouldCalcPreferredSize(True)
                form = row.getComponentForm()
                if form is not None:
                    form.revalidate()

            CN.callSerially(again)

    def _place(self, c, x, y, w, h, st):
        c.setX(x + st.getMarginLeftNoRTL())
        c.setY(y + st.getMarginTop())
        c.setWidth(w - st.getHorizontalMargins())
        c.setHeight(h - st.getVerticalMargins())

    def getPreferredSize(self, parent):
        row = self.row
        s = row.getStyle()
        row.plannedStacked = row._stacked(row._roomOffered())
        ch = _outerHeight(row.caption)
        vh = _outerHeight(row.value)
        h = ch + vh if row.plannedStacked else max(ch, vh)
        if row.plannedStacked:
            w = max(_outerWidth(row.caption), _outerWidth(row.value))
        else:
            w = _outerWidth(row.caption) + CN.convertToPixels(3) + _outerWidth(row.value)
        return Dimension(w + s.getHorizontalPadding(), h + s.getVerticalPadding())


class FactRow(Container):
    def __init__(self, caption, value):
        super().__init__()
        self.caption = caption
        self.value = value
        # Whether the height last reported was the stacked one.
        self.plannedStacked = False
        value.setEndsWith3Points(True)
        self.setLayout(_Rows(self))
        self.add(caption)
        self.add(value)

    def _inner(self, width):
        return width - self.getStyle().getHorizontalPadding()

    def _stacked(self, room):
        # A gap the width of a space or two between the caption and its value.
        return _outerWidth(self.caption) + CN.convertToPixels(3) + _outerWidth(self.value) > room

    def _roomOffered(self):
        if self.getWidth() > 0:
            return self._inner(self.getWidth())
        parent = self.getParent()
        while parent is not None:
            if parent.getWidth() > 0:
                return self._inner(parent.getWidth() - parent.getStyle().getHorizontalPadding())
            parent = parent.getParent()
        return self._inner(CN.getDisplayWidth())
