# Python twin of graphics-java-001.
from java.com.codename1.ui import Component, Form
from java.com.codename1.ui.layouts import BorderLayout


# tag::graphics-java-001[]
class HiWorld(Component):
    def paint(self, g):
        # red color
        g.setColor(0xff0000)

        # paint the screen in red
        g.fillRect(self.getX(), self.getY(), self.getWidth(), self.getHeight())

        # draw hi world in white text in the top left corner of the screen
        g.setColor(0xffffff)
        g.drawString("Hi World", self.getX(), self.getY())


def snippet():
    # hide the title
    hi = Form("", BorderLayout())
    hi.add(BorderLayout.CENTER, HiWorld())
    hi.show()
# end::graphics-java-001[]
