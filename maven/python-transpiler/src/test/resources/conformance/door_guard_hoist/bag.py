# A growable list of items, in a module of its own.


class Bag:
    def __init__(self):
        self._items = None
        self._count = 0

    def item(self, i):
        if self._items is None or i >= len(self._items):
            return None
        return self._items[i]

    def add(self, x):
        if self._items is None:
            self._items = [None] * 4
        elif self._count >= len(self._items):
            grown = [None] * (2 * len(self._items))
            for i in range(len(self._items)):
                grown[i] = self._items[i]
            self._items = grown
        self._items[self._count] = x
        self._count += 1

    def each(self, fn):
        for i in range(self._count):
            fn(self._items[i])

    def remove(self, x):
        hit = False

        def look(it):
            nonlocal hit
            if it is x:
                hit = True

        self.each(look)
        return hit

    def count(self):
        return self._count
