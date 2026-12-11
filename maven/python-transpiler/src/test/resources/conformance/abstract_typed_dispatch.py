# A call on a typed receiver whose class declares the method with
# @abstractmethod: the overrides are dispatched typed when no instance can
# run the abstract body, and the abstract body runs (answering None) for an
# instance of a class that does not override it.
from abc import abstractmethod


class Shape:
    def __init__(self, n):
        self.n = n

    @abstractmethod
    def area(self):
        pass

    @abstractmethod
    def scale(self, k):
        pass

    def describe(self):
        return self.area() + 1


class Square(Shape):
    def area(self):
        return self.n * self.n

    def scale(self, k):
        self.n = self.n * k


class Mid(Shape):
    pass


class Rect(Mid):
    def __init__(self, n, m):
        Shape.__init__(self, n)
        self.m = m

    def area(self):
        return self.n * self.m

    def scale(self, k):
        self.n = self.n * k
        self.m = self.m * k


def total(shapes):
    t = 0
    for s in shapes:
        s.scale(2)
        t += s.area() + s.describe()
    return t


class Node:
    @abstractmethod
    def visit(self, acc):
        pass

    def run(self, acc):
        r = self.visit(acc)
        return r


class Leaf(Node):
    def visit(self, acc):
        acc.append("leaf")
        return 1


class Lazy(Node):
    # Does not override visit: an instance runs the abstract body.
    pass


def walk(nodes):
    acc = []
    out = []
    for n in nodes:
        out.append(n.run(acc))
    return acc, out


def main():
    print(total([Square(3), Rect(2, 5), Square(1)]))
    print(walk([Leaf(), Lazy(), Leaf()]))
    print(Lazy().visit([]))


main()
