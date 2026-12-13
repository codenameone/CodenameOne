# Python twin of graphics-java-054.
from java.com.codename1.ui import Component


class ShapeCanvas(Component):
    # tag::graphics-java-054[]
    def paintBackground(self, g):
        super().paintBackground(g)
        if g.isShapeSupported():
            # do my shape drawing code here
            pass
        else:
            # draw an alternate representation for device
            # that doesn't support shapes.
            # E.g. You could defer to the Pisces
            # library in this case
            pass
    # end::graphics-java-054[]
