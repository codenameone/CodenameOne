# [x] * n at a site typed as a list: None, ints, bools, negative,
# zero, large counts, a bool count, and an alias check on the elements.
def node(n):
    arr = [None] * n
    return arr

def tree(depth):
    if depth == 1:
        return [None] * (depth % 10 + 2)
    arr = [None] * 4
    for i in range(4):
        arr[i] = tree(depth - 1)
    return arr

def count(t):
    if t is None:
        return 1
    s = 0
    for x in t:
        s += count(x)
    return s

print(node(0), node(3), len(node(17)), node(-2))
print(count(tree(4)))
print([None] * True, [None] * False)
print([0] * 3, [1.5] * 2, [True] * 3, ["a"] * 2)
row = [[]] * 3
row[0].append(1)
print(row)
a = [None] * 5
a[2] = "x"
print(a, len(a))
