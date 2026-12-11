# Fields a base __init__ sets, reached from a subclass through
# super().__init__(...), are set on every instance of the subclass.


class Base:
    def __init__(self, size=0):
        self.items = None if size == 0 else [None] * size
        self.first = 0
        self.last = 0

    def push(self, x):
        if self.items is None:
            self.items = [None] * 4
        elif self.last >= len(self.items):
            grown = [None] * (2 * len(self.items))
            for i in range(len(self.items)):
                grown[i] = self.items[i]
            self.items = grown
        self.items[self.last] = x
        self.last += 1

    def size(self):
        return self.last - self.first


class Plan(Base):
    def __init__(self):
        super().__init__(3)


class Late(Base):
    def __init__(self, tag):
        self.tag = tag
        super().__init__()


p = Plan()
for k in range(10):
    p.push(k)
print(p.size(), p.items[:10])
q = Base()
q.push("a")
print(q.size(), q.items[0])
r = Late("t")
r.push(1.5)
print(r.tag, r.size(), r.first, r.last)
