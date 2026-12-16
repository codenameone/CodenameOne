# Repetition fills a sequence by doubling the copied prefix; every count and
# every storage (objects, unboxed ints and floats, tuples, bytes) must match.
for n in (0, 1, 2, 3, 5, 7, 8, 13, -2):
    print(n, [None] * n, [1, 2] * n, [1.5] * n, ("a", "b") * n, b"xy" * n, [] * n)
print(len([True] * 5000), ([True] * 5000).count(True))
inner = [0]
outer = [inner] * 3
inner.append(1)
print(outer, outer[0] is outer[2])
print(3 * [7, "q"], 2 * (1,), len([0] * 1000), sum([2] * 1000))
