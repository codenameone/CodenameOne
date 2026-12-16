# Lists of bools, held unboxed by the runtime: every operation must behave
# exactly as on a list of objects.

def sieve(flags, size):
    count = 0
    for i in range(2, size + 1):
        if flags[i - 1]:
            count += 1
            k = i + i
            while k <= size:
                flags[k - 1] = False
                k += i
    return count


def typed_store(n):
    flags = [False] * n
    for i in range(n):
        flags[i] = i % 3 == 0
    t = 0
    for i in range(n):
        if flags[i]:
            t += 1
    return t, flags


def mixed(n, big):
    # A store that turns the list into objects in the middle of a loop of
    # bool stores: every later store must still land.
    flags = [True] * n
    v = 7 if big else 0
    i = 0
    while i < n:
        flags[i] = False
        if i == 2:
            flags[i + 1] = v
        i += 1
    return flags


def mixed_none(n):
    flags = [True] * n
    i = 0
    while i < n:
        flags[i] = False
        if i == 1:
            flags[i + 2] = None
        i += 1
    return flags


def main():
    print(mixed(6, True), mixed(6, False), mixed_none(5))
    print(sieve([True] * 100, 100))
    t, fl = typed_store(10)
    print(t, fl)

    a = [True] * 5
    print(a, len(a), repr(a))
    a[1] = False
    a[-1] = False
    print(a, a[-1], a[-2])
    print(a[1:3], a[::2], a[::-1])
    print(True in a, False in a, 1 in a, 0 in a, 2 in a, None in a)
    print(a == [True, False, True, True, False], a == [1, 0, 1, 1, 0], a != a[:])
    print(sum(a), a.count(True), a.index(False))
    b = list(a)
    b[0] = False
    print(a, b)
    print(a * 2, 2 * a, a + [7])
    c = sorted(a)
    print(c, sorted(a, reverse=True))
    d = a[:]
    d.sort()
    print(d)
    d.sort(reverse=True)
    print(d)
    d.reverse()
    print(d)

    e = [True] * 3
    e[1] = 5
    print(e)
    e = [False] * 3
    e[0] = None
    print(e)
    e = [True] * 3
    e.append(False)
    e.append(1)
    print(e)
    e = [True] * 3
    e.extend([False, True])
    print(e)
    e.extend([2, "x"])
    print(e)
    e = [True] * 3
    e.insert(1, False)
    print(e, e.pop(), e.pop(0), e)
    del e[0]
    print(e)
    e = [True, False, True, False]
    del e[::2]
    print(e)
    e = [True] * 4
    e[1:3] = [False]
    print(e)
    e[0:1] = [9, 8]
    print(e)

    f = []
    f.append(True)
    f.append(False)
    print(f, type(f[0]).__name__)
    g = [True, False, True]
    print(g, g[0] is True, g[1] is False)
    out = []
    for x in g:
        out.append(x)
        if len(g) < 6:
            g.append(not x)
    print(out, g)

    h = [True] * 2
    h *= 3
    print(h)
    h = [False] * 0
    print(h, len(h), bool(h))
    print([True] * -3)
    print(any([False] * 4), all([True] * 4), any([False, True]))
    print(True == 1, [True] == [1], str([True, 1]))

    try:
        print(a[10])
    except IndexError as ex:
        print("IndexError", ex)
    try:
        a[10] = True
    except IndexError as ex:
        print("IndexError", ex)
    try:
        del a[10]
    except IndexError as ex:
        print("IndexError", ex)
    try:
        a[-10] = False
    except IndexError as ex:
        print("IndexError", ex)
    print(min(a), max(a), [x for x in a if x], list(reversed(a)))
    m = [False] * 3
    m.clear()
    m.append(True)
    print(m)


main()
