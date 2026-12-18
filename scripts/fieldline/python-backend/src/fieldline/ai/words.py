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
"""``Words``: ASCII case folding and word lists for the assistant's
matching. Folded by hand, never ``lower()``: the matching must not depend
on anything but ASCII."""


def fold(text):
    if text is None:
        return ""
    out = []
    for c in text:
        if "A" <= c <= "Z":
            out.append(chr(ord(c) + 32))
        elif "a" <= c <= "z" or "0" <= c <= "9":
            out.append(c)
        else:
            out.append(" ")
    return "".join(out)


def words(folded):
    return [] if not folded else [w for w in folded.split(" ") if w]


def has(folded, word):
    return word in words(folded)


def any_of(folded, *options):
    w = words(folded)
    for o in options:
        if o in w:
            return True
    return False
