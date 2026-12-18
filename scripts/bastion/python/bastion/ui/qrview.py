"""A QR code drawn module by module, black on white with its quiet zone,
whatever the theme."""
from java.com.codename1.ui import CN, Component
from java.com.codename1.ui.geom import Dimension

_QUIET = 4


class QrView(Component):
    def __init__(self, code):
        super().__init__()
        self.code = code
        self.setUIID("BnQr")

    def calcPreferredSize(self):
        side = min(CN.convertToPixels(45.0), CN.getDisplayWidth() * 3 // 4)
        return Dimension(side, side)

    def paint(self, g):
        size = self.code.size()
        modules = size + _QUIET * 2
        side = min(self.getWidth(), self.getHeight())
        cell = max(1, side // modules)
        drawn = cell * modules
        left = self.getX() + (self.getWidth() - drawn) // 2
        top = self.getY() + (self.getHeight() - drawn) // 2
        g.setColor(0xffffff)
        g.fillRect(left, top, drawn, drawn)
        g.setColor(0x000000)
        for y in range(size):
            for x in range(size):
                if self.code.isDark(x, y):
                    g.fillRect(left + (x + _QUIET) * cell, top + (y + _QUIET) * cell, cell, cell)
