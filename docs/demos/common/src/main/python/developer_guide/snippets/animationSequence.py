# Python twin of animationSequence.
from java.com.codename1.ui import Container


def arrangeForInterlace(effects: Container):
    pass


def snippet(effects: Container):
    # tag::animationSequence[]
    arrangeForInterlace(effects)
    effects.animateUnlayoutAndWait(800, 20)
    effects.animateLayoutFade(800, 20)
    # end::animationSequence[]
