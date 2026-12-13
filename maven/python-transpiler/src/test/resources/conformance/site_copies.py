# A list-filling class built in several places with different contents is
# copied per place (SiteCloneLowering); nothing a program can observe may change.


class Node:
    def __init__(self, key, value):
        self.key = key
        self.value = value
        self.next = None


class Chain:
    def __init__(self):
        self.head = None
        self.size = 0

    def push(self, key, value):
        n = Node(key, value)
        n.next = self.head
        self.head = n
        self.size += 1

    def total(self):
        t = None
        n = self.head
        while n is not None:
            t = n.value if t is None else t + n.value
            n = n.next
        return t

    def keys(self):
        out = []
        n = self.head
        while n is not None:
            out.append(n.key)
            n = n.next
        return out


class Pair:
    def __init__(self, a, b):
        self.a = a
        self.b = b

    def swap(self):
        return Pair(self.b, self.a)

    def __repr__(self):
        return "P<%r, %r>" % (self.a, self.b)


class Bag:
    def __init__(self, n):
        self.items = [None] * n
        self.count = 0

    def add(self, x):
        if self.count == len(self.items):
            bigger = [None] * (2 * len(self.items))
            for i in range(self.count):
                bigger[i] = self.items[i]
            self.items = bigger
        self.items[self.count] = x
        self.count += 1

    def get(self, i):
        return self.items[i]

    def __repr__(self):
        return "B%r" % (self.items[:self.count],)


def float_bag():
    b = Bag(1)
    for i in range(4):
        b.add(i / 4)
    return b


def pair_bag():
    b = Bag(2)
    b.add(Pair(1, 2))
    b.add("mixed")
    b.add(None)
    return b


class Ordered(Chain):
    def keys(self):
        return sorted(super().keys())


def floats():
    c = Chain()
    for i in range(5):
        c.push(i, i * 0.5)
    return c


def strings():
    c = Chain()
    for w in ["x", "y", "z"]:
        c.push(w, w * 2)
    return c


def pairs():
    ps = [Pair(1, 2.5), Pair("a", None)]
    return [p.swap() for p in ps]


def make(a, b):
    return Pair(a, b)


f = floats()
s = strings()
print(f.total(), f.size, f.keys())
print(s.total(), s.size, s.keys())
print(pairs())
print(make(1, 2), make("p", [3]))
fb = float_bag()
pb = pair_bag()
print(fb, fb.get(3) * 2, pb, pb.get(0).swap())
try:
    float_bag().add()
except TypeError as e:
    print("TypeError", e)
o = Ordered()
o.push(3, 1)
o.push(1, 2)
print(o.keys(), o.total(), o.size)
try:
    Pair(1)
except TypeError as e:
    print("TypeError", e)
try:
    floats().push(1)
except TypeError as e:
    print("TypeError", e)
