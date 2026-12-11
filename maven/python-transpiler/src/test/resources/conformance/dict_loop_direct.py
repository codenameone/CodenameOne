# Loops over a dict local walk its entries directly: keys, values, items,
# deleted slots skipped, a size change raising as CPython's iterator does,
# values updated in place, the dict rebound inside the body, break/continue.
def walk():
    d = {}
    for i in range(12):
        d["k%d" % i] = i * i
    del d["k3"]
    del d["k7"]
    total = 0
    for v in d.values():
        total += v
    names = []
    for k in d:
        if k == "k5":
            continue
        if k == "k10":
            break
        names.append(k)
    pairs = []
    for k, v in d.items():
        pairs.append(k + "=" + str(v))
    for k in d.keys():
        d[k] = d[k] + 1
    return total, names, pairs[:4], sum(d.values())


def grow():
    d = {"a": 1, "b": 2}
    try:
        for k in d:
            d[k + "x"] = 0
    except RuntimeError as e:
        return str(e)
    return "no error"


def shrink():
    d = {"a": 1, "b": 2, "c": 3}
    try:
        for k, v in d.items():
            del d[k]
    except RuntimeError as e:
        return str(e) + " " + str(sorted(d))
    return "no error"


def rebind():
    d = {"a": 1, "b": 2, "c": 3}
    seen = []
    for k in d:
        seen.append(k)
        d = {"z": 9}
    return seen, d


def last_delete():
    d = {"a": 1, "b": 2}
    out = []
    for k in d:
        out.append(k)
        if k == "b":
            del d["b"]
    return out


print(walk())
print(grow())
print(shrink())
print(rebind())
try:
    print(last_delete())
except RuntimeError as e:
    print("last:", e)


def readd():
    d = {"a": 1, "b": 2}
    out = []
    try:
        for k in d:
            v = d[k]
            del d[k]
            d[k] = v * 10
            out.append(d[k])
    except RuntimeError as e:
        return out, str(e)
    return out, d


def swap_target():
    d = {"a": 1, "b": 2}
    e = {"a": 100, "b": 200}
    out = []
    for k in d:
        d[k] = d[k] + 1
        d, e = e, d
        out.append(d[k])
    return out, d, e


class Bag:
    def __init__(self):
        self.x = 1
        self.y = 2


class Counting(dict):
    def __getitem__(self, k):
        return dict.__getitem__(self, k) * 100


def views():
    b = Bag()
    names = []
    for k in b.__dict__:
        names.append(k)
    c = Counting(p=1, q=2)
    got = []
    for k in c:
        got.append(c[k])
    g = 0
    for k in globals():
        if k == "Bag":
            g += 1
    return names, got, g


print(readd())
it = {"a": 1, "b": 2}
try:
    for k in iter(it):
        del it[k]
        it[k] = 0
except RuntimeError as e:
    print("iter:", e)
print(swap_target())
print(views())
