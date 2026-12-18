# Python twin of graphics-java-026.
from java.com.codename1.ui import Component


# tag::graphics-java-026[]
class RectangleComponent(Component):
    def paint(self, g):
        g.setColor(0x0000ff)
        g.drawRect(self.getX() + 5, self.getY() + 5, self.getWidth() - 10, self.getHeight() - 10)
# end::graphics-java-026[]
