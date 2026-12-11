from shapes import Vector


class Item:
    def __init__(self, s):
        self.s = s
        self.out = 0

    def ok(self):
        return self.s > 2


class Big(Item):
    def bump(self):
        self.out = self.s * (1 << 70)


def collect(v):
    total = 0
    for _ in range(3):
        acc = Vector()

        def each(c):
            if not c.ok():
                acc.append(c)

        v.for_each(each)
        total += acc.size()
    return total


def early():
    def peek():
        return acc.size()

    try:
        peek()
    except NameError as e:
        print("unbound", type(e).__name__)
    acc = Vector(2)
    acc.append(1)
    return peek()


def sums(v):
    st = v._storage
    t = 0
    for i in range(v.size()):
        c = st[i]
        t += c.out
    return t


def main():
    v = Vector()
    for i in range(10):
        v.append(Item(i % 5) if i % 2 else Big(i % 5))
    print(collect(v), v.size(), len(v._storage))
    print(early())
    print(sums(v))
    for i in range(10):
        c = v.at(i)
        if isinstance(c, Big):
            c.bump()
        else:
            c.out = i
    print(sums(v))
    w = Vector(3)
    w._storage[1] = 5
    w._storage = [1, 2, 3]
    w._storage[2] = 9
    print(w._storage, w.at(2), Vector(1).size())
    e = Vector()
    try:
        e.at(0)
    except TypeError as x:
        print("none", type(x).__name__)
    mixed = Vector()
    mixed.append("x")
    mixed.append(3)
    seen = []
    mixed.for_each(lambda o: seen.append(o))
    print(seen)


main()
