# Java interop: a parameter one caller fills with a Python subclass of a
# Java class and another with a plain object of that Java class holds both;
# its type is their common Java base, not the subclass. CPython cannot import
# java.*, so the .out is written by hand -- do not regenerate it.
from java.java.util import ArrayList


class _Column(ArrayList):
    pass


class F:
    def __init__(self):
        self._editor = _Column()

    def text(self, to=None):
        to = self._editor if to is None else to
        to.add("x")
        return to.size()

    def go(self):
        a = self.text()
        other = ArrayList()
        other.add("y")
        b = self.text(other)
        return a, b, self._editor.size(), other.size()


print(F().go())
