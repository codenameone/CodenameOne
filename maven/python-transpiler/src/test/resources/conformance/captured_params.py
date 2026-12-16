# A closure capturing a parameter nothing rebinds holds the value itself.


def consuming(v, coll, skip):
    def each(c):
        if c is not skip and c > v:
            coll.append(c)

    for c in [1, 5, 3, 8, 2]:
        each(c)
    return coll


print(consuming(2, [], 5))


def kwonly(a, *, scale):
    return [x * scale + a for x in range(3)]


print(kwonly(1, scale=10))


def two_levels(base):
    def mid(k):
        def inner(j):
            return base + k + j
        return inner

    return mid(10)(100)


print(two_levels(1))


def with_varargs(first, *rest):
    f = lambda: (first, len(rest))
    return f()


print(with_varargs("a", 1, 2))


def rebound(x):
    def get():
        return x
    x = x + 1
    return get()


print(rebound(41))


def counters(start):
    total = [start]

    def add(n):
        total[0] += n
        return total[0]

    return [add(i) for i in range(4)]


print(counters(100))
