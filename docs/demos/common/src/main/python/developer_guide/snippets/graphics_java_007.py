# Python twin of graphics-java-007.
from java.com.codename1.ui import Component, Stroke
from java.com.codename1.ui.geom import GeneralPath


# tag::graphics-java-007[]
class DrawingCanvas(Component):
    def __init__(self):
        super().__init__()
        self.p = GeneralPath()
        self.strokeColor = 0x0000ff
        self.strokeWidth = 10

    def addPoint(self, x, y):
        # To be written
        pass

    def paintBackground(self, g):
        super().paintBackground(g)
        stroke = Stroke(self.strokeWidth, Stroke.CAP_BUTT, Stroke.JOIN_ROUND, 1.0)
        g.setColor(self.strokeColor)

        # Draw the shape
        g.drawShape(self.p, stroke)

    def pointerPressed(self, x, y):
        self.addPoint(x - self.getParent().getAbsoluteX(), y - self.getParent().getAbsoluteY())
# end::graphics-java-007[]
