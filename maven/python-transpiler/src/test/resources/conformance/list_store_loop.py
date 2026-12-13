# Index stores in call-free loops, where the list's array is read once
# before the loop: lists held as ints or floats that a store converts,
# negative indices, and an IndexError raised part way through.


def fill(flags, size):
    k = 0
    while k < size:
        flags[k] = False
        k += 2
    return flags


def mixed(xs, n):
    for i in range(n):
        xs[i] = "s"
    return xs


def neg(xs, n):
    i = 1
    while i <= n:
        xs[-i] = None
        i += 1
    return xs


def over(xs, n):
    i = 0
    try:
        while i < n:
            xs[i] = True
            i += 1
    except IndexError as e:
        print("IndexError", i, e)
    return xs


def text(xs, s):
    for i in range(len(s)):
        xs[i] = s[i] * 2
    return xs


print(fill([True] * 7, 7))
print(mixed([1, 2, 3, 4], 3))
print(mixed([1.5, 2.5, 3.5], 2))
print(neg([1, "a", 2.0, True], 3))
print(over([False] * 3, 5))
print(text([None] * 3, "abc"))
