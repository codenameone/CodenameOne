# Callbacks passed as values: plain functions, closures, lambdas and bound
# methods called with zero, one and two arguments, including rebinding and
# defaults, which must take the generic path.
def apply0(fn):
    return fn()

def apply1(fn, x):
    return fn(x)

def apply2(fn, x, y):
    return fn(x, y)

class Acc:
    def __init__(self):
        self.items = []
    def add(self, x):
        self.items.append(x)
        return len(self.items)
    def pair(self, x, y):
        return (x, y, len(self.items))
    def size(self):
        return len(self.items)
    def opt(self, x, y=10):
        return x + y

a = Acc()
for i in range(3):
    print(apply1(a.add, i))
print(apply0(a.size), apply2(a.pair, "p", "q"))
print(apply1(a.opt, 1), apply2(a.opt, 1, 2))
total = []
def each(v):
    total.append(v * 2)
for v in [1, 2, 3]:
    apply1(each, v)
print(total, apply1(lambda c: c + 1, 4), apply0(lambda: "z"), apply2(lambda p, q: p * q, 3, 5))
Acc.add = lambda self, x: "patched %s" % x
print(apply1(a.add, 9))
m = a.size
a.items.append(0)
print(apply0(m))
def kw_only(x, *, k=7):
    return x + k
print(apply1(kw_only, 1))
def gen(n):
    yield n
    yield n + 1
print(list(apply1(gen, 5)))
try:
    apply1(a.pair, 1)
except TypeError:
    print("TypeError")
