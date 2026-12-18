# Java interop: a bound Java method (`lst.clear`) is a Python callable, and
# stands for a functional interface (Runnable) a Java parameter takes, as a
# Python function does. CPython cannot import java.*, so the .out is written
# by hand -- do not regenerate it.
from java.java.util import ArrayList
from java.java.lang import Thread

lst = ArrayList()
lst.add(1)
lst.add(2)
print(callable(lst.clear), lst.size())
t = Thread(lst.clear)
t.start()
t.join()
print(lst.size())
