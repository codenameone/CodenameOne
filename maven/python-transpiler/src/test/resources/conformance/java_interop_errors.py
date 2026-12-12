# Java interop: a Java exception thrown by a call arrives under the name a
# try in Python code gives it. CPython cannot import java.*, so
# java_interop_errors.out is written by hand -- do not regenerate it.
# A Java exception raised through a call arrives under its Python name.
from java.java.io import StringReader
r = StringReader("x")
r.close()
try:
    r.read()
except OSError as e:
    print("OSError")
from java.java.util import ArrayList
try:
    ArrayList().get(3)
except IndexError:
    print("IndexError")
