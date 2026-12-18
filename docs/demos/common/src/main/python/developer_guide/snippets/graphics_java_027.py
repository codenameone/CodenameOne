# Python twin of graphics-java-027.
from java.com.codename1.ui import Component
from java.com.codename1.ui.geom import Dimension
from java.java.lang import Math


# tag::graphics-java-027[]
class RectangleComponent(Component):
    def calcPreferredSize(self):
        return Dimension(250, 250)

    def paint(self, g):
        angle = Math.PI / 4.0
        g.setColor(0x0000ff)
        g.rotate(angle)
        g.drawRect(self.getX() + 5, self.getY() + 5, self.getWidth() - 10, self.getHeight() - 10)
        g.rotate(-angle)
# end::graphics-java-027[]
