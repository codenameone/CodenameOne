# Python twin of graphics-java-067.
from java.com.codename1.ui import Graphics
import math


def getX() -> int:
    return 0


def getY() -> int:
    return 0


def getWidth() -> int:
    return 100


def getHeight() -> int:
    return 100


def getAbsoluteX() -> int:
    return 0


def getAbsoluteY() -> int:
    return 0


def snippet(g: Graphics):
    # tag::graphics-java-067[]
    g.setColor(0x0000ff)
    g.rotate(
        float(math.pi / 4.0),
        getAbsoluteX() + getWidth() // 2,
        getAbsoluteY() + getHeight() // 2
    )
    g.drawRect(getX() + 5, getY() + 5, getWidth() - 10, getHeight() - 10)
    g.rotate(
        -float(math.pi / 4.0),
        getAbsoluteX() + getWidth() // 2,
        getAbsoluteY() + getHeight() // 2
    )
    # end::graphics-java-067[]
