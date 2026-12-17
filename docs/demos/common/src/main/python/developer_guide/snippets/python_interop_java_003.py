# Python twin of python-interop-java-003.


def w32(x):
    # Java int arithmetic wraps at 32 bits; Python ints do not.
    x &= 0xFFFFFFFF
    return x - 0x100000000 if x & 0x80000000 else x


# tag::python-interop-java-003[]
def int_arithmetic():
    a = w32(0x12345678)
    b = w32(0x9E3779B9)
    checksum = 0
    for _ in range(40000000):
        a = w32(w32(a * 1103515245 + 12345) ^ ((b & 0xFFFFFFFF) >> 3))
        b = w32((b + a) * 5 - (a << 7))
        checksum += (a ^ b) & 0xFFFF
    return checksum + a + b
# end::python-interop-java-003[]
