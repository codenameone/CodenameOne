# Arithmetic of a float with a value the build guessed. A number with a
# float is a float, but an operator bound without a def (a lambda as
# __radd__) answers what it likes, and an int with an int stays an int.


class Tag:
    __radd__ = lambda self, other: "tag+" + str(other)
    __rmul__ = lambda self, other: ["tag"] * int(other)


class Box:
    def __init__(self, v):
        self.v = v


def scale(box, k):
    return k * box.v


def shift(box):
    return 1.5 + box.v


def half(box):
    return box.v // 2.0


boxes = [Box(2.0), Box(4.5), Box(3), Box(Tag())]
for b in boxes:
    print(shift(b), scale(b, 2.0))
for b in boxes[:3]:
    print(half(b), type(half(b)).__name__)
counts = [Box(1), Box(2)]
print(sum(c.v * 2 for c in counts), type(counts[0].v * 2).__name__)
