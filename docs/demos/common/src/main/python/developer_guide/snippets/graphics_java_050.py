# Python twin of graphics-java-050.
from java.com.codename1.ui import Graphics, LinearGradientPaint, MultipleGradientPaint
from java.com.codename1.ui.geom import Rectangle


def getX() -> int:
    return 0


def getY() -> int:
    return 0


def getWidth() -> int:
    return 100


def getHeight() -> int:
    return 100


def snippet(g: Graphics):
    # tag::graphics-java-050[]
    stops: list[float] = [0.0, 0.5, 1.0]
    colors: list[int] = [0xff4285f4, 0xff34a853, 0xfffbbc05]
    gradient = LinearGradientPaint(
            getX(), getY(), getX() + getWidth(), getY(),  # horizontal gradient
            stops,
            colors,
            MultipleGradientPaint.CycleMethod.NO_CYCLE,
            MultipleGradientPaint.ColorSpaceType.SRGB,
            None
    )
    g.setColor(gradient)
    # a Paint is consulted by fillShape; fillRect still uses the integer colour
    g.fillShape(Rectangle(getX(), getY(), getWidth(), getHeight()))
    # end::graphics-java-050[]
