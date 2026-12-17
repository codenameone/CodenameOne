# Python twin of graphics-java-052.
from java.com.codename1.ui import Component
from java.com.codename1.ui.geom import GeneralPath


class DrawingCanvas(Component):
    def __init__(self):
        super().__init__()
        self.p = GeneralPath()
        self.lastX = -1.0
        self.lastY = -1.0

    # tag::graphics-java-052[]
    def addPoint(self, x, y):
        if self.lastX == -1:
            # this is the first point... Don't draw a line yet
            self.p.moveTo(x, y)
        else:
            self.p.lineTo(x, y)
        self.lastX = x
        self.lastY = y

        self.repaint()
    # end::graphics-java-052[]
