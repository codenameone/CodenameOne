# A growable vector in a module of its own: the micro-kernels that call it
# measure calls, constructors and closures that cross a module boundary.


class Vector:
    def __init__(self, size=0):
        self.items = None if size == 0 else [None] * size
        self.first = 0
        self.last = 0

    def append(self, x):
        if self.items is None:
            self.items = [None] * 16
        elif self.last >= len(self.items):
            grown = [None] * (2 * len(self.items))
            for i in range(len(self.items)):
                grown[i] = self.items[i]
            self.items = grown
        self.items[self.last] = x
        self.last += 1

    def for_each(self, fn):
        for i in range(self.first, self.last):
            fn(self.items[i])

    def size(self):
        return self.last - self.first
