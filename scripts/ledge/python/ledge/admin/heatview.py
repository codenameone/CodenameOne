"""A level drawn small with its own tiles, and a glow on every tile where
players died: the brighter, the more deaths."""
from java.com.codename1.ui import CN, Component
from java.com.codename1.ui.geom import Dimension
from java.com.codenameone.examples.ledge.levels import LevelPack

from ledge.play.ledgeart import LedgeArt
from ledge.ui import ui


class HeatView(Component):
    def __init__(self, map):
        super().__init__()
        index = LevelPack.indexOf(map.level())
        self._grid = LevelPack.load(index).createWorld(1).getGrid()
        self._art = LedgeArt(LevelPack.THEMES[index])
        self._counts = [0] * (self._grid.getCols() * self._grid.getRows())
        cells = "" if map.cells() is None else map.cells()
        at = 0
        i = 0
        while at < len(cells) and i < len(self._counts):
            comma = cells.find(",", at)
            one = cells[at:] if comma < 0 else cells[at:comma]
            try:
                self._counts[i] = int(one.strip())
            except ValueError:
                self._counts[i] = 0
            i += 1
            at = len(cells) if comma < 0 else comma + 1
        m = 0
        for c in self._counts:
            m = max(m, c)
        self._max = m
        self.setName("heatmap")
        self.setUIID("Container")

    def _top(self):
        """The first row with anything in it: the empty sky above a level is
        not drawn."""
        grid = self._grid
        for r in range(grid.getRows()):
            for c in range(grid.getCols()):
                if grid.get(c, r) != 0 or self._counts[r * grid.getCols() + c] > 0:
                    return max(0, r - 1)
        return 0

    def _cell(self):
        return max(6, ui.mm(2.2))

    def _perStrip(self):
        """Columns per strip: a long level is wrapped into strips stacked down
        the screen, so all of it is in view at a scale where a spike reads."""
        if CN.isDesktop():
            width = min(CN.getDisplayWidth(), ui.desktopPage(CN.getDisplayWidth()))
        else:
            width = CN.getDisplayWidth()
        return max(8, (width - ui.mm(4)) // self._cell())

    def _strips(self):
        return (self._grid.getCols() + self._perStrip() - 1) // self._perStrip()

    def _stripHeight(self):
        return (self._grid.getRows() - self._top()) * self._cell() + ui.mm(2)

    def calcPreferredSize(self):
        return Dimension(self._perStrip() * self._cell(), self._strips() * self._stripHeight())

    def paint(self, g):
        grid = self._grid
        ts = self._cell()
        per = self._perStrip()
        top = self._top()
        rows = grid.getRows() - top
        mx = self._max
        for s in range(self._strips()):
            c0 = s * per
            c1 = min(grid.getCols(), c0 + per)
            x0 = self.getX()
            y0 = self.getY() + s * self._stripHeight()
            g.setColor(0x9fd0ea)
            g.fillRect(x0, y0, (c1 - c0) * ts, rows * ts)
            for r in range(top, grid.getRows()):
                for c in range(c0, c1):
                    img = self._art.tile(grid, c, r)
                    if img is not None:
                        g.drawImage(img, x0 + (c - c0) * ts, y0 + (r - top) * ts, ts, ts)
            if mx == 0:
                continue
            # a glow stays inside its own strip
            clip = g.getClip()
            g.clipRect(x0, y0, (c1 - c0) * ts, rows * ts)
            g.setAntiAliased(True)
            for r in range(top, grid.getRows()):
                for c in range(c0, c1):
                    n = self._counts[r * grid.getCols() + c]
                    if n == 0:
                        continue
                    # a soft glow in two passes: a wide red halo, then a hot core
                    halo = ts * (8 + 12 * n // mx) // 10
                    cx = x0 + (c - c0) * ts + ts // 2
                    cy = y0 + (r - top) * ts + ts // 2
                    g.setColor(0xff3b2f)
                    g.setAlpha(70 + 90 * n // mx)
                    g.fillArc(cx - halo, cy - halo, halo * 2, halo * 2, 0, 360)
                    g.setColor(0xffd23f)
                    g.setAlpha(140 + 115 * n // mx)
                    g.fillArc(cx - halo // 2, cy - halo // 2, halo, halo, 0, 360)
            g.setAlpha(255)
            g.setClip(clip)
