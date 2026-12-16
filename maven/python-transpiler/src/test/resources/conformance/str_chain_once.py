# A str(...) leaf of a concatenation chain runs its operand exactly once,
# also when the chain first went through the int hoisting and fell back.
n = 0


def f():
    global n
    n += 1
    return n


def g(a):
    return a + " " + str(f())


def h(a, b):
    return a + "-" + str(len(b)) + "-" + str(f())


print(g("x"), n)
print(h("p", "abc"), n)
print(g("y") + g("z"), n)
