# A subclass built at run time by type() overrides a compiled method: the
# compiled call sites must find the override.


class Base:
    def __init__(self, v):
        self.v = v

    def get(self):
        return self.v + 1


def total(items):
    t = 0
    for b in items:
        t = t + b.get()
    return t


Sub = type("Sub", (Base,), {"get": lambda self: self.v * 100})
print(total([Base(1), Base(2)]))
print(total([Base(1), Sub(2)]))
