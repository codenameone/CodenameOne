# Closures made by one def share their name and parameter shape; a write to
# one function object's attributes must stay on that object.
def make(k, d=1):
    def f(x, y=d):
        return x + y + k
    return f

a = make(10)
b = make(20, 5)
a.__doc__ = "only a"
a.tag = "A"
b.__qualname__ = "renamed_b"
print(a.__name__, b.__name__, a.__qualname__, b.__qualname__)
print(a.__doc__, b.__doc__)
print(getattr(a, "tag", None), getattr(b, "tag", None))
print(a.__defaults__, b.__defaults__)
print(a(1), b(1), a(1, 2), b(y=3, x=1))
print(a.__dict__.get("tag"), b.__dict__.get("tag"), "tag" in a.__dict__, "tag" in b.__dict__)
c = make(30)
print(c.__doc__, c.__qualname__, getattr(c, "tag", None), c.__code__.co_varnames[:2])
lams = [lambda v, i=i: v * i for i in range(3)]
lams[1].mark = 1
print([l(2) for l in lams], [getattr(l, "mark", 0) for l in lams], lams[0].__name__)
