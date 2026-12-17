# Java interop: None passed for an array parameter is a null array, as it
# is a null of any other reference type. An HKDF without a salt passes one.
# CPython cannot import java.*, so the .out is written by hand.
from java.com.codename1.security import Hkdf

k = bytes(Hkdf.derive("SHA-256", None, b"secret", b"info", 44))
z = bytes(Hkdf.derive("SHA-256", bytes(32), b"secret", b"info", 44))
print(len(k), k == z)
