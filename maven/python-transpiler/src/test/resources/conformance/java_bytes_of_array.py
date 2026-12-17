# A Java byte[] holds signed bytes; bytes() of one keeps the bits, as
# Java means them, rather than refusing the negative values.
# CPython cannot import java.*, so the .out is written by hand.
from java.java.io import ByteArrayOutputStream

out = ByteArrayOutputStream()
for v in (99, 97, 102, 0xc3, 0xa9):
    out.write(v)
b = bytes(out.toByteArray())
print(list(b))
print(b.decode("utf-8") == "caf\xe9")
print(len(bytes(ByteArrayOutputStream().toByteArray())))
