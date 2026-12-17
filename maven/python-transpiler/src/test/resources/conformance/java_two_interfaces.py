# Java interop: a Python class extending two Java interfaces is ONE Java
# object that is both, so it can be handed to an API taking either (the
# Plaza Burst is a Painter and an Animation). A Java class and an interface
# combine the same way. CPython cannot import java.*, so the .out is written
# by hand -- do not regenerate it.
from java.java.util import ArrayList, Collections, Comparator
from java.java.lang import Runnable, Thread


class Both(Runnable, Comparator):
    def __init__(self):
        super().__init__()
        self.ran = 0

    def run(self):
        self.ran += 1

    def compare(self, a, b):
        return len(a) - len(b)


class Listed(ArrayList, Runnable):
    def __init__(self):
        super().__init__()
        self.runs = 0

    def run(self):
        self.runs += 1
        self.add(self.runs)


b = Both()
t = Thread(b)
t.start()
t.join()
words = ArrayList()
words.add("ccc")
words.add("a")
words.add("bb")
Collections.sort(words, b)
print(b.ran, words.get(0), words.get(1), words.get(2))
lst = Listed()
t = Thread(lst)
t.start()
t.join()
print(lst.runs, lst.size(), lst.get(0))
