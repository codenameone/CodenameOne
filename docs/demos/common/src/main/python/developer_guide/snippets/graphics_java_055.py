# Python twin of graphics-java-055.
from java.com.codename1.ui import Graphics, Stroke


def getX() -> int:
    return 0


def getY() -> int:
    return 0


def getWidth() -> int:
    return 100


def getHeight() -> int:
    return 100


def snippet(g: Graphics):
    # tag::graphics-java-055[]
    # Hard code the padding at 10 pixels for now
    padding: float = 10.0

    # Clock radius
    r: float = min(getWidth(), getHeight()) // 2 - padding

    # Center point.
    cX: float = getX() + getWidth() // 2
    cY: float = getY() + getHeight() // 2

    #Tick Styles
    tickLen: int = 10  # short tick
    medTickLen: int = 30  # at 5-minute intervals
    longTickLen: int = 50  # at the quarters
    tickColor: int = 0xCCCCCC
    tickStroke = Stroke(2.0, Stroke.CAP_BUTT, Stroke.JOIN_ROUND, 1.0)
    # end::graphics-java-055[]
