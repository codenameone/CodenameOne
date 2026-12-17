# Python twin of graphics-java-005.
from java.com.codename1.ui import Form


def snippet(hi: Form):
    # tag::graphics-java-005[]
    hi.setGlassPane(lambda g, rect: None)
    # end::graphics-java-005[]
