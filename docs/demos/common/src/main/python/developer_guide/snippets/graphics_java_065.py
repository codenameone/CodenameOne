# Python twin of graphics-java-065.
from java.com.codename1.ui import Component, Form
from java.com.codename1.ui.layouts import BorderLayout


class RectangleComponent(Component):
    # the rotated rectangle of graphics-java-027; its drawing is elided here
    pass


# tag::graphics-java-065[]
class MyForm(Form):
    def __init__(self):
        super().__init__("Rectangle Rotations", BorderLayout())
        # one per position, so the rotation can be compared across the screen
        self.add(BorderLayout.NORTH, RectangleComponent())
        self.add(BorderLayout.SOUTH, RectangleComponent())
        self.add(BorderLayout.EAST, RectangleComponent())
        self.add(BorderLayout.WEST, RectangleComponent())
        self.add(BorderLayout.CENTER, RectangleComponent())


def snippet():
    MyForm().show()
# end::graphics-java-065[]
