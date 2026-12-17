# Python twin of graphics-java-004.
from java.com.codename1.ui import Form


def snippet(hi: Form):
    # tag::graphics-java-004[]
    def paint(g, rect):
        pass

    hi.setGlassPane(paint)
    # end::graphics-java-004[]
