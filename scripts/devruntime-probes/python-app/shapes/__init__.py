# A package beside the entry module: imports across files have to work.
from shapes.area import Square, Circle

__all__ = ["Square", "Circle"]
