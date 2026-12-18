# Copyright (c) 2026, Codename One and/or its affiliates.
#
# Permission is hereby granted, free of charge, to any person obtaining a copy
# of this software and associated documentation files (the "Software"), to
# deal in the Software without restriction, including without limitation the
# rights to use, copy, modify, merge, publish, distribute, sublicense, and/or
# sell copies of the Software, and to permit persons to whom the Software is
# furnished to do so.
#
# THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
# IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
# FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
# AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
# LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING
# FROM, OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS
# IN THE SOFTWARE.
#
"""``Text``: tags, banned words and the comma lists posts keep."""


def fold(value):
    return "".join(chr(ord(c) + 32) if "A" <= c <= "Z" else c for c in value)


def tag(value):
    t = fold("" if value is None else value.strip())
    while t.startswith("#"):
        t = t[1:]
    if len(t) == 0 or len(t) > 40:
        return ""
    for c in t:
        if not (("a" <= c <= "z") or ("0" <= c <= "9") or c == "_"):
            return ""
    return t


def _word_char(c):
    return ("a" <= c <= "z") or ("0" <= c <= "9") or c == "_"


def has_word(text, words):
    if text is None or len(text) == 0 or words is None:
        return False
    low = fold(text)
    for raw in words:
        w = fold(raw.strip())
        at = -1 if len(w) == 0 else low.find(w)
        while at >= 0:
            before = at == 0 or not _word_char(low[at - 1])
            end = at + len(w)
            after = end >= len(low) or not _word_char(low[end])
            if before and after:
                return True
            at = low.find(w, at + 1)
    return False


def split(value):
    out = []
    if value is None:
        return out
    for part in value.split(","):
        part = part.strip()
        if len(part) > 0:
            out.append(part)
    return out


def join(values):
    return ",".join(values)
