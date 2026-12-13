# Micro: a list of booleans read and cleared by index in a while loop (the
# shape of a prime sieve), all on locals.
from _harness import measure


def count(flags, size):
    n = 0
    for i in range(2, size + 1):
        if flags[i - 1]:
            n += 1
            j = i + i
            while j <= size:
                flags[j - 1] = False
                j += i
    return n


def work(size):
    t = 0
    for _ in range(size):
        t += count([True] * 5000, 5000)
    return t


measure("mb_flags", work, 200, 10)
