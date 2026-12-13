class Base:
    registry = {}

    def __init__(self, v=0):
        self.v = v

    @classmethod
    def make(cls, v=1):
        return cls(v)

    @classmethod
    def kind(cls):
        return cls

    @classmethod
    def register(cls, name):
        Base.registry[name] = cls
        return cls

    @classmethod
    def many(cls, xs):
        return list(map(cls, xs))

    @classmethod
    def via(cls, v):
        return build(cls, v)

    def describe(self):
        return self.tag() + ":" + str(self.v)

    def tag(self):
        return "Base"


class Sub(Base):
    def tag(self):
        return "Sub"

    def __init__(self, v=0):
        super().__init__(v * 10)

    @classmethod
    def make(cls, v=1):
        o = super().make(v)
        o.v += 1
        return o


class Leaf(Sub):
    def tag(self):
        return "Leaf"

    def __init__(self, v=0):
        super().__init__(v + 2)


def build(k, v):
    return k(v)


print(Sub.make(3).describe())
print(Sub(1).make(4).describe())
k = Leaf.kind()
print(k(5).describe())
Base.register("leaf")
Leaf.register("l2")
print(Base.registry["l2"](6).describe(), Base.registry["leaf"](7).describe())
print([o.describe() for o in Sub.many([1, 2])])
print(Leaf.via(8).describe())
