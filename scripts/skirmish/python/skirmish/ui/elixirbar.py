"""The elixir meter under the hand. The trough is the ``ElixirBar`` UIID and
the liquid the ``ElixirFill`` UIID, both from ``theme.css``, so a fork
recolours or re-textures the meter without touching this class. Whole units
are marked with notches, the way a player counts them."""
from java.com.codename1.ui import CN, Component
from java.com.codename1.ui.geom import Dimension
from java.com.codename1.ui.plaf import UIManager
from java.com.codenameone.examples.skirmish.rules import PlayerState


class ElixirBar(Component):
    def __init__(self):
        super().__init__()
        self._elixir = 0
        self.setUIID("ElixirBar")
        self.setName("elixir")

    def setElixir(self, value):
        if value != self._elixir:
            self._elixir = value
            self.repaint()

    def elixir(self):
        return self._elixir

    def paint(self, g):
        s = self.getStyle()
        x = self.getX() + s.getPaddingLeftNoRTL()
        y = self.getY() + s.getPaddingTop()
        w = self.getWidth() - s.getHorizontalPadding()
        h = self.getHeight() - s.getVerticalPadding()
        full = w * self._elixir // PlayerState.MAX_ELIXIR
        fill = UIManager.getInstance().getComponentStyle("ElixirFill")
        g.setColor(fill.getBgColor())
        g.fillRoundRect(x, y, full, h, h, h)
        g.setColor(fill.getFgColor())
        for i in range(1, 10):
            nx = x + w * i // 10
            g.drawLine(nx, y + h // 4, nx, y + h - h // 4)

    def calcPreferredSize(self):
        return Dimension(CN.convertToPixels(40), CN.convertToPixels(3))
