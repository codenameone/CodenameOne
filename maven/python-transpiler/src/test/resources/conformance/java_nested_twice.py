# A class nested two deep, named through the imported outer class.
# CPython cannot import java.*, so the .out is written by hand.
from java.java.lang import ProcessBuilder

kind = ProcessBuilder.Redirect.Type.PIPE
print(kind.name())
print(ProcessBuilder.Redirect.Type.valueOf("INHERIT").ordinal())
