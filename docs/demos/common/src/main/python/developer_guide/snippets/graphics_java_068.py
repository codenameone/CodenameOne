# Python twin of graphics-java-068.
from java.com.codename1.ui import Container


def addPoint(x: float, y: float):
    pass


def getParent() -> Container:
    return None


def snippet(x: int, y: int):
    # tag::graphics-java-068[]
    addPoint(x - getParent().getAbsoluteX(), y - getParent().getAbsoluteY())
    # end::graphics-java-068[]
