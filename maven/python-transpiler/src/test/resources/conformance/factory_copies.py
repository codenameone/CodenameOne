class Bag:
    def __init__(self):
        self.items = []

    def add(self, x):
        self.items.append(x)

    def first(self):
        return self.items[0]


def bag_with(x):
    b = Bag()
    b.add(x)
    return b


class Point:
    def __init__(self, x):
        self.x = x


def numbers():
    b = bag_with(3)
    return b.first() + 1


def points():
    b = bag_with(Point(4))
    return b.first().x * 2


def names():
    b = bag_with("n")
    return b.first() + "!"


print(numbers(), points(), names())
