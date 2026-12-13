# A comprehension's target named like a long local of the function: the
# comprehension keeps its own (boxed) variable, and arithmetic on it works.
def slices(labels):
    names = ["Slice" + str(at % 5 + 1) for at in range(len(labels))]
    total = 0
    for at in range(len(labels)):
        total += at * 2
    return names, total


def nested(n):
    out = [[at // 2 for at in range(k)] for k in range(n)]
    for at in range(n):
        out.append([at])
    return out


print(slices(["a", "b", "c", "d", "e", "f", "g"]))
print(nested(4))
