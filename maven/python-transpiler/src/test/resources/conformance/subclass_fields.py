# Fields only subclasses declare, read and stored through a parameter typed
# as their base (AWFY Richards' data_record): typed per class, and the
# generic path for an object of no declaring class.


class Base:
    pass


class Counter(Base):
    def __init__(self):
        self.count = 0
        self.head = None


class Other(Base):
    def __init__(self):
        self.count = 10
        self.head = None


class Node:
    def __init__(self, v):
        self.v = v


class Plain(Base):
    pass


def bump(rec, n):
    rec.count = rec.count + n
    if rec.count > 12:
        rec.count = 1
    return rec.count


def push(rec, v):
    rec.head = Node(v)
    return rec.head.v


def run(fns, recs):
    out = []
    for i in range(6):
        k = i % 2
        out.append(fns[k](recs[k], i))
    return out


print(run([bump, bump], [Counter(), Other()]))
print(run([push, push], [Counter(), Other()]))
big = Counter()
print(bump(big, 3), bump(Other(), 2 ** 70 - 20), Counter().count + 2 ** 64)
try:
    bump(Plain(), 1)
except AttributeError as e:
    print("AttributeError")
