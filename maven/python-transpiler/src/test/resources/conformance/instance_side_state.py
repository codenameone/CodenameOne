# The state an instance keeps beside its compiled fields -- attributes outside
# them, the __dict__ view, non-string __dict__ keys, the value a subclass of a
# builtin extends -- is made on first use. Each of them, alone and together,
# on instances that never needed any of it.
import copy


class Point:
    def __init__(self, x, y):
        self.x = x
        self.y = y

    def norm1(self):
        return abs(self.x) + abs(self.y)


plain = [Point(i, -i) for i in range(5)]
print(sum(p.norm1() for p in plain))
print(sorted(vars(plain[0]).items()))

p = Point(3, 4)
p.label = "p"
p.extra = [1, 2]
print(p.label, p.extra, p.norm1())
d = p.__dict__
print(d is p.__dict__, sorted(d))
d[7] = "seven"
print(d[7], 7 in p.__dict__, sorted(k for k in d if isinstance(k, str)))
del d[7]
print(7 in p.__dict__)
del p.label
print(hasattr(p, "label"), sorted(p.__dict__))
p.label = "again"
print(p.label)

q = copy.copy(p)
q.extra.append(3)
print(q.label, q.extra, p.extra, q.norm1())
r = copy.deepcopy(p)
r.extra.append(4)
print(r.extra, p.extra)
print(getattr(Point(1, 1), "missing", "default"))


class Meters(int):
    pass


class Bag(dict):
    pass


class Words(str):
    def shout(self):
        return self.upper() + "!"


m = Meters(5)
print(m + 2, m * 3, int(m), isinstance(m, int), hash(m) == hash(5))
m.unit = "m"
print(m.unit, m)
b = Bag(a=1)
b["b"] = 2
print(sorted(b.items()), len(b), "a" in b)
w = Words("hi")
print(w.shout(), len(w), w + " there", "%s!" % w)
print(bool(Meters(0)), bool(Meters(2)))
