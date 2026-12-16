# A nested function handed only to a method that only calls it is one
# instance per site, lent to each evaluation; these are the ways that
# lending could show.


class Box:
    def __init__(self, items):
        self.items = items

    def each(self, fn):
        for x in self.items:
            fn(x)


class Patched:
    def __init__(self, items):
        self.items = items

    def each(self, fn):
        for x in self.items:
            fn(x)


def walk_patched(box, out):
    tag = "p"

    def visit(x):
        out.append(tag + ":" + str(x))

    box.each(visit)


class Keeper:
    def __init__(self):
        self.kept = []

    def hold(self, fn):
        self.kept.append(fn)
        fn(0)


def walk(box, depth, out):
    tag = "d" + str(depth)

    def visit(x):
        out.append(tag + ":" + str(x))
        if depth < 2 and x == 1:
            walk(Box([7, 8]), depth + 1, out)

    box.each(visit)


def failing(box, out):
    limit = 2

    def visit(x):
        if x > limit:
            raise ValueError("over " + str(x))
        out.append(x)

    box.each(visit)


def keep(k, base):
    def visit(x):
        return base + x

    k.hold(visit)


def main():
    out = []
    walk(Box([1, 2]), 0, out)
    print(out)
    got = []
    for items in ([1, 5], [2, 1], [3]):
        try:
            failing(Box(items), got)
        except ValueError as e:
            got.append(str(e))
    print(got)
    k = Keeper()
    keep(k, 10)
    keep(k, 20)
    print([f(1) for f in k.kept], k.kept[0] is k.kept[1])

    def loud(self, fn):
        Box.saved = fn
        for x in self.items:
            fn(x)

    out2 = []
    walk_patched(Patched([3]), out2)
    Patched.each = loud
    walk_patched(Patched([4]), out2)
    first = Box.saved
    walk_patched(Patched([5]), out2)
    print(out2, first is Box.saved)


main()
