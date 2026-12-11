class A:
    def f(self):
        return "A"


class B(A):
    def f(self):
        return "B"


def g(a, b=0, *, c=0):
    return a + b + c


a = A()
a.__class__ = B
g.__defaults__ = (100,)
setattr(g, "__kwdefaults__", {"c": 5})
print(a.f(), g(1))
