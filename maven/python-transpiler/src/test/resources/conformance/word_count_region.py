# Word counting over a split loop: the word is found in place, never made a
# str unless the dict stores it. Non-ASCII, length-changing case maps (sharp
# s), overflow past a long, a pre-seeded dict and both split forms.
def count_ws(text):
    counts = {}
    for w in text.split():
        key = w.upper() if len(w) > 3 else w
        counts[key] = counts.get(key, 0) + 1
    return counts


def count_sep(text):
    counts = {"beta": 10}
    for w in text.split(","):
        counts[w] = counts.get(w, 0) + 1
    return counts


def count_lower(text):
    counts = {}
    for w in text.split():
        k = w if len(w) <= 2 else w.lower()
        counts[k] = counts.get(k, 0) + 2
    return counts


def count_after(text):
    counts = {}
    for w in text.split():
        counts[w] = counts.get(w, 0) + 1
    w = "after"
    return counts, w


text = "alpha beta Alpha ALPHA straße Straße grüßen ab ab xy café CAFÉ été beta"
print(sorted(count_ws(text).items()))
print(sorted(count_sep("alpha,beta,,beta,gamma,alpha,").items()))
print(sorted(count_lower(text).items()))
print(count_after("a b a"))
big = {"x": 9223372036854775807}
for w in "x x".split():
    big[w] = big.get(w, 0) + 1
print(big)
