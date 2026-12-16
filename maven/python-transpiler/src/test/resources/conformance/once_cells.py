# Captured locals bound once before any closure is made, and the shapes
# that must keep a shared cell.


class Box:
    def __init__(self, v):
        self.v = v


def once(items, skip):
    keep = skip.v
    out = []

    def each(x):
        if x is not keep:
            out.append(x)

    for i in items:
        each(i)
    return out


def rebound_later():
    n = 1
    f = lambda: n
    n = 2
    return f()


def read_before():
    fs = []
    try:
        fs.append(lambda: m)
    finally:
        pass
    m = 5
    return fs[0]()


def in_loop():
    fs = []
    for i in range(3):
        k = i * 10
        fs.append(lambda: k)
    return [f() for f in fs]


def nested_sets():
    total = 0

    def add(x):
        nonlocal total
        total += x

    add(3)
    add(4)
    return total


def augmented():
    s = 1
    s += 1
    return (lambda: s)()


a, b, c = Box(1), Box(2), Box(3)
print([x.v for x in once([a, b, c], b)])
print(rebound_later())
print(read_before())
print(in_loop())
print(nested_sets())
print(augmented())
