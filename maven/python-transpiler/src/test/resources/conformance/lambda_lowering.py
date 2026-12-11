class Box:
    def __init__(self, items):
        self.items = items

    def each(self, fn):
        for x in self.items:
            fn(x)

    def keep(self, fn):
        self.fn = fn


def run():
    seen = []
    scale = 3
    b = Box([1, 2])
    b.each(lambda x: seen.append(x * scale))
    scale = 10
    b.each(lambda x: seen.append(x * scale))
    b.keep(lambda x: x + 1)
    fns = []
    for i in range(3):
        fns.append(lambda: i)
    return seen, b.fn(4), b.fn.__name__, [f() for f in fns], (lambda y: y)(7)


print(run())
