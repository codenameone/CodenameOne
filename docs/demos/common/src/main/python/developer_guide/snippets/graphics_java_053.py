# Python twin of graphics-java-053.
from java.com.codename1.ui import Component
from java.com.codename1.ui.geom import GeneralPath


class DrawingCanvas(Component):
    def __init__(self):
        super().__init__()
        self.p = GeneralPath()
        self.lastX = -1.0
        self.lastY = -1.0
        self.odd = True

    # tag::graphics-java-053[]
    def addPoint(self, x, y):
        if self.lastX == -1:
            self.p.moveTo(x, y)

        else:
            controlX = self.lastX if self.odd else x
            controlY = y if self.odd else self.lastY
            self.p.quadTo(controlX, controlY, x, y)
        self.odd = not self.odd
        self.lastX = x
        self.lastY = y
        self.repaint()
    # end::graphics-java-053[]
