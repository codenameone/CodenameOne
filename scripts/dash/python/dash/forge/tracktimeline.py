"""A level laid out flat: a row across all lanes, a row per lane, the
pieces placed along them and the camera cues underneath. Tapping it applies
the current tool where the tap landed."""
from java.com.codename1.ui import CN, Component, Font
from java.com.codename1.ui.geom import Dimension
from java.com.codenameone.examples.dash.rules import Clearance, PickupKind, Placement, Track, ViewMode

_STEP_METRES = 5


def modeName(m):
    return "2D" if m == ViewMode.SIDE_2D else "Top" if m == ViewMode.TOP_DOWN else "3D"


class TrackTimeline(Component):
    def __init__(self, level, catalog):
        super().__init__()
        self._level = level
        self._catalog = catalog
        self._tool = None
        self._changed = None
        self._pressX = 0
        self._pressY = 0
        self.setUIID("Timeline")
        self.setFocusable(True)
        self.setName("timeline")

    def setTool(self, tool):
        """``tool(level, metres, lane)`` answers whether it changed the level."""
        self._tool = tool

    def setChanged(self, changed):
        self._changed = changed

    def _ppm(self):
        return max(4, CN.convertToPixels(1.6))

    def _rowH(self):
        return CN.convertToPixels(6)

    def _lanes(self):
        return max(1, self._level.lanes)

    def _metres(self):
        level = self._level
        end = level.length // Track.UNIT if level.length > 0 else 0
        for p in level.placements:
            end = max(end, p.z // Track.UNIT + 40)
        for c in level.cues:
            end = max(end, c.at // Track.UNIT + 40)
        return max(end, 200)

    def calcPreferredSize(self):
        return Dimension(self._metres() * self._ppm() + self._rowH(), self._rowH() * (self._lanes() + 2))

    def paint(self, g):
        level = self._level
        x0 = self.getX()
        y0 = self.getY()
        ppm = self._ppm()
        rh = self._rowH()
        lanes = self._lanes()
        metres = self._metres()
        w = metres * ppm
        g.setColor(0x1d2233)
        g.fillRect(x0, y0, w + rh, rh * (lanes + 2))
        g.setFont(Font.createSystemFont(Font.FACE_SYSTEM, Font.STYLE_PLAIN, Font.SIZE_SMALL))
        for r in range(lanes + 1):
            g.setColor(0x2b3350 if r == 0 else 0x252b40 if r % 2 == 0 else 0x2a3148)
            g.fillRect(x0, y0 + r * rh, w + rh, rh - 1)
        for m in range(0, metres + 1, 10):
            g.setColor(0x5a6488 if m % 50 == 0 else 0x3a4262)
            g.drawLine(x0 + m * ppm, y0, x0 + m * ppm, y0 + rh * (lanes + 1))
            if m % 50 == 0:
                g.setColor(0xaab4d8)
                g.drawString(str(m) + " m", x0 + m * ppm + 2, y0 + rh * (lanes + 1) + 2)
        if level.length > 0:
            g.setColor(0xffffff)
            g.fillRect(x0 + level.length // Track.UNIT * ppm, y0, 3, rh * (lanes + 1))
        for p in level.placements:
            px = x0 + p.z // Track.UNIT * ppm
            row = 0 if p.lane == Placement.ALL_LANES else 1 + min(p.lane, lanes - 1)
            o = self._catalog.obstacle(p.defId)
            width = ppm * 2 if o is None else max(ppm, o.depth // Track.UNIT * ppm)
            g.setColor(self._color(p.defId))
            if row == 0:
                g.fillRect(px, y0 + 2, width, rh * (lanes + 1) - 4)
                g.setColor(0x000000)
            elif o is None:
                g.fillArc(px, y0 + row * rh + rh // 4, rh // 2, rh // 2, 0, 360)
            else:
                g.fillRect(px, y0 + row * rh + 3, width, rh - 6)
        for c in level.cues:
            cx = x0 + c.at // Track.UNIT * ppm
            by = y0 + rh * (lanes + 1)
            g.setColor(0xffd34d)
            g.drawLine(cx, y0, cx, by + rh)
            bw = max(ppm, c.blendMillis // Track.UNIT * ppm)
            g.setAlpha(90)
            g.fillRect(cx, by, bw, rh // 2)
            g.setAlpha(255)
            g.drawString(modeName(c.mode), cx + 3, by + rh // 2)

    def _color(self, defId):
        o = self._catalog.obstacle(defId)
        if o is not None:
            if o.clearance == Clearance.JUMP:
                return 0x101018 if o.height == 0 else 0xff9a3c
            return 0xe0405a if o.clearance == Clearance.SLIDE else 0x4a78c8
        k = self._catalog.pickup(defId)
        return 0xffcc33 if k is not None and k.kind == PickupKind.COIN else 0x3ce0ff

    def pointerPressed(self, x, y):
        super().pointerPressed(x, y)
        self._pressX = x
        self._pressY = y

    def pointerReleased(self, x, y):
        super().pointerReleased(x, y)
        slop = CN.convertToPixels(2)
        if self._tool is None or abs(x - self._pressX) > slop or abs(y - self._pressY) > slop:
            return
        lx = x - self.getAbsoluteX() + self.getScrollX()
        ly = y - self.getAbsoluteY() + self.getScrollY()
        metres = (lx // self._ppm()) // _STEP_METRES * _STEP_METRES
        row = ly // self._rowH()
        lane = Placement.ALL_LANES if row == 0 else min(self._lanes() - 1, row - 1)
        if self._tool(self._level, metres, lane):
            self.setShouldCalcPreferredSize(True)
            self.getParent().revalidateLater()
            self.repaint()
            if self._changed is not None:
                self._changed()
