# A list indexed by a local plus or minus a literal (`flags[k - 1]`)
# bounds that local to a list's indexes once the statement completes, so
# AWFY Sieve's `k` is held in a long and `k += i` adds without an
# overflow check. Still right when the step is a big int, when the step
# is negative, when the offset index is negative, and when the index is
# out of range and raises instead.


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


def big_step(l, step):
    k = 1
    out = []
    while k < 10 ** 40:
        l[k - 1] = k
        k += step
        out.append(k)
        if len(out) > 3 or k > 4:
            break
    return out


def down(l):
    total = 0
    for i in range(len(l), 0, -1):
        total += l[i - 1]
        k = i
        while k > -len(l):
            l[k - 1] += 1
            k -= i
    return total, l


def negative_index(l):
    k = 0
    s = 0
    while k > -3:
        s += l[k - 1] + l[1 + k] + l[k + 2]
        k -= 1
    return s, k


def raises(l, k):
    try:
        l[k - 1] = 0
    except IndexError:
        return "index error", k
    k += 10 ** 30
    return k


print(sieve([True] * 5000, 5000))
print(sieve([True] * 100, 100))
print(big_step([0] * 4, 10 ** 20))
print(big_step([0] * 4, 1))
print(big_step([0] * 4, -1))
print(down([1, 2, 3, 4, 5]))
print(negative_index([10, 20, 30, 40, 50, 60]))
print(raises([1, 2, 3], 2))
print(raises([1, 2, 3], 2 ** 70))
print(raises([1, 2, 3], -2 ** 70))
