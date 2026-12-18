"""How close what the recognizer heard is to the phrase the learner was asked
to say, word by word.

The words are folded (case and accents dropped) and aligned with an edit
distance over whole words, each pair scored by an edit distance over its
letters, so one misheard word does not take every word after it down with it.
The recognizer's confidence, when it gives one, is blended in a little."""

GOOD = 80
CLOSE = 50

_FOLD_FROM = ("ÀÁÂÃÄÅÇÈÉÊËÌÍÎÏÑ"
              "ÒÓÔÕÖÙÚÛÜÝàáâãäå"
              "çèéêëìíîïñòóôõöù"
              "úûüýÿĀāĂăĄąĆćĈĉĊ"
              "ċČčĎďĒēĔĕĖėĘęĚěĜ"
              "ĝĞğĠġĢģĤĥĨĩĪīĬĭĮ"
              "įİĴĵĶķĹĺĻļĽľŃńŅņ"
              "ŇňŌōŎŏŐőŔŕŖŗŘřŚś"
              "ŜŝŞşŠšŢţŤťŨũŪūŬŭ"
              "ŮůŰűŲųŴŵŶŷŸŹźŻżŽ"
              "ž")
_FOLD_TO = ("aaaaaaceeeeiiiinooooouuuuyaaaaaaceeeeiiiinooooouuuuyyaaaaaaccccccccddeeeeeeeeeegggggggghhiiiiiiiiij"
            "jkkllllllnnnnnnoooooorrrrrrssssssssttttuuuuuuuuuuuuwwyyyzzzzzz")
_SPECIAL = {"ß": "ss", "æ": "ae", "Æ": "ae", "œ": "oe", "Œ": "oe", "ø": "o",
            "Ø": "o", "ł": "l", "Ł": "l", "đ": "d", "Đ": "d"}


class Word:
    """One word of the phrase, what it was matched with, and how alike the
    two are, 0 to 100."""

    def __init__(self, text, heard, likeness):
        self.text = text
        self.heard = heard
        self.likeness = likeness

    def good(self):
        return self.likeness >= GOOD

    def close(self):
        return CLOSE <= self.likeness < GOOD


class Result:
    def __init__(self, score, words, heard):
        self.score = score
        self.words = words
        self.heard = heard

    def missed(self):
        return [w for w in self.words if not w.good()]


def score(target, heard, alternatives=None, confidence=-1.0):
    """The best of the transcript and the recognizer's other guesses, with
    its confidence blended in."""
    best = _score(target, heard)
    if alternatives is not None:
        for other in alternatives:
            r = _score(target, other)
            if r.score > best.score:
                best = r
    if confidence < 0 or confidence > 1 or best.score == 0:
        return best
    blended = int(best.score * 5.0 / 6.0 + confidence * 100.0 / 6.0 + 0.5)
    return Result(min(100, blended), best.words, best.heard)


def _score(target, heard):
    heard = "" if heard is None else heard
    shown = _split(target, False)
    want = _split(target, True)
    got = _split(heard, True)
    n = len(want)
    m = len(got)
    # cost[i][j]: aligning the first i target words with the first j heard
    # ones; a word missed or added costs 100, a swap 100 - likeness.
    cost = [[0] * (m + 1) for _ in range(n + 1)]
    for i in range(n + 1):
        cost[i][0] = i * 100
    for j in range(m + 1):
        cost[0][j] = j * 100
    for i in range(1, n + 1):
        for j in range(1, m + 1):
            swap = cost[i - 1][j - 1] + 100 - likeness(want[i - 1], got[j - 1])
            skip = min(cost[i - 1][j], cost[i][j - 1]) + 100
            cost[i][j] = min(swap, skip)
    # Walk back to find what each target word was matched with.
    matched = [""] * n
    like = [0] * n
    i = n
    j = m
    while i > 0 and j > 0:
        alike = likeness(want[i - 1], got[j - 1])
        if cost[i][j] == cost[i - 1][j - 1] + 100 - alike:
            matched[i - 1] = got[j - 1]
            like[i - 1] = alike
            i -= 1
            j -= 1
        elif cost[i][j] == cost[i - 1][j] + 100:
            i -= 1
        else:
            j -= 1
    words = []
    total = 0
    for k in range(n):
        words.append(Word(shown[k] if k < len(shown) else want[k], matched[k], like[k]))
        total += like[k]
    # Extra words the learner added count against them, a little.
    extra = max(0, m - n)
    result = 0 if n == 0 else max(0, (total - extra * 25) // n)
    return Result(min(100, result), words, heard)


def likeness(a, b):
    """How alike two folded words are, 0 to 100, by edit distance."""
    if a == b:
        return 100
    longest = max(len(a), len(b))
    if longest == 0:
        return 100
    previous = list(range(len(b) + 1))
    current = [0] * (len(b) + 1)
    for i in range(1, len(a) + 1):
        current[0] = i
        for j in range(1, len(b) + 1):
            same = 0 if a[i - 1] == b[j - 1] else 1
            current[j] = min(current[j - 1] + 1, previous[j] + 1, previous[j - 1] + same)
        previous, current = current, previous
    return max(0, 100 - previous[len(b)] * 100 // longest)


def _split(text, fold):
    out = []
    word = []
    shown = []
    for c in text:
        if c == "'" or c == "’":
            shown.append(c)
            continue
        folded = _fold(c)
        if folded:
            word.append(folded)
            shown.append(c)
        elif word:
            out.append("".join(word) if fold else "".join(shown))
            word = []
            shown = []
        else:
            shown = []
    if word:
        out.append("".join(word) if fold else "".join(shown))
    return out


def _fold(c):
    """``c`` lower-cased and without its accent; empty when it is not part of
    a word."""
    if "a" <= c <= "z" or "0" <= c <= "9":
        return c
    if "A" <= c <= "Z":
        return chr(ord(c) + 32)
    code = ord(c)
    if code < 0xC0:
        return ""
    at = _FOLD_FROM.find(c)
    if at >= 0:
        return _FOLD_TO[at]
    special = _SPECIAL.get(c)
    if special is not None:
        return special
    if code >= 0x370 and c.isalnum():
        return c
    return ""
