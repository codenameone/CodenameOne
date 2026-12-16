# A str compared with a one-char literal: equal only to that one char, never
# to a longer str starting with it, an empty str or None; escapes included.


class Lexer:
    def __init__(self, text):
        self.text = text
        self.i = -1
        self.cur = None
        self.read()

    def read(self):
        self.i += 1
        self.cur = self.text[self.i] if self.i < len(self.text) else None

    def is_space(self):
        return self.cur == " " or self.cur == "\t" or self.cur == "\n" or self.cur == "\r"

    def kinds(self):
        out = []
        while self.cur is not None:
            if self.is_space():
                out.append("s")
            elif "\\" == self.cur:
                out.append("b")
            elif self.cur == '"':
                out.append("q")
            elif self.cur == "'":
                out.append("a")
            elif self.cur != "x":
                out.append(self.cur)
            else:
                out.append("X")
            self.read()
        return "".join(out)


def plain(s):
    t = s
    return [t == "a", "a" == t, t != "a", t == "\n"]


print(Lexer('a b\t"\\\'x\n\ré\U0001F600').kinds())
for s in ["a", "ab", "", "\n", "A", "a"]:
    print(repr(s), plain(s))
print(Lexer("").kinds() == "")
