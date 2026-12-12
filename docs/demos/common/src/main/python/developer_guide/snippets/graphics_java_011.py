# Python twin of graphics-java-011.
from java.com.codename1.ui import Graphics


def snippet(g: Graphics):
    # tag::graphics-java-011[]
    if g.isAffineSupported():
        # Do something that requires rotation and scaling
        pass
    else:
        # Fallback behavior here
        pass
    # end::graphics-java-011[]
