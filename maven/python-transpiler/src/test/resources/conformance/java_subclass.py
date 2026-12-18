# Java interop: Python classes extending Java classes (the runtime's PyPeer).
# Java calls the Python overrides (contains -> get/size, sort -> compare),
# super() reaches the Java superclass, and an instance is one value on both
# sides of the bridge. CPython cannot import java.*, so java_subclass.out is
# written by hand -- do not regenerate it.
from java.java.util import AbstractList, ArrayList, Collections, Comparator
from java.java.lang import Runnable, Thread


class Squares(AbstractList):
    def __init__(self, n):
        super().__init__()
        self.n = n

    def get(self, i):
        return i * i

    def size(self):
        return self.n


class Counting(ArrayList):
    def __init__(self):
        super().__init__()
        self.adds = 0

    def add(self, x):
        self.adds += 1
        return super().add(x)


class ByLength(Comparator):
    def compare(self, a, b):
        return len(a) - len(b)


class Job(Runnable):
    def __init__(self):
        super().__init__()
        self.ran = False

    def run(self):
        self.ran = True


sq = Squares(4)
print(sq.size(), sq.get(3), sq.contains(9), sq.indexOf(4))
c = Counting()
c.add("ccc")
c.add("a")
c.add("bb")
print(c.adds, c.size())
Collections.sort(c, ByLength())
print(c.get(0), c.get(1), c.get(2))
j = Job()
t = Thread(j)
t.start()
t.join()
print(j.ran)
lst = ArrayList()
lst.add(sq)
print(lst.get(0) is sq)
cmp = ByLength()
print(cmp.equals(cmp), cmp.compare("aa", "b"))
