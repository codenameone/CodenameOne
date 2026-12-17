# Python twin of graphics-java-058.
from java.com.codename1.ui.geom import GeneralPath


def snippet(cX: float, cY: float, r: float, medTickLen: int):
    # tag::graphics-java-058[]
    secondHand = GeneralPath()
    secondHand.moveTo(float(cX), float(cY))
    secondHand.lineTo(float(cX), float(cY - (r - medTickLen)))
    # end::graphics-java-058[]
