# Developer guide, Python chapter. Transpiled and compiled with the demos
# so the guide's code cannot drift from what builds.

# tag::python-interop-python-subclass[]
from java.com.codename1.ui import Component, Form
from java.com.codename1.ui.geom import Dimension
from java.com.codename1.ui.layouts import BorderLayout


class Meter(Component):
    """A bar that fills to a fraction of its width."""

    def __init__(self, fraction):
        super().__init__()
        self.fraction = fraction
        self.setUIID("Meter")

    def calcPreferredSize(self):
        return Dimension(self.getWidth() or 200, 24)

    def paint(self, g):
        super().paint(g)
        g.setColor(0x2e7d32)
        g.fillRect(self.getX(), self.getY(), int(self.getWidth() * self.fraction), self.getHeight())

    def pointerReleased(self, x, y):
        self.fraction = (x - self.getAbsoluteX()) / max(1, self.getWidth())
        self.repaint()


def show_meter():
    form = Form("Meter", BorderLayout())
    form.add(BorderLayout.NORTH, Meter(0.3))
    form.show()
# end::python-interop-python-subclass[]
