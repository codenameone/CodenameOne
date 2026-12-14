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

# A Java member named after a Python keyword is reached with a trailing
# underscore (PEP 8): Promise.except is p.except_, Optional.or is o.or_.
from java.java.util import Optional
print(Optional.empty().or_(lambda: Optional.of(5)).get())

# A Java exception class named in an except clause catches exactly that
# exception, and what it binds is the Java exception: its methods answer.
from java.java.util import NoSuchElementException
try:
    ArrayList().iterator().next()
except NoSuchElementException as e:
    print("caught", e.getClass().getName(), isinstance(e.getMessage(), (str, type(None))))
