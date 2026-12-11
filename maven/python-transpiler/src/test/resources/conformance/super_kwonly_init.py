# super().__init__ in keyword-only constructors of exception and plain classes: typed bodies, constructed by calling the class.
class A(Exception):
    def __init__(self, message):
        super().__init__(message)
        self._r = None

class B(A):
    def __init__(self, message, *, request, response):
        super().__init__(message)
        self.request = request
        self.response = response

try:
    raise B("m", request=1, response=2)
except B as e:
    print(e, e.request, e.response, e.args)

class C:
    def __init__(self, a):
        self.a = a
class D(C):
    def __init__(self, a, *, k):
        super().__init__(a)
        self.k = k
d = D(1, k=3)
print(d.a, d.k)
def boom(r):
    raise B("x", request=r, response=5)
try:
    boom(7)
except B as e:
    print(e.args, e.request, e.response)
class RE(A):
    def __init__(self, message, *, request=None):
        super().__init__(message)
        self._request = request
class TE(RE):
    pass
class RT(TE):
    pass
def f2(x):
    try:
        if x:
            raise RT("t", request=x) from None
        raise TE("u", request=x) from None
    finally:
        pass
for v in (1, 0):
    try:
        f2(v)
    except RE as e:
        print(type(e).__name__, e.args, e._request)
print(RE("z")._request)
class UP(TE):
    pass
try:
    raise UP("no proto")
except RE as e:
    print("UP", e, e._request)
