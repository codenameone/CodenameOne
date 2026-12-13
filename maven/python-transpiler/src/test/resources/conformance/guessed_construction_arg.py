# A construction whose argument is a guessed value: when the guess misses,
# the class is constructed generically, and its generic __init__ must store
# what it was given. Found by AWFY CD, where _InsertResult(False, None,
# old_value) carried a position into a field typed str and raised TypeError.


class Result:
    def __init__(self, fresh, old):
        self.fresh = fresh
        self.old = old


class Node:
    def __init__(self, value):
        self.value = value


class Map:
    def __init__(self):
        self.node = None

    def put(self, value):
        if self.node is None:
            self.node = Node(value)
            return Result(True, None)
        old = self.node.value
        self.node.value = value
        return Result(False, old)


class Bag:
    def __init__(self):
        self.items = []

    def add(self, x):
        self.items.append(x)

    def at(self, i):
        return self.items[i]


class Point:
    def __init__(self, x):
        self.x = x


names = Map()
names.put("a")
print(names.put("b").old)
bag = Bag()
bag.add(Point(1.5))
bag.add(Point(2.5))
points = Map()
points.put(bag.at(0))
r = points.put(bag.at(1))
print(r.fresh, r.old.x)
