# Java interop: a Java call that waits for a thread running Python gives the
# GIL up for the wait (Thread.join here); holding it, both threads stopped.
# CPython cannot import java.*, so java_thread_join.out is written by hand --
# do not regenerate it.
from java.java.lang import Thread
r = []
t = Thread(lambda: r.append(1))
t.start()
t.join()
print(r)
