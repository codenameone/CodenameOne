# Micro: a cursor object walking a string a character at a time through
# small methods, classifying digits and letters (the shape of a hand-written
# lexer).
from _harness import measure


class Cursor:
    def __init__(self, text):
        self.text = text
        self.pos = 0
        self.ch = None

    def advance(self):
        if self.pos < len(self.text):
            self.ch = self.text[self.pos]
            self.pos += 1
            return True
        self.ch = None
        return False

    def is_digit(self):
        return self.ch is not None and "0" <= self.ch <= "9"

    def is_space(self):
        return self.ch == " " or self.ch == "\n" or self.ch == ","


def tokens(text):
    c = Cursor(text)
    nums = 0
    words = 0
    total = 0
    c.advance()
    while c.ch is not None:
        if c.is_digit():
            v = 0
            while c.is_digit():
                v = v * 10 + ord(c.ch) - 48
                c.advance()
            nums += 1
            total += v
        elif c.is_space():
            c.advance()
        else:
            b = []
            while c.ch is not None and not c.is_space() and not c.is_digit():
                b.append(c.ch)
                c.advance()
            words += 1
            total += len("".join(b))
    return nums * 1000003 + words * 1009 + total


TEXT = ",".join("key%d %d value\n" % (i, i * 37) for i in range(2000))


def work(size):
    t = 0
    for _ in range(size):
        t += tokens(TEXT)
    return t


measure("mb_scan", work, 20, 10)
