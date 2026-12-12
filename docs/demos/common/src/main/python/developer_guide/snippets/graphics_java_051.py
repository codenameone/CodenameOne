# Python twin of graphics-java-051.
from java.com.codename1.ui import ConicGradient, Graphics, LinearGradient, RadialGradient


def getX() -> int:
    return 0


def getY() -> int:
    return 0


def getWidth() -> int:
    return 100


def getHeight() -> int:
    return 100


def snippet(g: Graphics):
    # tag::graphics-java-051[]
    colors: list[int] = [0xffff0080, 0xffff8c00, 0xff40e0d0]
    stops: list[float] = [0.0, 0.5, 1.0]

    # one band each, so all three are visible at once
    band: int = getHeight() // 3
    g.fillGradient(LinearGradient(45.0, colors, stops),
            getX(), getY(), getWidth(), band)

    circle = RadialGradient(colors, stops)
    circle.setShape(RadialGradient.SHAPE_CIRCLE).setExtent(RadialGradient.EXTENT_FARTHEST_CORNER)
    g.fillGradient(circle, getX(), getY() + band, getWidth(), band)

    g.fillGradient(ConicGradient(colors, stops),
            getX(), getY() + band * 2, getWidth(), band)
    # end::graphics-java-051[]
